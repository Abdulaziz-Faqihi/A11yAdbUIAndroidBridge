package net.tecwindow.a11yadbui.bridge.transport

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.logging.BridgeLogger
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import java.io.Closeable
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class LocalSocketServer(
    private val actionDispatcher: ActionDispatcher,
    private val socketName: String = ProtocolConstants.SOCKET_NAME,
    private val serverSocketFactory: (String) -> BridgeServerSocket = { name -> AndroidLocalServerSocket(name) },
    private val externalScope: CoroutineScope? = null
) : Closeable {

    private val serverJob = SupervisorJob(externalScope?.coroutineContext?.get(Job))
    private val serverScope = CoroutineScope((externalScope?.coroutineContext ?: Dispatchers.IO) + serverJob)

    private val isRunningFlag = AtomicBoolean(false)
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
        while (serverScope.isActive && isRunningFlag.get()) {
            try {
                val currentServer = serverSocket ?: break
                val clientSocket = currentServer.accept()

                val session = ClientSession(
                    socket = clientSocket,
                    actionDispatcher = actionDispatcher,
                    parentScope = serverScope
                )

                activeSessions.add(session)
                session.start()

                // Clean up finished sessions
                activeSessions.removeIf { it.isClosed }
            } catch (e: IOException) {
                if (isRunningFlag.get()) {
                    BridgeLogger.w("Error accepting client connection: ${e.message}")
                }
                // Do not terminate server on individual accept errors
            } catch (e: Throwable) {
                if (isRunningFlag.get()) {
                    BridgeLogger.e("Unexpected error in server accept loop: ${e.message}", e)
                }
            }
        }
        BridgeLogger.i("Bridge server accept loop ended")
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
}
