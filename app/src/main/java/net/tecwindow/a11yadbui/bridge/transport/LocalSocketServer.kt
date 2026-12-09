package net.tecwindow.a11yadbui.bridge.transport

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.logging.BridgeLogger
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import java.io.Closeable
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class LocalSocketServer(
    private val actionDispatcher: ActionDispatcher,
    private val socketName: String = ProtocolConstants.SOCKET_NAME,
    private val serverSocketFactory: (String) -> BridgeServerSocket = { name -> AndroidLocalServerSocket(name) },
    private val externalScope: CoroutineScope? = null,
    private val onFatalError: (Throwable) -> Unit = {}
) : Closeable {

    private val serverJob = SupervisorJob(externalScope?.coroutineContext?.get(Job))
    private val serverScope = CoroutineScope((externalScope?.coroutineContext ?: Dispatchers.IO) + serverJob)

    private val isRunningFlag = AtomicBoolean(false)
    @Volatile
    private var serverSocket: BridgeServerSocket? = null
    private val activeSessions = Collections.newSetFromMap(ConcurrentHashMap<ClientSession, Boolean>())

    val isRunning: Boolean
        get() = isRunningFlag.get()

    val activeSessionCount: Int
        get() = activeSessions.size

    @Synchronized
    fun start() {
        if (isRunningFlag.compareAndSet(false, true)) {
            BridgeLogger.i("Starting A11yAdbUI Bridge Server on localabstract:$socketName")
            try {
                serverSocket = serverSocketFactory(socketName)
            } catch (e: Exception) {
                isRunningFlag.set(false)
                BridgeLogger.e("Failed to create server socket on $socketName: ${e.message}", e)
                throw e
            }

            serverScope.launch(Dispatchers.IO) {
                runAcceptLoop()
            }
        }
    }

    private suspend fun runAcceptLoop() {
        BridgeLogger.i("Bridge server accept loop running for $socketName")
        var consecutiveFailures = 0
        while (serverScope.isActive && isRunningFlag.get()) {
            try {
                val currentServer = serverSocket ?: break
                val clientSocket = currentServer.accept()
                consecutiveFailures = 0
                openSession(clientSocket)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!isRunningFlag.get()) break
                consecutiveFailures++
                BridgeLogger.w("Error accepting client connection ($consecutiveFailures): ${e.message}", e)
                if (consecutiveFailures >= MAX_ACCEPT_FAILURES) {
                    BridgeLogger.e("Too many accept failures, stopping bridge server", e)
                    stop()
                    onFatalError(e)
                    break
                }
                delay(ACCEPT_RETRY_DELAY_MS * consecutiveFailures)
            }
        }
        BridgeLogger.i("Bridge server accept loop ended")
    }

    private fun openSession(clientSocket: BridgeSocket) {
        if (!clientSocket.isTrustedPeer) {
            BridgeLogger.w("Rejected untrusted peer: ${clientSocket.peerName}")
            clientSocket.close()
            return
        }
        if (activeSessions.size >= ProtocolConstants.MAX_CLIENTS) {
            BridgeLogger.w("Rejected ${clientSocket.peerName}: too many clients")
            clientSocket.close()
            return
        }

        val session = ClientSession(
            socket = clientSocket,
            actionDispatcher = actionDispatcher,
            parentScope = serverScope,
            onClosed = { activeSessions.remove(it) }
        )
        activeSessions.add(session)
        session.start()
        // stop() may have run between accept() and add(), and would have missed this session.
        if (!isRunningFlag.get()) session.close()
    }

    @Synchronized
    fun stop() {
        if (isRunningFlag.compareAndSet(true, false)) {
            BridgeLogger.i("Stopping A11yAdbUI Bridge Server on localabstract:$socketName")

            try {
                serverSocket?.close()
            } catch (e: Throwable) {
                BridgeLogger.w("Error closing server socket: ${e.message}")
            }
            serverSocket = null

            for (session in activeSessions) {
                try {
                    session.close()
                } catch (e: Throwable) {
                    BridgeLogger.w("Error closing client session: ${e.message}")
                }
            }
            activeSessions.clear()

            try {
                serverScope.cancel()
            } catch (_: Throwable) {
            }
        }
    }

    override fun close() {
        stop()
    }

    private companion object {
        const val MAX_ACCEPT_FAILURES = 10
        const val ACCEPT_RETRY_DELAY_MS = 100L
    }
}
