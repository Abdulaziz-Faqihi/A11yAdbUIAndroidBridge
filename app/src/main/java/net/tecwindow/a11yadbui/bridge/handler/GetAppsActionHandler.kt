package net.tecwindow.a11yadbui.bridge.handler

import net.tecwindow.a11yadbui.bridge.apps.model.AppFilter
import net.tecwindow.a11yadbui.bridge.apps.repository.ApplicationRepository
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import org.json.JSONArray
import org.json.JSONObject

class GetAppsActionHandler(
    private val repository: ApplicationRepository
) : ActionHandler {

    override val actionName: String = ActionName.GET_APPS

    override suspend fun handle(request: BridgeRequest): ActionExecutionResult {
        val filter = AppFilter.fromJsonObject(request.payload, request.requestId, actionName)
        val apps = repository.getInstalledApps(filter)

        val appsArray = JSONArray()
        for (app in apps) {
            appsArray.put(app.toJsonObject())
        }

        val payload = JSONObject().apply {
            put("total_count", apps.size)
            put("apps", appsArray)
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
