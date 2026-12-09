package net.tecwindow.a11yadbui.bridge.protocol

import org.json.JSONObject

data class BridgeRequest(
    val version: Int,
    val requestId: String,
    val type: String,
    val action: String,
    val payload: JSONObject
)

data class BridgeError(
    val code: String,
    val message: String,
    val details: JSONObject? = null
)

data class BridgeResponse(
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val requestId: String,
    val type: String = ProtocolConstants.TYPE_RESPONSE,
    val action: String,
    val success: Boolean,
    val payload: JSONObject? = null,
    val error: BridgeError? = null
) {
    companion object {
        fun success(
            requestId: String,
            action: String,
            payload: JSONObject = JSONObject(),
            version: Int = ProtocolConstants.PROTOCOL_VERSION
        ): BridgeResponse = BridgeResponse(
            version = version,
            requestId = requestId,
            action = action,
            success = true,
            payload = payload,
            error = null
        )

        fun error(
            requestId: String,
            action: String,
            code: String,
            message: String,
            details: JSONObject? = null,
            version: Int = ProtocolConstants.PROTOCOL_VERSION
        ): BridgeResponse = BridgeResponse(
            version = version,
            requestId = requestId,
            action = action,
            success = false,
            payload = null,
            error = BridgeError(code = code, message = message, details = details)
        )
    }
}
