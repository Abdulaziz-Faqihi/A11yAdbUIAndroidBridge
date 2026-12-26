package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.icons.cache.MemoryLruIconCache
import net.tecwindow.a11yadbui.bridge.icons.model.IconCacheKey
import net.tecwindow.a11yadbui.bridge.icons.model.IconData
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.FrameReader
import net.tecwindow.a11yadbui.bridge.protocol.FrameWriter
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import net.tecwindow.a11yadbui.bridge.transport.BridgeServerSocket
import net.tecwindow.a11yadbui.bridge.transport.BridgeSocket
import net.tecwindow.a11yadbui.bridge.transport.ClientSession
import net.tecwindow.a11yadbui.bridge.transport.LocalSocketServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Regression tests for the runtime defects fixed alongside this file.
 *
 * Each one pins a failure the user meets rather than one the test suite caught: a bridge
 * that dies on restart, a session that disappears instead of reporting an error, and a cache
 * bounded by the wrong unit.
 */
class BridgeRuntimeDefectsTest {

    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    // --- The accept loop must be gone before stop() returns -------------------------------

    private class SlowAcceptSocket : BridgeServerSocket {
        private val isClosed = AtomicBoolean(false)
        val acceptLeft = CountDownLatch(1)

        override fun accept(): BridgeSocket {
            try {
                // Stands in for a real accept() blocked in the kernel: it only returns once
                // the socket is closed under it.
                while (!isClosed.get()) {
                    Thread.sleep(POLL_MS)
                }
                throw IOException("Server socket closed")
            } finally {
                acceptLeft.countDown()
            }
        }

        override fun close() {
            isClosed.set(true)
        }

        private companion object {
            const val POLL_MS = 20L
        }
    }

    @Test
    fun stopWaitsForTheAcceptLoopSoTheSocketNameIsFree() {
        val socket = SlowAcceptSocket()
        val server = LocalSocketServer(
            actionDispatcher = ActionDispatcher(),
            socketName = "test-stop-waits",
            serverSocketFactory = { socket },
            externalScope = scope
        )
        server.start()
        // Let the loop reach accept() before stopping it.
        Thread.sleep(60)

        server.stop()

        // Not "eventually": by the time stop() returns, accept() must already have been left.
        // The desktop stops the service and starts it again immediately, and a loop still
        // inside accept() can keep the abstract socket name, so the next bind fails and the
        // service stops itself with nothing to show the user.
        assertEquals(
            "stop() returned while the accept loop was still inside accept()",
            0L,
            socket.acceptLeft.count
        )
        assertTrue(!server.isRunning)
    }

    @Test
    fun aSecondServerCanTakeTheSameNameRightAfterStop() {
        repeat(2) {
            val socket = SlowAcceptSocket()
            val server = LocalSocketServer(
                actionDispatcher = ActionDispatcher(),
                socketName = "test-restart",
                serverSocketFactory = { socket },
                externalScope = scope
            )
            server.start()
            Thread.sleep(30)
            server.stop()
            assertEquals(0L, socket.acceptLeft.count)
        }
    }

    // --- A failing request must not take the session with it ------------------------------

    private class ThrowingDispatcher : ActionDispatcher() {
        var calls = 0
        override suspend fun dispatch(request: BridgeRequest): ActionExecutionResult {
            calls++
            // Thrown from inside the session's own scope, which is what the catch-all inside
            // the real ActionDispatcher makes impossible to reach through a handler.
            throw IllegalStateException("handler exploded")
        }
    }

    @Test
    fun anUnexpectedFailureAnswersWithAnErrorAndKeepsTheSessionAlive() {
        val dispatcher = ThrowingDispatcher()
        val pair = MockBridgeSocketPair()
        val session = ClientSession(
            socket = pair.serverSocket,
            actionDispatcher = dispatcher,
            parentScope = scope
        )
        session.start()

        val writer = FrameWriter(pair.clientSocket.outputStream)
        val reader = FrameReader(pair.clientSocket.inputStream)

        val first = exchange(writer, reader, "r1")
        assertEquals(ErrorCode.INTERNAL_ERROR, first.getJSONObject("error").getString("code"))

        // The session must still be serving. Under a plain Job the failed request cancelled
        // the whole scope, so the read loop and the writer died with it and the client saw an
        // abrupt disconnect instead of this answer.
        val second = exchange(writer, reader, "r2")
        assertEquals(ErrorCode.INTERNAL_ERROR, second.getJSONObject("error").getString("code"))
        assertEquals("r2", second.getString("request_id"))
        assertEquals(2, dispatcher.calls)
        assertTrue(!session.isClosed)

        session.close()
    }

    private fun exchange(writer: FrameWriter, reader: FrameReader, requestId: String): JSONObject {
        val request =
            """{"version":1,"request_id":"$requestId","type":"request","action":"ping","payload":{}}"""
        writer.writeFrame(BridgeFrame(ProtocolConstants.FRAME_JSON, request.toByteArray()))
        val frame = reader.readFrame()
        assertNotNull("the session stopped answering after a failed request", frame)
        return JSONObject(String(frame!!.payload))
    }

    // --- The icon cache must be bounded by bytes, not only by entries ---------------------

    private fun icon(id: String, bytes: Int): IconData =
        IconData("image/webp", 96, 96, id, ByteArray(bytes) { 7 })

    @Test
    fun theCacheEvictsOnTotalBytesNotOnlyOnCount() {
        // Entry count alone is not a memory bound: icons may be requested at up to 512 px.
        val cache = MemoryLruIconCache(maxEntries = 100, maxBytes = 1000)
        val first = IconCacheKey("icon-1", 96, "webp")
        val second = IconCacheKey("icon-2", 96, "webp")
        val third = IconCacheKey("icon-3", 96, "webp")

        cache.put(first, icon("icon-1", 400))
        cache.put(second, icon("icon-2", 400))
        assertEquals(800L, cache.byteSize)
        assertEquals(2, cache.size())

        cache.put(third, icon("icon-3", 400))

        assertTrue("the cache grew past its byte budget", cache.byteSize <= 1000)
        assertNull("the least recently used entry survived", cache.get(first))
        assertNotNull(cache.get(second))
        assertNotNull(cache.get(third))
    }

    @Test
    fun replacingAnEntryDoesNotDoubleCountItsBytes() {
        val cache = MemoryLruIconCache(maxEntries = 10, maxBytes = 10_000)
        val key = IconCacheKey("icon-1", 96, "webp")

        cache.put(key, icon("icon-1", 500))
        cache.put(key, icon("icon-1", 300))

        assertEquals(1, cache.size())
        assertEquals(300L, cache.byteSize)
    }

    @Test
    fun removeAndClearKeepTheByteCountHonest() {
        val cache = MemoryLruIconCache(maxEntries = 10, maxBytes = 10_000)
        cache.put(IconCacheKey("icon-1", 96, "webp"), icon("icon-1", 200))
        cache.put(IconCacheKey("icon-1", 128, "png"), icon("icon-1", 300))
        cache.put(IconCacheKey("icon-2", 96, "webp"), icon("icon-2", 100))
        assertEquals(600L, cache.byteSize)

        cache.remove("icon-1")
        assertEquals(100L, cache.byteSize)

        cache.clear()
        assertEquals(0L, cache.byteSize)
    }

    @Test
    fun anEntryLargerThanTheBudgetIsStillServedOnce() {
        // The caller is about to send it; an empty cache that never answers would be worse.
        val cache = MemoryLruIconCache(maxEntries = 10, maxBytes = 100)
        val key = IconCacheKey("huge", 512, "png")

        cache.put(key, icon("huge", 5_000))

        assertEquals(1, cache.size())
        assertNotNull(cache.get(key))
    }
}
