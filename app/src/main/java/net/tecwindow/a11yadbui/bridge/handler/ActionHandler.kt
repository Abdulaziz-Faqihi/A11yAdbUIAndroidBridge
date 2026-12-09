package net.tecwindow.a11yadbui.bridge.handler

import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest

interface ActionHandler {
    val actionName: String
    suspend fun handle(request: BridgeRequest): ActionExecutionResult
}
