package net.tecwindow.a11yadbui.bridge

import net.tecwindow.a11yadbui.bridge.transport.BridgeSocket
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class MockBridgeSocketPair(serverTrustsClient: Boolean = true) {
    // Client writes to clientOut -> Server reads from serverIn
    private val clientOut = PipedOutputStream()
    private val serverIn = PipedInputStream(clientOut, 1024 * 1024)

    // Server writes to serverOut -> Client reads from clientIn
    private val serverOut = PipedOutputStream()
    private val clientIn = PipedInputStream(serverOut, 1024 * 1024)

    private val isClientClosed = AtomicBoolean(false)
    private val isServerClosed = AtomicBoolean(false)

    val serverSocket: BridgeSocket = object : BridgeSocket {
        override val inputStream: InputStream = serverIn
        override val outputStream: OutputStream = serverOut
        override val isConnected: Boolean get() = !isServerClosed.get() && !isClientClosed.get()
        override val isTrustedPeer: Boolean = serverTrustsClient
        override val peerName: String = "MockClientPeer"

        override fun close() {
            if (isServerClosed.compareAndSet(false, true)) {
                try { serverIn.close() } catch (_: Throwable) {}
                try { serverOut.close() } catch (_: Throwable) {}
            }
        }
    }

    val clientSocket: BridgeSocket = object : BridgeSocket {
        override val inputStream: InputStream = clientIn
        override val outputStream: OutputStream = clientOut
        override val isConnected: Boolean get() = !isClientClosed.get() && !isServerClosed.get()
        override val isTrustedPeer: Boolean = true
        override val peerName: String = "MockServerPeer"

        override fun close() {
            if (isClientClosed.compareAndSet(false, true)) {
                try { clientIn.close() } catch (_: Throwable) {}
                try { clientOut.close() } catch (_: Throwable) {}
            }
        }
    }
}
