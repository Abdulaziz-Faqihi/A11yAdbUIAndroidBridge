package net.tecwindow.a11yadbui.bridge.transport

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.system.Os
import android.system.OsConstants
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

    /**
     * True only for adbd (`shell`, or `root` after `adb root`) and this app. Abstract sockets have no
     * file permissions, so without this check any installed app could read the app list.
     */
    override val isTrustedPeer: Boolean
        get() = try {
            localSocket.peerCredentials.uid in setOf(Process.SHELL_UID, Process.ROOT_UID, Process.myUid())
        } catch (_: Exception) {
            false
        }

    override fun close() {
        // close() alone does not wake a thread that is blocked reading or writing.
        try {
            localSocket.shutdownInput()
            localSocket.shutdownOutput()
        } catch (_: Throwable) {
            // Already disconnected
        }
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
        // close() alone does not wake a thread that is blocked in accept().
        try {
            Os.shutdown(serverSocket.fileDescriptor, OsConstants.SHUT_RDWR)
        } catch (_: Throwable) {
            // Already closed
        }
        try {
            serverSocket.close()
        } catch (_: Throwable) {
            // Ignore close exceptions
        }
    }
}
