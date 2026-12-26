package net.tecwindow.a11yadbui.bridge.handler

import kotlinx.coroutines.CancellationException
import net.tecwindow.a11yadbui.bridge.logging.BridgeLogger
import net.tecwindow.a11yadbui.bridge.protocol.BridgeException
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode

/**
 * Routes a request to its handler and turns any failure into an error response.
 *
 * Open so that a test can substitute a dispatcher that throws: the catch-all below means a
 * handler can never make `dispatch` throw, and the session's own resilience to a throwing
 * dispatcher has to be testable independently of it.
 */
open class ActionDispatcher(
    private val handlers: Map<String, ActionHandler>
) {
    constructor(vararg handlerList: ActionHandler) : this(
        handlerList.associateBy { it.actionName }
    )

    open suspend fun dispatch(request: BridgeRequest): ActionExecutionResult {
        val handler = handlers[request.action]
        if (handler == null) {
            BridgeLogger.w("No handler registered for action: ${request.action} (requestId=${request.requestId})")
            return ActionExecutionResult.Json(
                BridgeResponse.error(
                    requestId = request.requestId,
                    action = request.action,
                    code = ErrorCode.UNSUPPORTED_ACTION,
                    message = "Action '${request.action}' is not supported."
                )
            )
        }

        return try {
            BridgeLogger.d("Handling request: action=${request.action}, requestId=${request.requestId}")
            val result = handler.handle(request)
            BridgeLogger.d("Handled request successfully: action=${request.action}, requestId=${request.requestId}")
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: BridgeException) {
            BridgeLogger.w("Bridge exception handling action ${request.action}: ${e.message}", e)
            ActionExecutionResult.Json(
                BridgeResponse.error(
                    requestId = request.requestId,
                    action = request.action,
                    code = e.code,
                    message = e.message ?: "Bridge exception",
                    details = e.details
                )
            )
        } catch (e: Throwable) {
            BridgeLogger.e("Unexpected exception handling action ${request.action}: ${e.message}", e)
            ActionExecutionResult.Json(
                BridgeResponse.error(
                    requestId = request.requestId,
                    action = request.action,
                    code = ErrorCode.INTERNAL_ERROR,
                    message = e.message ?: "Internal server error"
                )
            )
        }
    }
}
