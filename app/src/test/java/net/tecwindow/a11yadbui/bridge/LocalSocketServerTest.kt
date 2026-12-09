package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.runBlocking
import net.tecwindow.a11yadbui.bridge.device.MockDeviceInfoProvider
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.GetCapabilitiesActionHandler
import net.tecwindow.a11yadbui.bridge.handler.PingActionHandler
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.FrameReader
import net.tecwindow.a11yadbui.bridge.protocol.FrameWriter
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import net.tecwindow.a11yadbui.bridge.transport.BridgeServerSocket
import net.tecwindow.a11yadbui.bridge.transport.BridgeSocket
import net.tecwindow.a11yadbui.bridge.transport.LocalSocketServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class LocalSocketServerTest {

    private class MockBridgeServerSocket : BridgeServerSocket {
        private val isClosed = AtomicBoolean(false)
        val incomingConnections = ArrayBlockingQueue<BridgeSocket>(10)

        override fun accept(): BridgeSocket {
            while (!isClosed.get()) {
                val socket = incomingConnections.poll(100, TimeUnit.MILLISECONDS)
                if (socket != null) return socket
            }
            throw IOException("Server socket closed")
        }

        override fun close() {
            isClosed.set(true)
        }
    }

    @Test
    fun testServerLifecycleAndMultipleClients() = runBlocking {
        val mockServerSocket = MockBridgeServerSocket()
        val mockDeviceInfo = MockDeviceInfoProvider()
        val dispatcher = ActionDispatcher(
            PingActionHandler(mockDeviceInfo),
            GetCapabilitiesActionHandler(mockDeviceInfo)
        )

        val server = LocalSocketServer(
            actionDispatcher = dispatcher,
            socketName = "test_bridge",
            serverSocketFactory = { mockServerSocket }
        )

        assertFalse(server.isRunning)
        server.start()
        assertTrue(server.isRunning)

        // Client 1 connects and sends ping
        val pair1 = MockBridgeSocketPair()
        mockServerSocket.incomingConnections.offer(pair1.serverSocket)

        val writer1 = FrameWriter(pair1.clientSocket.outputStream)
        val reader1 = FrameReader(pair1.clientSocket.inputStream)

        val pingReq = """
            {"version":1,"request_id":"c1-ping","type":"request","action":"ping","payload":{}}
        """.trimIndent()
        writer1.writeFrame(BridgeFrame(ProtocolConstants.FRAME_JSON, pingReq.toByteArray(Charsets.UTF_8)))

        val respFrame1 = reader1.readFrame()
        assertNotNull(respFrame1)
        val respJson1 = JSONObject(respFrame1!!.payload.toString(Charsets.UTF_8))
        assertEquals("c1-ping", respJson1.getString("request_id"))
        assertTrue(respJson1.getBoolean("success"))

        // Client 1 disconnects
        pair1.clientSocket.close()

        // Broken Client 2 sends invalid framing (violates protocol)
        val pair2 = MockBridgeSocketPair()
        mockServerSocket.incomingConnections.offer(pair2.serverSocket)
        // Send bad framing: 0-length frame
        pair2.clientSocket.outputStream.write(byteArrayOf(0, 0, 0, 0, 1))
        pair2.clientSocket.outputStream.flush()
        assertNull("server must close the broken client", FrameReader(pair2.clientSocket.inputStream).readFrame())

        // Verify server is STILL running after broken client!
        assertTrue(server.isRunning)

        // Client 3 connects normally and succeeds
        val pair3 = MockBridgeSocketPair()
        mockServerSocket.incomingConnections.offer(pair3.serverSocket)

        val writer3 = FrameWriter(pair3.clientSocket.outputStream)
        val reader3 = FrameReader(pair3.clientSocket.inputStream)

        val capsReq = """
            {"version":1,"request_id":"c3-caps","type":"request","action":"get_capabilities","payload":{}}
        """.trimIndent()
        writer3.writeFrame(BridgeFrame(ProtocolConstants.FRAME_JSON, capsReq.toByteArray(Charsets.UTF_8)))

        val respFrame3 = reader3.readFrame()
        assertNotNull(respFrame3)
        val respJson3 = JSONObject(respFrame3!!.payload.toString(Charsets.UTF_8))
        assertEquals("c3-caps", respJson3.getString("request_id"))
        assertTrue(respJson3.getBoolean("success"))

        // Stop server
        server.stop()
        assertFalse(server.isRunning)
    }

    @Test
    fun testUntrustedPeerIsRejected() {
        val serverSocket = MockBridgeServerSocket()
        val server = LocalSocketServer(
            actionDispatcher = ActionDispatcher(PingActionHandler(MockDeviceInfoProvider())),
            serverSocketFactory = { serverSocket }
        )
        server.start()

        val untrusted = MockBridgeSocketPair(serverTrustsClient = false)
        serverSocket.incomingConnections.offer(untrusted.serverSocket)

        assertNull(FrameReader(untrusted.clientSocket.inputStream).readFrame())
        assertEquals(0, server.activeSessionCount)
        server.stop()
    }

    @Test
    fun testClosedSessionIsForgottenWithoutANewConnection() {
        val serverSocket = MockBridgeServerSocket()
        val server = LocalSocketServer(
            actionDispatcher = ActionDispatcher(PingActionHandler(MockDeviceInfoProvider())),
            serverSocketFactory = { serverSocket }
        )
        server.start()

        val pair = MockBridgeSocketPair()
        serverSocket.incomingConnections.offer(pair.serverSocket)
        pair.clientSocket.outputStream.write(byteArrayOf(0, 0, 0, 0, 1))
        pair.clientSocket.outputStream.flush()
        assertNull(FrameReader(pair.clientSocket.inputStream).readFrame())

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (server.activeSessionCount > 0 && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(0, server.activeSessionCount)
        server.stop()
    }

    @Test
    fun testPermanentAcceptFailureStopsTheServer() {
        val failed = CountDownLatch(1)
        val server = LocalSocketServer(
            actionDispatcher = ActionDispatcher(),
            serverSocketFactory = {
                object : BridgeServerSocket {
                    override fun accept(): BridgeSocket = throw IOException("broken")
                    override fun close() {}
                }
            },
            onFatalError = { failed.countDown() }
        )
        server.start()

        assertTrue("onFatalError was not called", failed.await(15, TimeUnit.SECONDS))
        assertFalse(server.isRunning)
    }
}
