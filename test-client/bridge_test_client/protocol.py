"""Protocol v1 Framing and Message Codecs for A11yAdbUI Android Bridge."""

from __future__ import annotations
from dataclasses import dataclass
import json
import socket
import struct
import time
import uuid
from typing import Any

# Frame constants
FRAME_JSON = 0x01
FRAME_BINARY = 0x02

HEADER_SIZE = 5
MAX_FRAME_SIZE = 10_485_760  # 10 MiB
MIN_JSON_FRAME_SIZE = 2
MIN_BINARY_FRAME_SIZE = 40

PROTOCOL_VERSION = 1


class FramingError(Exception):
    """Raised when framing rules (length, boundary, type) are violated."""
    pass


class ProtocolError(Exception):
    """Raised when request/response protocol contracts are violated."""
    pass


class BridgeError(Exception):
    """Raised when the Android Bridge returns an error response."""

    def __init__(self, code: str, message: str, details: dict[str, Any] | None = None, request_id: str | None = None, action: str | None = None):
        super().__init__(f"[{code}] {message}")
        self.code = code
        self.message = message
        self.details = details or {}
        self.request_id = request_id
        self.action = action


@dataclass
class BinaryIconFrame:
    request_id: str
    mime_type: str
    width: int
    height: int
    icon_id: str
    image_bytes: bytes

    def encode(self) -> bytes:
        req_bytes = self.request_id.encode("ascii")
        mime_bytes = self.mime_type.encode("ascii")
        icon_bytes = self.icon_id.encode("ascii")

        if len(req_bytes) > 255:
            raise FramingError(f"request_id exceeds 255 bytes ({len(req_bytes)})")
        if len(mime_bytes) > 255:
            raise FramingError(f"mime_type exceeds 255 bytes ({len(mime_bytes)})")
        if len(icon_bytes) > 255:
            raise FramingError(f"icon_id exceeds 255 bytes ({len(icon_bytes)})")

        payload = bytearray()
        payload.append(len(req_bytes))
        payload.extend(req_bytes)
        payload.append(len(mime_bytes))
        payload.extend(mime_bytes)
        payload.extend(struct.pack(">HH", self.width, self.height))
        payload.append(len(icon_bytes))
        payload.extend(icon_bytes)
        payload.extend(self.image_bytes)
        return bytes(payload)

    @classmethod
    def decode(cls, payload: bytes) -> BinaryIconFrame:
        if len(payload) < MIN_BINARY_FRAME_SIZE:
            raise FramingError(f"Binary frame payload too small: {len(payload)} bytes (min {MIN_BINARY_FRAME_SIZE})")

        offset = 0

        req_len = payload[offset]
        offset += 1
        if len(payload) - offset < req_len:
            raise FramingError("Unexpected EOF reading request_id")
        request_id = payload[offset : offset + req_len].decode("ascii", errors="replace")
        offset += req_len

        if offset >= len(payload):
            raise FramingError("Unexpected EOF before mime_type length")
        mime_len = payload[offset]
        offset += 1
        if len(payload) - offset < mime_len:
            raise FramingError("Unexpected EOF reading mime_type")
        mime_type = payload[offset : offset + mime_len].decode("ascii", errors="replace")
        offset += mime_len

        if len(payload) - offset < 4:
            raise FramingError("Unexpected EOF reading width/height")
        width, height = struct.unpack_from(">HH", payload, offset)
        offset += 4

        if offset >= len(payload):
            raise FramingError("Unexpected EOF before icon_id length")
        icon_len = payload[offset]
        offset += 1
        if len(payload) - offset < icon_len:
            raise FramingError("Unexpected EOF reading icon_id")
        icon_id = payload[offset : offset + icon_len].decode("ascii", errors="replace")
        offset += icon_len

        image_bytes = payload[offset:]

        return cls(
            request_id=request_id,
            mime_type=mime_type,
            width=width,
            height=height,
            icon_id=icon_id,
            image_bytes=image_bytes,
        )


def encode_frame(frame_type: int, payload: bytes) -> bytes:
    """Encodes a payload with the 5-byte header [uint32 payload_length][uint8 frame_type]."""
    payload_len = len(payload)
    if payload_len == 0:
        raise FramingError("Zero-length frames are invalid.")
    if payload_len > MAX_FRAME_SIZE:
        raise FramingError(f"Frame length {payload_len} exceeds maximum allowed size ({MAX_FRAME_SIZE}).")
    header = struct.pack(">IB", payload_len, frame_type)
    return header + payload


def read_exact(sock: socket.socket, num_bytes: int, deadline: float | None = None) -> bytes:
    """
    Reads exactly num_bytes from a socket or raises EOFError / socket.error.

    deadline is a time.monotonic() value that bounds the whole read, however many chunks it takes.
    """
    chunks: list[bytes] = []
    received = 0
    while received < num_bytes:
        if deadline is not None:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise socket.timeout("timed out")
            sock.settimeout(remaining)
        chunk = sock.recv(num_bytes - received)
        if not chunk:
            if received == 0:
                raise EOFError("Connection closed by peer.")
            raise FramingError(f"Unexpected EOF: expected {num_bytes} bytes, received {received}.")
        chunks.append(chunk)
        received += len(chunk)
    return b"".join(chunks)


def read_frame(sock: socket.socket, deadline: float | None = None) -> tuple[int, bytes]:
    """Reads a complete framed message from the socket."""
    header = read_exact(sock, HEADER_SIZE, deadline)
    payload_len, frame_type = struct.unpack(">IB", header)

    if payload_len > MAX_FRAME_SIZE:
        raise FramingError(f"Received frame length {payload_len} exceeding 10 MiB limit.")
    if frame_type not in (FRAME_JSON, FRAME_BINARY):
        raise FramingError(f"Received unsupported frame type: 0x{frame_type:02x}")
    min_size = MIN_JSON_FRAME_SIZE if frame_type == FRAME_JSON else MIN_BINARY_FRAME_SIZE
    if payload_len < min_size:
        raise FramingError(f"Received frame length {payload_len} below the minimum of {min_size}.")

    try:
        payload = read_exact(sock, payload_len, deadline)
    except EOFError as e:
        raise FramingError("Unexpected EOF after frame header.") from e
    return frame_type, payload


def create_json_request(action: str, payload: dict[str, Any] | None = None, request_id: str | None = None) -> tuple[str, bytes]:
    """Constructs a framed JSON request frame."""
    req_id = request_id or str(uuid.uuid4())
    body = {
        "version": PROTOCOL_VERSION,
        "request_id": req_id,
        "type": "request",
        "action": action,
        "payload": payload if payload is not None else {},
    }
    json_bytes = json.dumps(body, ensure_ascii=False).encode("utf-8")
    frame = encode_frame(FRAME_JSON, json_bytes)
    return req_id, frame


def decode_json_response(payload: bytes) -> dict[str, Any]:
    """Decodes a JSON response, whether it reports success or an error."""
    try:
        data = json.loads(payload.decode("utf-8"))
    except Exception as e:
        raise ProtocolError(f"Malformed JSON payload: {e}") from e

    if not isinstance(data, dict):
        raise ProtocolError(f"Expected JSON object response, got {type(data)}")
    return data


def raise_for_error(data: dict[str, Any]) -> None:
    """Raises BridgeError if the response reports an error."""
    if data.get("success", False):
        return
    error_info = data.get("error") or {}
    raise BridgeError(
        code=error_info.get("code", "INTERNAL_ERROR"),
        message=error_info.get("message", "Unknown bridge error"),
        details=error_info.get("details", {}),
        request_id=data.get("request_id"),
        action=data.get("action"),
    )


def parse_json_response(payload: bytes, expected_request_id: str | None = None) -> dict[str, Any]:
    """Parses and validates a JSON response payload."""
    data = decode_json_response(payload)

    req_id = data.get("request_id")
    if req_id == "unknown":
        # The bridge could not read the request, so the error matters more than the ID mismatch.
        raise_for_error(data)
    if expected_request_id and req_id != expected_request_id:
        raise ProtocolError(f"Request ID mismatch: expected '{expected_request_id}', got '{req_id}'")

    raise_for_error(data)
    return data


def validate_image_bytes(mime_type: str, data: bytes) -> tuple[bool, str]:
    """Validates raw image bytes against magic numbers and known format headers."""
    if not data:
        return False, "Image payload is empty (0 bytes)."

    if len(data) > MAX_FRAME_SIZE:
        return False, f"Image payload exceeds 10 MiB ({len(data)} bytes)."

    # PNG magic bytes: \x89PNG\r\n\x1a\n (8 bytes)
    png_signature = b"\x89PNG\r\n\x1a\n"
    if mime_type == "image/png" or mime_type.endswith("/png"):
        if len(data) < 8 or not data.startswith(png_signature):
            return False, "Payload does not start with valid PNG 8-byte signature (89 50 4E 47 0D 0A 1A 0A)."
        return True, "Valid PNG signature detected."

    # WebP magic bytes: RIFF (4 bytes) + file_size (4 bytes) + WEBP (4 bytes)
    if mime_type == "image/webp" or mime_type.endswith("/webp"):
        if len(data) < 12:
            return False, "Payload too short for WebP header (< 12 bytes)."
        if data[:4] != b"RIFF":
            return False, f"WebP payload does not start with 'RIFF' signature (got {data[:4]!r})."
        if data[8:12] != b"WEBP":
            return False, f"WebP payload missing 'WEBP' format identifier at offset 8 (got {data[8:12]!r})."
        return True, "Valid WebP (RIFF/WEBP) signature detected."

    return False, f"Unsupported MIME type for validation: '{mime_type}'."
