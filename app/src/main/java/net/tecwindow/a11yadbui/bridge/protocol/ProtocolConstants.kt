package net.tecwindow.a11yadbui.bridge.protocol

object ProtocolConstants {
    const val SOCKET_NAME = "a11yadbui_bridge"
    const val PROTOCOL_VERSION = 1

    const val FRAME_JSON: Byte = 0x01
    const val FRAME_BINARY: Byte = 0x02

    const val HEADER_SIZE = 5
    const val MAX_FRAME_SIZE = 10_485_760 // 10 MiB

    const val MIN_JSON_FRAME_SIZE = 2
    const val MIN_BINARY_FRAME_SIZE = 40

    /** Limited by the one-byte length prefix in binary icon frames. */
    const val MAX_REQUEST_ID_LENGTH = 255

    const val MAX_CONCURRENT_REQUESTS = 32
    const val MAX_CLIENTS = 16
    const val REQUEST_TIMEOUT_MS = 30_000L

    const val TYPE_REQUEST = "request"
    const val TYPE_RESPONSE = "response"

    val SUPPORTED_PROTOCOL_VERSIONS = listOf(1)
}

object ActionName {
    const val PING = "ping"
    const val GET_CAPABILITIES = "get_capabilities"
    const val GET_APPS = "get_apps"
    const val GET_APP = "get_app"
    const val GET_ICON = "get_icon"
    const val GET_PERMISSIONS = "get_permissions"
}

object ErrorCode {
    const val INVALID_REQUEST = "INVALID_REQUEST"
    const val UNSUPPORTED_VERSION = "UNSUPPORTED_VERSION"
    const val UNSUPPORTED_ACTION = "UNSUPPORTED_ACTION"
    const val INVALID_ARGUMENT = "INVALID_ARGUMENT"
    const val APP_NOT_FOUND = "APP_NOT_FOUND"
    const val ICON_NOT_FOUND = "ICON_NOT_FOUND"
    const val FRAME_TOO_LARGE = "FRAME_TOO_LARGE"
    const val TIMEOUT = "TIMEOUT"
    const val INTERNAL_ERROR = "INTERNAL_ERROR"
}
