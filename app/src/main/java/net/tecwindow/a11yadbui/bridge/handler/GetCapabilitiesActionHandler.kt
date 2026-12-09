package net.tecwindow.a11yadbui.bridge.handler

import net.tecwindow.a11yadbui.bridge.device.DeviceInfoProvider
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import org.json.JSONArray
import org.json.JSONObject

class GetCapabilitiesActionHandler(
    private val deviceInfoProvider: DeviceInfoProvider
) : ActionHandler {

    override val actionName: String = ActionName.GET_CAPABILITIES

    override suspend fun handle(request: BridgeRequest): ActionExecutionResult {
        val payload = JSONObject().apply {
            put("protocol_version", deviceInfoProvider.protocolVersion)
            put("supported_protocol_versions", JSONArray(deviceInfoProvider.supportedProtocolVersions))
            put("bridge_version", deviceInfoProvider.bridgeVersion)
            put("bridge_package", deviceInfoProvider.bridgePackage)
            put("android_api_level", deviceInfoProvider.androidApiLevel)
            put("device_locale", deviceInfoProvider.deviceLocale)
            put("capabilities", JSONArray(deviceInfoProvider.capabilities))
            put("icon_formats", JSONArray(deviceInfoProvider.iconFormats))
            put("max_frame_size", deviceInfoProvider.maxFrameSize)
        }

        return ActionExecutionResult.Json(
            BridgeResponse.success(
                requestId = request.requestId,
                action = actionName,
                payload = payload
            )
        )
    }
}
