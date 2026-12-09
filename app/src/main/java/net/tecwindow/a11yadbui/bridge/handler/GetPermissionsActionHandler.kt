package net.tecwindow.a11yadbui.bridge.handler

import net.tecwindow.a11yadbui.bridge.apps.repository.ApplicationRepository
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeException
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import org.json.JSONObject

class GetPermissionsActionHandler(
    private val repository: ApplicationRepository
) : ActionHandler {

    override val actionName: String = ActionName.GET_PERMISSIONS

    override suspend fun handle(request: BridgeRequest): ActionExecutionResult {
        val packageName = request.requirePackageName()

        val appPermissions = repository.getAppPermissions(packageName)
            ?: throw BridgeException(
                code = ErrorCode.APP_NOT_FOUND,
                message = "Application '$packageName' is not installed on device.",
                details = JSONObject().apply {
                    put("package_name", packageName)
                },
                requestId = request.requestId,
                action = actionName
            )

        return ActionExecutionResult.Json(
            BridgeResponse.success(
                requestId = request.requestId,
                action = actionName,
                payload = appPermissions.toJsonObject()
            )
        )
    }
}
