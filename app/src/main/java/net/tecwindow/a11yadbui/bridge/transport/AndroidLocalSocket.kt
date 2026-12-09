package net.tecwindow.a11yadbui.bridge.transport

import android.net.LocalServerSocket
import android.net.LocalSocket
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import java.io.InputStream
import java.io.OutputStream

class AndroidLocalSocket(
    private val localSocket: LocalSocket
) : BridgeSocket {

    override val inputStream: InputStream
        get() = localSocket.inputStream

    override val outputStream: OutputStream
        get() = localSocket.outputStream

    override val isConnected: Boolean
        get() = localSocket.isConnected

    override val peerName: String
        get() = try {
            val cred = localSocket.peerCredentials
            "LocalSocket[pid=${cred?.pid}, uid=${cred?.uid}]"
        } catch (_: Throwable) {
            "LocalSocket"
        }

    override fun close() {
        try {
            localSocket.close()
        } catch (_: Throwable) {
            // Ignore close exceptions
        }
    }
}

class AndroidLocalServerSocket(
    val socketName: String = ProtocolConstants.SOCKET_NAME
) : BridgeServerSocket {

    private val serverSocket = LocalServerSocket(socketName)

    override fun accept(): BridgeSocket {
        val socket = serverSocket.accept()
        return AndroidLocalSocket(socket)
    }

    override fun close() {
        try {
            serverSocket.close()
        } catch (_: Throwable) {
            // Ignore close exceptions
        }
    }
}
