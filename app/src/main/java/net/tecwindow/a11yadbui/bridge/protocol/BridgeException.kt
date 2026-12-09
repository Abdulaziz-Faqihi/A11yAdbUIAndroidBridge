package net.tecwindow.a11yadbui.bridge.protocol

import org.json.JSONArray
import org.json.JSONObject

open class BridgeException(
    val code: String,
    message: String,
    val details: JSONObject? = null,
    val requestId: String? = null,
    val action: String? = null,
    cause: Throwable? = null
) : Exception(message, cause)

class InvalidRequestException(
    message: String,
    requestId: String? = null,
    action: String? = null,
    details: JSONObject? = null,
    cause: Throwable? = null
) : BridgeException(ErrorCode.INVALID_REQUEST, message, details, requestId, action, cause)

class UnsupportedVersionException(
    val requestedVersion: Int,
    requestId: String? = null,
    action: String? = null
) : BridgeException(
    code = ErrorCode.UNSUPPORTED_VERSION,
    message = "Bridge requires protocol version 1 (client requested version $requestedVersion).",
    details = JSONObject().apply {
        put("supported_versions", JSONArray(ProtocolConstants.SUPPORTED_PROTOCOL_VERSIONS))
    },
    requestId = requestId,
    action = action
)

class UnsupportedActionException(
    action: String,
    requestId: String? = null
) : BridgeException(
    code = ErrorCode.UNSUPPORTED_ACTION,
    message = "Action '$action' is not supported.",
    requestId = requestId,
    action = action
)

class InvalidArgumentException(
    message: String,
    requestId: String? = null,
    action: String? = null,
    details: JSONObject? = null
) : BridgeException(ErrorCode.INVALID_ARGUMENT, message, details, requestId, action)
