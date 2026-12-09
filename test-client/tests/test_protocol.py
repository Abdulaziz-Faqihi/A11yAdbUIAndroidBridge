"""Unit tests for Protocol v1 Python codec and framing."""

import json
import struct
import unittest
from bridge_test_client.protocol import (
    FRAME_BINARY,
    FRAME_JSON,
    MAX_FRAME_SIZE,
    BinaryIconFrame,
    BridgeError,
    FramingError,
    ProtocolError,
    create_json_request,
    encode_frame,
    parse_json_response,
    validate_image_bytes,
)


class TestProtocolFraming(unittest.TestCase):

    def test_encode_frame_header(self):
        payload = b'{"ping": true}'
        frame = encode_frame(FRAME_JSON, payload)

        self.assertEqual(5 + len(payload), len(frame))
        length, frame_type = struct.unpack(">IB", frame[:5])
        self.assertEqual(len(payload), length)
        self.assertEqual(FRAME_JSON, frame_type)
        self.assertEqual(payload, frame[5:])

    def test_encode_zero_length_frame_fails(self):
        with self.assertRaises(FramingError):
            encode_frame(FRAME_JSON, b"")

    def test_encode_oversized_frame_fails(self):
        huge_payload = b"x" * (MAX_FRAME_SIZE + 1)
        with self.assertRaises(FramingError):
            encode_frame(FRAME_JSON, huge_payload)

    def test_create_json_request_envelope(self):
        req_id, frame_bytes = create_json_request("ping", {"timestamp_ms": 12345}, request_id="custom-req-123")
        self.assertEqual("custom-req-123", req_id)

        length, frame_type = struct.unpack(">IB", frame_bytes[:5])
        self.assertEqual(FRAME_JSON, frame_type)

        data = json.loads(frame_bytes[5:].decode("utf-8"))
        self.assertEqual(1, data["version"])
        self.assertEqual("custom-req-123", data["request_id"])
        self.assertEqual("request", data["type"])
        self.assertEqual("ping", data["action"])
        self.assertEqual(12345, data["payload"]["timestamp_ms"])

    def test_parse_json_response_success(self):
        body = {
            "version": 1,
            "request_id": "req-1",
            "type": "response",
            "action": "ping",
            "success": True,
            "payload": {"pong": True},
        }
        raw_bytes = json.dumps(body).encode("utf-8")
        parsed = parse_json_response(raw_bytes, expected_request_id="req-1")
        self.assertTrue(parsed["success"])
        self.assertTrue(parsed["payload"]["pong"])

    def test_parse_json_response_request_id_mismatch(self):
        body = {
            "version": 1,
            "request_id": "req-2",
            "type": "response",
            "action": "ping",
            "success": True,
            "payload": {"pong": True},
        }
        raw_bytes = json.dumps(body).encode("utf-8")
        with self.assertRaises(ProtocolError):
            parse_json_response(raw_bytes, expected_request_id="req-1")

    def test_parse_json_response_error_raises_bridge_error(self):
        body = {
            "version": 1,
            "request_id": "req-err",
            "type": "response",
            "action": "get_app",
            "success": False,
            "error": {
                "code": "APP_NOT_FOUND",
                "message": "App not installed",
                "details": {"package_name": "com.unknown"},
            },
        }
        raw_bytes = json.dumps(body).encode("utf-8")
        with self.assertRaises(BridgeError) as ctx:
            parse_json_response(raw_bytes, expected_request_id="req-err")

        err = ctx.exception
        self.assertEqual("APP_NOT_FOUND", err.code)
        self.assertEqual("App not installed", err.message)
        self.assertEqual("com.unknown", err.details.get("package_name"))


class TestBinaryIconFrame(unittest.TestCase):

    def test_binary_icon_frame_roundtrip(self):
        raw_image = b"RIFF\x20\x00\x00\x00WEBPVP8 \x10\x00\x00\x00image-bytes-data"
        icon_frame = BinaryIconFrame(
            request_id="550e8400-e29b-41d4-a716-446655440000",
            mime_type="image/webp",
            width=128,
            height=128,
            icon_id="sha256:d41d8cd98f00b204e9800998ecf8427e",
            image_bytes=raw_image,
        )

        encoded = icon_frame.encode()
        decoded = BinaryIconFrame.decode(encoded)

        self.assertEqual(icon_frame.request_id, decoded.request_id)
        self.assertEqual(icon_frame.mime_type, decoded.mime_type)
        self.assertEqual(icon_frame.width, decoded.width)
        self.assertEqual(icon_frame.height, decoded.height)
        self.assertEqual(icon_frame.icon_id, decoded.icon_id)
        self.assertEqual(icon_frame.image_bytes, decoded.image_bytes)

    def test_binary_icon_frame_too_short_fails(self):
        with self.assertRaises(FramingError):
            BinaryIconFrame.decode(b"too-short")


class TestImageValidation(unittest.TestCase):

    def test_valid_png_signature(self):
        png_data = b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR"
        is_valid, msg = validate_image_bytes("image/png", png_data)
        self.assertTrue(is_valid)
        self.assertIn("PNG signature", msg)

    def test_invalid_png_signature(self):
        bad_png = b"NOT_A_PNG_FILE_DATA"
        is_valid, msg = validate_image_bytes("image/png", bad_png)
        self.assertFalse(is_valid)

    def test_valid_webp_signature(self):
        webp_data = b"RIFF\x24\x00\x00\x00WEBPVP8 "
        is_valid, msg = validate_image_bytes("image/webp", webp_data)
        self.assertTrue(is_valid)
        self.assertIn("WebP", msg)

    def test_invalid_webp_signature(self):
        bad_webp = b"RIFF\x24\x00\x00\x00JUNKDATA"
        is_valid, msg = validate_image_bytes("image/webp", bad_webp)
        self.assertFalse(is_valid)

    def test_empty_image_data_fails(self):
        is_valid, msg = validate_image_bytes("image/png", b"")
        self.assertFalse(is_valid)


if __name__ == "__main__":
    unittest.main()
