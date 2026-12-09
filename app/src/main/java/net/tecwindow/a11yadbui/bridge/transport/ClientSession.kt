package net.tecwindow.a11yadbui.bridge.transport

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.logging.BridgeLogger
import net.tecwindow.a11yadbui.bridge.protocol.BridgeException
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.FrameReader
import net.tecwindow.a11yadbui.bridge.protocol.FrameWriter
import net.tecwindow.a11yadbui.bridge.protocol.FramingException
import net.tecwindow.a11yadbui.bridge.protocol.JsonProtocolCodec
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

class ClientSession(
    private val socket: BridgeSocket,
    private val actionDispatcher: ActionDispatcher,
    parentScope: CoroutineScope
) : Closeable {

    private val sessionJob = Job(parentScope.coroutineContext[Job])
    private val sessionScope = CoroutineScope(parentScope.coroutineContext + sessionJob)
    private val isClosedFlag = AtomicBoolean(false)
    private val writeMutex = Mutex()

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

                // Process each request frame asynchronously to support concurrent multiplexing
                sessionScope.launch(Dispatchers.IO) {
                    processFrame(frame)
                }
            }
        } finally {
            close()
        }
    }

    private suspend fun processFrame(frame: BridgeFrame) {
        if (frame.type == ProtocolConstants.FRAME_JSON) {
            try {
                val request = JsonProtocolCodec.decodeRequest(frame)
                BridgeLogger.d("Received request: action=${request.action}, requestId=${request.requestId}")
                when (val result = actionDispatcher.dispatch(request)) {
                    is ActionExecutionResult.Json -> {
                        val responseFrame = JsonProtocolCodec.encodeResponse(result.response)
                        sendFrame(responseFrame)
                    }
                    is ActionExecutionResult.Binary -> {
                        sendFrame(result.frame)
                    }
                }
            } catch (e: BridgeException) {
                BridgeLogger.w("Protocol error from $peerName: ${e.message}")
                val errorResponse = BridgeResponse.error(
                    requestId = e.requestId ?: "unknown",
                    action = e.action ?: "unknown",
                    code = e.code,
                    message = e.message ?: "Protocol error",
                    details = e.details
                )
                try {
                    val errorFrame = JsonProtocolCodec.encodeResponse(errorResponse)
                    sendFrame(errorFrame)
                } catch (sendEx: Throwable) {
                    BridgeLogger.w("Failed to send error response to $peerName: ${sendEx.message}")
                }
            } catch (e: Throwable) {
                BridgeLogger.e("Unexpected error processing frame from $peerName: ${e.message}", e)
                val errorResponse = BridgeResponse.error(
                    requestId = "unknown",
                    action = "unknown",
                    code = ErrorCode.INTERNAL_ERROR,
                    message = e.message ?: "Internal server error"
                )
                try {
                    val errorFrame = JsonProtocolCodec.encodeResponse(errorResponse)
                    sendFrame(errorFrame)
                } catch (sendEx: Throwable) {
                    BridgeLogger.w("Failed to send error response to $peerName: ${sendEx.message}")
                }
            }
        } else {
            BridgeLogger.w("Unexpected frame type received from client $peerName: ${frame.type}")
            val errorResponse = BridgeResponse.error(
                requestId = "unknown",
                action = "unknown",
                code = ErrorCode.INVALID_REQUEST,
                message = "Unsupported incoming frame type: ${frame.type}"
            )
            try {
                val errorFrame = JsonProtocolCodec.encodeResponse(errorResponse)
                sendFrame(errorFrame)
            } catch (sendEx: Throwable) {
                BridgeLogger.w("Failed to send error response to $peerName: ${sendEx.message}")
            }
        }
    }

    suspend fun sendFrame(frame: BridgeFrame) {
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
        }
    }
}
