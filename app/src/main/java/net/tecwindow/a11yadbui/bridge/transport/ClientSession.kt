package net.tecwindow.a11yadbui.bridge.transport

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.logging.BridgeLogger
import net.tecwindow.a11yadbui.bridge.protocol.BridgeException
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.FrameReader
import net.tecwindow.a11yadbui.bridge.protocol.FrameWriter
import net.tecwindow.a11yadbui.bridge.protocol.FramingException
import net.tecwindow.a11yadbui.bridge.protocol.InvalidRequestException
import net.tecwindow.a11yadbui.bridge.protocol.JsonProtocolCodec
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

class ClientSession(
    private val socket: BridgeSocket,
    private val actionDispatcher: ActionDispatcher,
    parentScope: CoroutineScope,
    private val requestTimeoutMs: Long = ProtocolConstants.REQUEST_TIMEOUT_MS,
    private val onClosed: (ClientSession) -> Unit = {}
) : Closeable {

    // Supervisor: a request coroutine that fails must not take the session down with it.
    // dispatchWithTimeout runs each handler with async() in this scope, and under a plain
    // Job a single unexpected throw would cancel the scope, killing the read loop and the
    // writer before the INTERNAL_ERROR response could be sent. The client would then see an
    // abrupt disconnect with no explanation. Only ActionDispatcher's catch-all kept that
    // from happening, which is far too much weight for one catch block to carry.
    private val sessionJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val sessionScope = CoroutineScope(parentScope.coroutineContext + sessionJob)
    private val isClosedFlag = AtomicBoolean(false)
    private val writeMutex = Mutex()
    private val requestSlots = Semaphore(ProtocolConstants.MAX_CONCURRENT_REQUESTS)

    private val frameReader = FrameReader(socket.inputStream)
    private val frameWriter = FrameWriter(socket.outputStream)

    val peerName: String = socket.peerName
    val isClosed: Boolean
        get() = isClosedFlag.get()

    fun start() {
        BridgeLogger.i("Client connected: $peerName")
        sessionScope.launch(Dispatchers.IO) {
            runReadLoop()
        }
    }

    private suspend fun runReadLoop() {
        try {
            while (sessionScope.isActive && !isClosedFlag.get()) {
                val frame = try {
                    frameReader.readFrame()
                } catch (e: FramingException) {
                    BridgeLogger.w("Framing violation from client $peerName: ${e.message}. Terminating connection.")
                    break
                } catch (e: IOException) {
                    if (sessionScope.isActive && !isClosedFlag.get()) {
                        BridgeLogger.d("Client $peerName read error: ${e.message}")
                    }
                    break
                }

                if (frame == null) {
                    BridgeLogger.i("Client $peerName disconnected cleanly (EOF)")
                    break
                }

                // Requests run concurrently. Stop reading once the limit is reached, which makes the
                // client wait instead of letting it queue unbounded work.
                requestSlots.acquire()
                sessionScope.launch(Dispatchers.IO) {
                    processFrame(frame)
                }.invokeOnCompletion { requestSlots.release() }
            }
        } finally {
            close()
        }
    }

    private suspend fun processFrame(frame: BridgeFrame) {
        var requestId = UNKNOWN
        var action = UNKNOWN
        val response = try {
            if (frame.type != ProtocolConstants.FRAME_JSON) {
                throw InvalidRequestException("Unsupported incoming frame type: ${frame.type}")
            }
            val request = JsonProtocolCodec.decodeRequest(frame)
            requestId = request.requestId
            action = request.action
            BridgeLogger.d("Received request: action=$action, requestId=$requestId")

            when (val result = dispatchWithTimeout(request)) {
                is ActionExecutionResult.Json -> JsonProtocolCodec.encodeResponse(result.response)
                is ActionExecutionResult.Binary -> result.frame
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: BridgeException) {
            BridgeLogger.w("Protocol error from $peerName: ${e.message}")
            requestId = e.requestId ?: requestId
            action = e.action ?: action
            errorFrame(requestId, action, e.code, e.message ?: "Protocol error", e.details)
        } catch (e: Throwable) {
            BridgeLogger.e("Unexpected error processing frame from $peerName: ${e.message}", e)
            errorFrame(requestId, action, ErrorCode.INTERNAL_ERROR, e.message ?: "Internal server error")
        }

        if (response.payload.size > ProtocolConstants.MAX_FRAME_SIZE) {
            BridgeLogger.w("Response to $requestId is too large: ${response.payload.size} bytes")
            sendFrame(
                errorFrame(
                    requestId,
                    action,
                    ErrorCode.FRAME_TOO_LARGE,
                    "Response of ${response.payload.size} bytes exceeds the limit of ${ProtocolConstants.MAX_FRAME_SIZE} bytes."
                )
            )
        } else {
            sendFrame(response)
        }
    }

    /**
     * Runs the handler in its own coroutine, so that the timeout fires even while the handler is
     * stuck in a blocking system call that cannot be cancelled.
     */
    private suspend fun dispatchWithTimeout(request: BridgeRequest): ActionExecutionResult {
        val work = sessionScope.async(Dispatchers.IO) { actionDispatcher.dispatch(request) }
        return withTimeoutOrNull(requestTimeoutMs) { work.await() } ?: run {
            work.cancel()
            throw BridgeException(
                code = ErrorCode.TIMEOUT,
                message = "Action '${request.action}' timed out after $requestTimeoutMs ms.",
                requestId = request.requestId,
                action = request.action
            )
        }
    }

    private fun errorFrame(
        requestId: String,
        action: String,
        code: String,
        message: String,
        details: JSONObject? = null
    ): BridgeFrame = JsonProtocolCodec.encodeResponse(
        BridgeResponse.error(requestId, action, code, message, details)
    )

    private suspend fun sendFrame(frame: BridgeFrame) {
        if (isClosedFlag.get()) return
        writeMutex.withLock {
            try {
                frameWriter.writeFrame(frame)
            } catch (e: IOException) {
                BridgeLogger.w("Failed to write frame to $peerName: ${e.message}")
                close()
            }
        }
    }

    override fun close() {
        if (isClosedFlag.compareAndSet(false, true)) {
            BridgeLogger.i("Closing session for $peerName")
            try {
                sessionScope.cancel()
            } catch (_: Throwable) {
            }
            try {
                socket.close()
            } catch (_: Throwable) {
            }
            onClosed(this)
        }
    }

    private companion object {
        const val UNKNOWN = "unknown"
    }
}
