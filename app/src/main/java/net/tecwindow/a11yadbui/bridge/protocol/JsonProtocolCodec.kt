package net.tecwindow.a11yadbui.bridge.protocol

import org.json.JSONException
import org.json.JSONObject

object JsonProtocolCodec {

    @Throws(BridgeException::class)
    fun decodeRequest(frame: BridgeFrame): BridgeRequest {
        if (frame.type != ProtocolConstants.FRAME_JSON) {
            throw InvalidRequestException(
                "Expected JSON frame (0x01), got 0x${frame.type.toString(16).padStart(2, '0')}"
            )
        }

        val jsonString = frame.payload.toString(Charsets.UTF_8)
        val json = try {
            JSONObject(jsonString)
        } catch (e: JSONException) {
            throw InvalidRequestException("Malformed JSON request: ${e.message}", cause = e)
        }

        val requestId = json.optString("request_id", "").ifBlank { null }
        val action = json.optString("action", "").ifBlank { null }

        if (!json.has("version")) {
            throw InvalidRequestException("Missing required field 'version'", requestId, action)
        }

        val version = json.optInt("version", -1)
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw UnsupportedVersionException(version, requestId, action)
        }

        if (requestId == null) {
            throw InvalidRequestException("Missing or blank required field 'request_id'", null, action)
        }

        if (!json.has("type") || json.optString("type") != ProtocolConstants.TYPE_REQUEST) {
            throw InvalidRequestException(
                "Field 'type' must be '${ProtocolConstants.TYPE_REQUEST}'",
                requestId,
                action
            )
        }

        if (action == null) {
            throw InvalidRequestException("Missing or blank required field 'action'", requestId, null)
        }

        val payload = json.optJSONObject("payload") ?: JSONObject()

        return BridgeRequest(
            version = version,
            requestId = requestId,
            type = ProtocolConstants.TYPE_REQUEST,
            action = action,
            payload = payload
        )
    }

    fun encodeResponse(response: BridgeResponse): BridgeFrame {
        val json = JSONObject().apply {
            put("version", response.version)
            put("request_id", response.requestId)
            put("type", response.type)
            put("action", response.action)
            put("success", response.success)

            if (response.success) {
                put("payload", response.payload ?: JSONObject())
            } else {
                val errorObj = JSONObject().apply {
                    put("code", response.error?.code ?: ErrorCode.INTERNAL_ERROR)
                    put("message", response.error?.message ?: "Internal error")
                    if (response.error?.details != null) {
                        put("details", response.error.details)
                    }
                }
                put("error", errorObj)
            }
        }

        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        return BridgeFrame(ProtocolConstants.FRAME_JSON, bytes)
    }
}
