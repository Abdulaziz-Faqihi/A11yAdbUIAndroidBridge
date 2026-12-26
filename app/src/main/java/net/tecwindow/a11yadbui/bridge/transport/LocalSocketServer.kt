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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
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
    @Volatile
    private var acceptJob: Job? = null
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
                serverSocket = bindWithRetry()
            } catch (e: Exception) {
                isRunningFlag.set(false)
                BridgeLogger.e("Failed to create server socket on $socketName: ${e.message}", e)
                throw e
            }

            acceptJob = serverScope.launch(Dispatchers.IO) {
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
                    // teardown(), not stop(): we *are* the accept loop, and stop() waits for
                    // this loop to finish, which would be waiting on ourselves.
                    teardown()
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

    /**
     * Binds the listening socket, retrying briefly if the name is still taken.
     *
     * An immediate rebind can still lose a race with a previous instance whose accept loop
     * has only just been released, so a short retry turns a fatal `Address already in use`
     * into a slightly slower start instead of a bridge that dies on startup.
     */
    private fun bindWithRetry(): BridgeServerSocket {
        var lastError: Exception? = null
        repeat(BIND_ATTEMPTS) { attempt ->
            try {
                return serverSocketFactory(socketName)
            } catch (e: Exception) {
                lastError = e
                if (attempt < BIND_ATTEMPTS - 1) {
                    BridgeLogger.w("Socket name $socketName is still busy, retrying: ${e.message}")
                    Thread.sleep(BIND_RETRY_DELAY_MS)
                }
            }
        }
        throw lastError ?: IllegalStateException("Could not bind $socketName")
    }

    /**
     * Releases every resource and returns the accept loop's job, which the caller may wait on.
     *
     * Separated from [stop] so that the wait happens outside this monitor: the accept loop
     * itself tears down on the fatal path, and a wait held under the lock would deadlock the
     * two against each other.
     */
    @Synchronized
    private fun teardown(): Job? {
        if (!isRunningFlag.compareAndSet(true, false)) return null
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

        val job = acceptJob
        acceptJob = null

        try {
            serverScope.cancel()
        } catch (_: Throwable) {
        }
        return job
    }

    fun stop() {
        val job = teardown() ?: return
        // Wait for the accept loop to actually leave accept() before returning. Closing the
        // socket only makes the blocked accept() throw; until that coroutine unwinds, the
        // abstract socket name can still be held, and the desktop restarts the service
        // immediately after stopping it, so the next bind would fail and the service would
        // stop itself with nothing to show the user. Bounded, and never reached from the
        // accept loop itself (see teardown()).
        runBlocking {
            if (withTimeoutOrNull(STOP_AWAIT_MS) { job.join() } == null) {
                BridgeLogger.w("Accept loop did not finish within $STOP_AWAIT_MS ms")
            }
        }
    }

    override fun close() {
        stop()
    }

    private companion object {
        const val MAX_ACCEPT_FAILURES = 10
        const val ACCEPT_RETRY_DELAY_MS = 100L

        /** How long stop() waits for the accept loop; short enough never to risk an ANR. */
        const val STOP_AWAIT_MS = 500L
        const val BIND_ATTEMPTS = 5
        const val BIND_RETRY_DELAY_MS = 60L
    }
}
