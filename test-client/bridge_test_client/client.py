"""BridgeClient implementation for communicating with the Android Bridge over ADB forwarded socket."""

from __future__ import annotations
import socket
import threading
import time
from typing import Any

from .protocol import (
    FRAME_BINARY,
    FRAME_JSON,
    BinaryIconFrame,
    BridgeError,
    FramingError,
    ProtocolError,
    create_json_request,
    parse_json_response,
    read_frame,
)


class BridgeClient:
    """Client for A11yAdbUI Android Bridge Protocol v1."""

    def __init__(self, host: str = "127.0.0.1", port: int = 8765, timeout: float = 10.0):
        self.host = host
        self.port = port
        self.timeout = timeout
        self._sock: socket.socket | None = None
        self._lock = threading.Lock()

    def connect(self) -> None:
        """Connects to the bridge socket."""
        if self._sock is not None:
            return
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            sock.settimeout(self.timeout)
            sock.connect((self.host, self.port))
            self._sock = sock
        except ConnectionRefusedError as e:
            raise ConnectionError(
                f"Connection refused at {self.host}:{self.port}. "
                f"Make sure the Android Bridge service is running and 'adb forward tcp:{self.port} localabstract:a11yadbui_bridge' was executed."
            ) from e
        except socket.timeout as e:
            raise TimeoutError(f"Connection timed out after {self.timeout}s connecting to {self.host}:{self.port}") from e
        except Exception as e:
            raise ConnectionError(f"Failed to connect to {self.host}:{self.port}: {e}") from e

    def close(self) -> None:
        """Closes the socket connection cleanly."""
        with self._lock:
            if self._sock is not None:
                try:
                    self._sock.shutdown(socket.SHUT_RDWR)
                except Exception:
                    pass
                try:
                    self._sock.close()
                except Exception:
                    pass
                self._sock = None

    def __enter__(self) -> BridgeClient:
        self.connect()
        return self

    def __exit__(self, exc_type: Any, exc_val: Any, exc_tb: Any) -> None:
        self.close()

    @property
    def is_connected(self) -> bool:
        return self._sock is not None

    def _ensure_connected(self) -> socket.socket:
        if self._sock is None:
            self.connect()
        assert self._sock is not None
        return self._sock

    def send_request(self, action: str, payload: dict[str, Any] | None = None, request_id: str | None = None) -> tuple[int, Any]:
        """Sends a JSON request and waits for the correlated response frame (JSON or Binary)."""
        sock = self._ensure_connected()
        req_id, req_bytes = create_json_request(action, payload, request_id)

        with self._lock:
            sock.sendall(req_bytes)
            frame_type, frame_payload = read_frame(sock)

        if frame_type == FRAME_JSON:
            resp_dict = parse_json_response(frame_payload, expected_request_id=req_id)
            return FRAME_JSON, resp_dict
        elif frame_type == FRAME_BINARY:
            icon_frame = BinaryIconFrame.decode(frame_payload)
            if icon_frame.request_id != req_id:
                raise ProtocolError(f"Binary frame request_id mismatch: expected '{req_id}', got '{icon_frame.request_id}'")
            return FRAME_BINARY, icon_frame
        else:
            raise FramingError(f"Unsupported frame type received: {frame_type}")

    def ping(self, timestamp_ms: int | None = None) -> dict[str, Any]:
        """Sends a ping request and returns response payload."""
        req_payload = {}
        if timestamp_ms is not None:
            req_payload["timestamp_ms"] = timestamp_ms
        else:
            req_payload["timestamp_ms"] = int(time.time() * 1000)

        _, resp = self.send_request("ping", req_payload)
        return resp.get("payload", {})

    def get_capabilities(self) -> dict[str, Any]:
        """Queries bridge capabilities."""
        _, resp = self.send_request("get_capabilities", {})
        return resp.get("payload", {})

    def get_apps(
        self,
        include_system: bool = False,
        include_disabled: bool = True,
        launchable_only: bool = True,
        sort_by: str = "label",
        sort_order: str = "asc",
    ) -> dict[str, Any]:
        """Retrieves installed applications matching filters."""
        payload = {
            "include_system": include_system,
            "include_disabled": include_disabled,
            "launchable_only": launchable_only,
            "sort_by": sort_by,
            "sort_order": sort_order,
        }
        _, resp = self.send_request("get_apps", payload)
        return resp.get("payload", {})

    def get_app(self, package_name: str) -> dict[str, Any]:
        """Retrieves details for a single application."""
        payload = {"package_name": package_name}
        _, resp = self.send_request("get_app", payload)
        return resp.get("payload", {})

    def get_permissions(self, package_name: str) -> dict[str, Any]:
        """Retrieves requested and declared permissions for a package."""
        payload = {"package_name": package_name}
        _, resp = self.send_request("get_permissions", payload)
        return resp.get("payload", {})

    def get_icon(
        self,
        package_name: str,
        requested_size: int = 96,
        preferred_format: str = "webp",
        if_none_match: str | None = None,
    ) -> tuple[str, BinaryIconFrame | dict[str, Any]]:
        """
        Retrieves visual icon for an application.
        Returns:
            ("binary", BinaryIconFrame) if new icon was transmitted.
            ("not_modified", payload_dict) if if_none_match matched.
        """
        payload: dict[str, Any] = {
            "package_name": package_name,
            "requested_size": requested_size,
            "preferred_format": preferred_format,
        }
        if if_none_match is not None:
            payload["if_none_match"] = if_none_match

        frame_type, result = self.send_request("get_icon", payload)
        if frame_type == FRAME_BINARY:
            return "binary", result
        elif frame_type == FRAME_JSON:
            resp_payload = result.get("payload", {})
            return "not_modified", resp_payload
        else:
            raise ProtocolError(f"Unexpected response type for get_icon: {frame_type}")

    def run_concurrent_requests(self, requests: list[tuple[str, dict[str, Any]]]) -> dict[str, tuple[int, Any]]:
        """
        Dispatches multiple requests concurrently over the single connection,
        reads all responses, and maps each response to its originating request ID.
        """
        sock = self._ensure_connected()
        req_map: dict[str, tuple[str, dict[str, Any]]] = {}
        frames_to_send: list[bytes] = []

        for action, payload in requests:
            req_id, req_bytes = create_json_request(action, payload)
            req_map[req_id] = (action, payload)
            frames_to_send.append(req_bytes)

        responses: dict[str, tuple[int, Any]] = {}

        with self._lock:
            # Send all requests in flight
            for frame_bytes in frames_to_send:
                sock.sendall(frame_bytes)

            # Receive all responses
            for _ in range(len(requests)):
                frame_type, frame_payload = read_frame(sock)
                if frame_type == FRAME_JSON:
                    resp_dict = parse_json_response(frame_payload)
                    req_id = resp_dict.get("request_id", "unknown")
                    responses[req_id] = (FRAME_JSON, resp_dict)
                elif frame_type == FRAME_BINARY:
                    icon_frame = BinaryIconFrame.decode(frame_payload)
                    responses[icon_frame.request_id] = (FRAME_BINARY, icon_frame)
                else:
                    raise FramingError(f"Unsupported frame type received during concurrency test: {frame_type}")

        return responses
