"""Integration unit tests for BridgeClient against a mock socket server."""

import json
import socket
import threading
import time
import unittest

from bridge_test_client.client import BridgeClient
from bridge_test_client.protocol import (
    FRAME_BINARY,
    FRAME_JSON,
    BinaryIconFrame,
    BridgeError,
    encode_frame,
    read_frame,
)


class MockBridgeServer:
    """Lightweight in-process TCP server simulating the Android Bridge for unit tests."""

    def __init__(self):
        self.server_sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.server_sock.bind(("127.0.0.1", 0))
        self.server_sock.listen(5)
        self.port = self.server_sock.getsockname()[1]
        self._running = True
        self._thread = threading.Thread(target=self._run, daemon=True)
        self._thread.start()

    def _run(self):
        while self._running:
            try:
                conn, _ = self.server_sock.accept()
            except Exception:
                break
            client_thread = threading.Thread(target=self._handle_client, args=(conn,), daemon=True)
            client_thread.start()

    def _handle_client(self, conn: socket.socket):
        with conn:
            while self._running:
                try:
                    frame_type, payload = read_frame(conn)
                except (EOFError, Exception):
                    break

                if frame_type != FRAME_JSON:
                    continue

                try:
                    req = json.loads(payload.decode("utf-8"))
                except Exception:
                    continue

                req_id = req.get("request_id", "unknown")
                action = req.get("action")
                p = req.get("payload", {})

                if action == "ping":
                    resp_body = {
                        "version": 1,
                        "request_id": req_id,
                        "type": "response",
                        "action": "ping",
                        "success": True,
                        "payload": {"pong": True, "timestamp_ms": p.get("timestamp_ms", 0), "bridge_uptime_ms": 5000},
                    }
                    conn.sendall(encode_frame(FRAME_JSON, json.dumps(resp_body).encode("utf-8")))

                elif action == "get_capabilities":
                    resp_body = {
                        "version": 1,
                        "request_id": req_id,
                        "type": "response",
                        "action": "get_capabilities",
                        "success": True,
                        "payload": {
                            "protocol_version": 1,
                            "supported_protocol_versions": [1],
                            "bridge_version": "1.0.0",
                            "bridge_package": "net.tecwindow.a11yadbui.bridge",
                            "android_api_level": 34,
                            "device_locale": "ar-EG",
                            "capabilities": ["apps", "app_details", "icons", "icon_caching"],
                            "icon_formats": ["webp", "png"],
                            "max_frame_size": 10485760,
                        },
                    }
                    conn.sendall(encode_frame(FRAME_JSON, json.dumps(resp_body).encode("utf-8")))

                elif action == "get_apps":
                    resp_body = {
                        "version": 1,
                        "request_id": req_id,
                        "type": "response",
                        "action": "get_apps",
                        "success": True,
                        "payload": {
                            "total_count": 1,
                            "apps": [
                                {
                                    "package_name": "com.example.app",
                                    "label": "Example App",
                                    "version_name": "1.0.0",
                                    "version_code": 100,
                                    "is_system_app": False,
                                    "is_enabled": True,
                                    "icon_id": "sha256:testicon123",
                                }
                            ],
                        },
                    }
                    conn.sendall(encode_frame(FRAME_JSON, json.dumps(resp_body).encode("utf-8")))

                elif action == "get_app":
                    pkg = p.get("package_name")
                    if pkg == "com.example.app":
                        resp_body = {
                            "version": 1,
                            "request_id": req_id,
                            "type": "response",
                            "action": "get_app",
                            "success": True,
                            "payload": {
                                "package_name": "com.example.app",
                                "label": "Example App",
                                "version_name": "1.0.0",
                                "version_code": 100,
                                "is_system_app": False,
                                "is_enabled": True,
                                "installer": "com.android.vending",
                                "code_path": "/data/app/com.example.app.apk",
                                "min_sdk_version": 29,
                                "target_sdk_version": 34,
                                "first_install_time_ms": 1000,
                                "last_update_time_ms": 2000,
                                "icon_id": "sha256:testicon123",
                            },
                        }
                    else:
                        resp_body = {
                            "version": 1,
                            "request_id": req_id,
                            "type": "response",
                            "action": "get_app",
                            "success": False,
                            "error": {"code": "APP_NOT_FOUND", "message": f"App {pkg} not found", "details": {"package_name": pkg}},
                        }
                    conn.sendall(encode_frame(FRAME_JSON, json.dumps(resp_body).encode("utf-8")))

                elif action == "get_permissions":
                    pkg = p.get("package_name")
                    if pkg == "com.example.app":
                        resp_body = {
                            "version": 1,
                            "request_id": req_id,
                            "type": "response",
                            "action": "get_permissions",
                            "success": True,
                            "payload": {
                                "package_name": "com.example.app",
                                "total_requested": 1,
                                "total_granted": 1,
                                "total_denied": 0,
                                "requested_permissions": [
                                    {
                                        "name": "android.permission.INTERNET",
                                        "granted": True,
                                        "protection_level": "normal",
                                    }
                                ],
                                "declared_permissions": [],
                            },
                        }
                    else:
                        resp_body = {
                            "version": 1,
                            "request_id": req_id,
                            "type": "response",
                            "action": "get_permissions",
                            "success": False,
                            "error": {"code": "APP_NOT_FOUND", "message": f"App {pkg} not found", "details": {"package_name": pkg}},
                        }
                    conn.sendall(encode_frame(FRAME_JSON, json.dumps(resp_body).encode("utf-8")))

                elif action == "get_icon":
                    pkg = p.get("package_name")
                    if_none_match = p.get("if_none_match")
                    if pkg == "com.example.app":
                        if if_none_match == "sha256:testicon123":
                            resp_body = {
                                "version": 1,
                                "request_id": req_id,
                                "type": "response",
                                "action": "get_icon",
                                "success": True,
                                "payload": {"not_modified": True, "icon_id": "sha256:testicon123"},
                            }
                            conn.sendall(encode_frame(FRAME_JSON, json.dumps(resp_body).encode("utf-8")))
                        else:
                            webp_bytes = b"RIFF\x20\x00\x00\x00WEBPVP8 \x10\x00\x00\x00icon_image_bytes"
                            icon_frame = BinaryIconFrame(
                                request_id=req_id,
                                mime_type="image/webp",
                                width=96,
                                height=96,
                                icon_id="sha256:testicon123",
                                image_bytes=webp_bytes,
                            )
                            conn.sendall(encode_frame(FRAME_BINARY, icon_frame.encode()))
                    else:
                        resp_body = {
                            "version": 1,
                            "request_id": req_id,
                            "type": "response",
                            "action": "get_icon",
                            "success": False,
                            "error": {"code": "APP_NOT_FOUND", "message": f"App {pkg} not found"},
                        }
                        conn.sendall(encode_frame(FRAME_JSON, json.dumps(resp_body).encode("utf-8")))

    def close(self):
        self._running = False
        try:
            self.server_sock.close()
        except Exception:
            pass


class TestBridgeClient(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.server = MockBridgeServer()

    @classmethod
    def tearDownClass(cls):
        cls.server.close()

    def setUp(self):
        self.client = BridgeClient(host="127.0.0.1", port=self.server.port)

    def tearDown(self):
        self.client.close()

    def test_ping(self):
        with self.client:
            payload = self.client.ping(timestamp_ms=123456)
            self.assertTrue(payload.get("pong"))
            self.assertEqual(123456, payload.get("timestamp_ms"))
            self.assertEqual(5000, payload.get("bridge_uptime_ms"))

    def test_get_capabilities(self):
        with self.client:
            caps = self.client.get_capabilities()
            self.assertEqual(1, caps.get("protocol_version"))
            self.assertIn("webp", caps.get("icon_formats"))
            self.assertEqual("ar-EG", caps.get("device_locale"))

    def test_get_apps(self):
        with self.client:
            data = self.client.get_apps()
            self.assertEqual(1, data.get("total_count"))
            apps = data.get("apps", [])
            self.assertEqual("com.example.app", apps[0].get("package_name"))

    def test_get_app_found(self):
        with self.client:
            details = self.client.get_app("com.example.app")
            self.assertEqual("com.example.app", details.get("package_name"))
            self.assertEqual("Example App", details.get("label"))

    def test_get_app_not_found(self):
        with self.client:
            with self.assertRaises(BridgeError) as ctx:
                self.client.get_app("com.unknown.app")
            self.assertEqual("APP_NOT_FOUND", ctx.exception.code)

    def test_get_permissions_found(self):
        with self.client:
            perms = self.client.get_permissions("com.example.app")
            self.assertEqual("com.example.app", perms.get("package_name"))
            self.assertEqual(1, perms.get("total_requested"))
            self.assertEqual(1, perms.get("total_granted"))
            self.assertEqual(0, perms.get("total_denied"))
            self.assertEqual("android.permission.INTERNET", perms.get("requested_permissions")[0].get("name"))

    def test_get_permissions_not_found(self):
        with self.client:
            with self.assertRaises(BridgeError) as ctx:
                self.client.get_permissions("com.unknown.app")
            self.assertEqual("APP_NOT_FOUND", ctx.exception.code)

    def test_get_icon_binary(self):
        with self.client:
            status, result = self.client.get_icon("com.example.app", requested_size=96, preferred_format="webp")
            self.assertEqual("binary", status)
            self.assertIsInstance(result, BinaryIconFrame)
            self.assertEqual("image/webp", result.mime_type)
            self.assertEqual(96, result.width)
            self.assertEqual("sha256:testicon123", result.icon_id)
            self.assertTrue(result.image_bytes.startswith(b"RIFF"))

    def test_get_icon_not_modified(self):
        with self.client:
            status, result = self.client.get_icon("com.example.app", if_none_match="sha256:testicon123")
            self.assertEqual("not_modified", status)
            self.assertIsInstance(result, dict)
            self.assertTrue(result.get("not_modified"))

    def test_concurrent_requests_multiplexing(self):
        with self.client:
            requests = [
                ("ping", {"timestamp_ms": 100}),
                ("get_capabilities", {}),
                ("get_apps", {}),
                ("get_icon", {"package_name": "com.example.app"}),
            ]
            responses = self.client.run_concurrent_requests(requests)
            self.assertEqual(4, len(responses))


if __name__ == "__main__":
    unittest.main()
