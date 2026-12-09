package net.tecwindow.a11yadbui.bridge.transport

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

interface BridgeSocket : Closeable {
    val inputStream: InputStream
    val outputStream: OutputStream
    val isConnected: Boolean
    val peerName: String get() = "client"

    /** Whether the peer is allowed to use the bridge. */
    val isTrustedPeer: Boolean
    override fun close()
}

interface BridgeServerSocket : Closeable {
    fun accept(): BridgeSocket
    override fun close()
}
