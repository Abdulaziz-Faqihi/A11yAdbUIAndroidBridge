package net.tecwindow.a11yadbui.bridge.handler

import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse

sealed interface ActionExecutionResult {
    data class Json(val response: BridgeResponse) : ActionExecutionResult
    data class Binary(val frame: BridgeFrame) : ActionExecutionResult
}
