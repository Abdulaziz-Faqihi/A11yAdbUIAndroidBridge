package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.tecwindow.a11yadbui.bridge.apps.model.AppDetails
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.AppPermissions
import net.tecwindow.a11yadbui.bridge.apps.model.IconIdGenerator
import net.tecwindow.a11yadbui.bridge.apps.model.PermissionItem
import net.tecwindow.a11yadbui.bridge.apps.repository.MockApplicationRepository
import net.tecwindow.a11yadbui.bridge.device.MockDeviceInfoProvider
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.GetAppActionHandler
import net.tecwindow.a11yadbui.bridge.handler.GetAppsActionHandler
import net.tecwindow.a11yadbui.bridge.handler.GetCapabilitiesActionHandler
import net.tecwindow.a11yadbui.bridge.handler.GetIconActionHandler
import net.tecwindow.a11yadbui.bridge.handler.GetPermissionsActionHandler
import net.tecwindow.a11yadbui.bridge.handler.PingActionHandler
import net.tecwindow.a11yadbui.bridge.icons.cache.MemoryLruIconCache
import net.tecwindow.a11yadbui.bridge.icons.provider.MockIconProvider
import net.tecwindow.a11yadbui.bridge.protocol.BinaryIconFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.FrameReader
import net.tecwindow.a11yadbui.bridge.protocol.FrameWriter
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import net.tecwindow.a11yadbui.bridge.transport.ClientSession
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ClientSessionIntegrationTest {

    private lateinit var scope: CoroutineScope
    private lateinit var dispatcher: ActionDispatcher
    private lateinit var socketPair: MockBridgeSocketPair
    private lateinit var session: ClientSession
    private lateinit var appRepo: MockApplicationRepository
    private lateinit var iconProvider: MockIconProvider
    private lateinit var iconCache: MemoryLruIconCache

    private val whatsappIconBytes = byteArrayOf(11, 22, 33, 44, 55)
    private val expectedIconId = IconIdGenerator.generate("com.whatsapp", 2405100L, 1709251200000L)

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val mockDeviceInfo = MockDeviceInfoProvider(
            bridgeVersion = "1.0.0",
            bridgePackage = "net.tecwindow.a11yadbui.bridge",
            androidApiLevel = 34,
            deviceLocale = "ar-EG"
        )
        appRepo = MockApplicationRepository()
        appRepo.addApp(
            app = AppItem(
                packageName = "com.whatsapp",
                label = "واتساب",
                versionName = "2.24.5.10",
                versionCode = 2405100L,
                isSystemApp = false,
                isEnabled = true,
                iconId = expectedIconId
            ),
            details = AppDetails(
                packageName = "com.whatsapp",
                label = "واتساب",
                versionName = "2.24.5.10",
                versionCode = 2405100L,
                isSystemApp = false,
                isEnabled = true,
                installer = "com.android.vending",
                codePath = "/data/app/~~aBc123==/com.whatsapp-xyz/base.apk",
                minSdkVersion = 21,
                targetSdkVersion = 34,
                firstInstallTimeMs = 1704067200000L,
                lastUpdateTimeMs = 1709251200000L,
                iconId = expectedIconId
            ),
            permissions = AppPermissions(
                packageName = "com.whatsapp",
                totalRequested = 1,
                totalGranted = 1,
                totalDenied = 0,
                requestedPermissions = listOf(
                    PermissionItem(
                        permission = "android.permission.CAMERA",
                        granted = true,
                        protectionLevel = "dangerous",
                        flags = 2
                    )
                ),
                declaredPermissions = emptyList()
            )
        )
        iconProvider = MockIconProvider()
        iconProvider.setIcon("com.whatsapp", whatsappIconBytes)
        iconCache = MemoryLruIconCache()

        dispatcher = ActionDispatcher(
            PingActionHandler(mockDeviceInfo),
            GetCapabilitiesActionHandler(mockDeviceInfo),
            GetAppsActionHandler(appRepo),
            GetAppActionHandler(appRepo),
            GetIconActionHandler(appRepo, iconProvider, iconCache),
            GetPermissionsActionHandler(appRepo)
        )
        socketPair = MockBridgeSocketPair()
        session = ClientSession(socketPair.serverSocket, dispatcher, scope)
        session.start()
    }

    @After
    fun tearDown() {
        session.close()
        socketPair.clientSocket.close()
        socketPair.serverSocket.close()
        scope.cancel()
    }

    @Test
    fun testPingRequestOverSocket() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val pingReq = """
            {
                "version": 1,
                "request_id": "req-ping-test",
                "type": "request",
                "action": "ping",
                "payload": {
                    "timestamp_ms": 1775000000000
                }
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, pingReq.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        assertEquals(ProtocolConstants.FRAME_JSON, responseFrame!!.type)

        val respJson = JSONObject(responseFrame.payload.toString(Charsets.UTF_8))
        assertEquals(1, respJson.getInt("version"))
        assertEquals("req-ping-test", respJson.getString("request_id"))
        assertEquals("ping", respJson.getString("action"))
        assertTrue(respJson.getBoolean("success"))
        assertEquals(1775000000000L, respJson.getJSONObject("payload").getLong("timestamp_ms"))
    }

    @Test
    fun testGetCapabilitiesOverSocket() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val capsReq = """
            {
                "version": 1,
                "request_id": "req-caps-test",
                "type": "request",
                "action": "get_capabilities",
                "payload": {}
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, capsReq.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        val respJson = JSONObject(responseFrame!!.payload.toString(Charsets.UTF_8))
        assertEquals("req-caps-test", respJson.getString("request_id"))
        assertTrue(respJson.getBoolean("success"))
        assertEquals("ar-EG", respJson.getJSONObject("payload").getString("device_locale"))
    }

    @Test
    fun testUnsupportedVersionErrorResponse() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val invalidVerReq = """
            {
                "version": 2,
                "request_id": "req-v2",
                "type": "request",
                "action": "ping",
                "payload": {}
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, invalidVerReq.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        val respJson = JSONObject(responseFrame!!.payload.toString(Charsets.UTF_8))
        assertEquals("req-v2", respJson.getString("request_id"))
        assertFalse(respJson.getBoolean("success"))

        val error = respJson.getJSONObject("error")
        assertEquals(ErrorCode.UNSUPPORTED_VERSION, error.getString("code"))
        assertEquals(1, error.getJSONObject("details").getJSONArray("supported_versions").getInt(0))
    }

    @Test
    fun testUnsupportedActionErrorResponse() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val unsupportedReq = """
            {
                "version": 1,
                "request_id": "req-unknown",
                "type": "request",
                "action": "reboot_device",
                "payload": {}
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, unsupportedReq.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        val respJson = JSONObject(responseFrame!!.payload.toString(Charsets.UTF_8))
        assertEquals("req-unknown", respJson.getString("request_id"))
        assertFalse(respJson.getBoolean("success"))
        assertEquals(ErrorCode.UNSUPPORTED_ACTION, respJson.getJSONObject("error").getString("code"))
    }

    @Test
    fun testConcurrentRequestsMultiplexing() = runBlocking {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val requestCount = 20
        val responses = ConcurrentHashMap<String, JSONObject>()
        val latch = CountDownLatch(requestCount)

        // Launch reader coroutine
        val readerJob = launch(Dispatchers.IO) {
            repeat(requestCount) {
                val frame = clientReader.readFrame()
                if (frame != null) {
                    val json = JSONObject(frame.payload.toString(Charsets.UTF_8))
                    responses[json.getString("request_id")] = json
                    latch.countDown()
                }
            }
        }

        // Send concurrent requests
        for (i in 0 until requestCount) {
            val req = """
                {
                    "version": 1,
                    "request_id": "req-$i",
                    "type": "request",
                    "action": "ping",
                    "payload": {
                        "timestamp_ms": $i
                    }
                }
            """.trimIndent()
            clientWriter.writeFrame(
                BridgeFrame(ProtocolConstants.FRAME_JSON, req.toByteArray(Charsets.UTF_8))
            )
        }

        val completed = latch.await(5, TimeUnit.SECONDS)
        assertTrue("Timed out waiting for concurrent responses", completed)
        assertEquals(requestCount, responses.size)

        for (i in 0 until requestCount) {
            val resp = responses["req-$i"]
            assertNotNull("Missing response for req-$i", resp)
            assertTrue(resp!!.getBoolean("success"))
            assertEquals(i.toLong(), resp.getJSONObject("payload").getLong("timestamp_ms"))
        }

        readerJob.cancel()
    }

    @Test
    fun testClientDisconnectHandling() = runBlocking {
        socketPair.clientSocket.close()
        withTimeout(5_000) { while (!session.isClosed) delay(5) }
    }

    @Test
    fun testFramingViolationCausesSocketClosure() {
        val oversizedLen = ProtocolConstants.MAX_FRAME_SIZE + 100
        val header = byteArrayOf(
            ((oversizedLen ushr 24) and 0xFF).toByte(),
            ((oversizedLen ushr 16) and 0xFF).toByte(),
            ((oversizedLen ushr 8) and 0xFF).toByte(),
            (oversizedLen and 0xFF).toByte(),
            ProtocolConstants.FRAME_JSON
        )

        socketPair.clientSocket.outputStream.write(header)
        socketPair.clientSocket.outputStream.flush()

        val clientReader = FrameReader(socketPair.clientSocket.inputStream)
        val frame = clientReader.readFrame()
        assertNull(frame)
    }

    @Test
    fun testGetAppsOverSocket() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val req = """
            {
                "version": 1,
                "request_id": "req-get-apps-socket",
                "type": "request",
                "action": "get_apps",
                "payload": {
                    "include_system": false,
                    "include_disabled": true,
                    "launchable_only": false
                }
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, req.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        val respJson = JSONObject(responseFrame!!.payload.toString(Charsets.UTF_8))
        assertEquals("req-get-apps-socket", respJson.getString("request_id"))
        assertEquals("get_apps", respJson.getString("action"))
        assertTrue(respJson.getBoolean("success"))

        val payload = respJson.getJSONObject("payload")
        assertEquals(1, payload.getInt("total_count"))
        val apps = payload.getJSONArray("apps")
        assertEquals(1, apps.length())
        assertEquals("com.whatsapp", apps.getJSONObject(0).getString("package_name"))
        assertEquals("واتساب", apps.getJSONObject(0).getString("label"))
    }

    @Test
    fun testGetAppOverSocket() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val req = """
            {
                "version": 1,
                "request_id": "req-get-app-socket",
                "type": "request",
                "action": "get_app",
                "payload": {
                    "package_name": "com.whatsapp"
                }
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, req.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        val respJson = JSONObject(responseFrame!!.payload.toString(Charsets.UTF_8))
        assertEquals("req-get-app-socket", respJson.getString("request_id"))
        assertEquals("get_app", respJson.getString("action"))
        assertTrue(respJson.getBoolean("success"))

        val payload = respJson.getJSONObject("payload")
        assertEquals("com.whatsapp", payload.getString("package_name"))
        assertEquals("واتساب", payload.getString("label"))
        assertEquals("com.android.vending", payload.getString("installer"))
        assertEquals(21, payload.getInt("min_sdk_version"))
        assertEquals(34, payload.getInt("target_sdk_version"))
    }

    @Test
    fun testGetIconBinaryFrameOverSocket() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val req = """
            {
                "version": 1,
                "request_id": "req-get-icon-bin",
                "type": "request",
                "action": "get_icon",
                "payload": {
                    "package_name": "com.whatsapp",
                    "requested_size": 96,
                    "preferred_format": "webp"
                }
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, req.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        assertEquals(ProtocolConstants.FRAME_BINARY, responseFrame!!.type)

        val decoded = BinaryIconFrame.fromBridgeFrame(responseFrame)
        assertEquals("req-get-icon-bin", decoded.requestId)
        assertEquals("image/webp", decoded.mimeType)
        assertEquals(96, decoded.width)
        assertEquals(96, decoded.height)
        assertEquals(expectedIconId, decoded.iconId)
        assertArrayEquals(whatsappIconBytes, decoded.imageBytes)
    }

    @Test
    fun testGetIconNotModifiedOverSocket() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val req = """
            {
                "version": 1,
                "request_id": "req-get-icon-nm",
                "type": "request",
                "action": "get_icon",
                "payload": {
                    "package_name": "com.whatsapp",
                    "if_none_match": "$expectedIconId"
                }
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, req.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        assertEquals(ProtocolConstants.FRAME_JSON, responseFrame!!.type)

        val respJson = JSONObject(responseFrame.payload.toString(Charsets.UTF_8))
        assertEquals("req-get-icon-nm", respJson.getString("request_id"))
        assertEquals("get_icon", respJson.getString("action"))
        assertTrue(respJson.getBoolean("success"))

        val payload = respJson.getJSONObject("payload")
        assertTrue(payload.getBoolean("not_modified"))
        assertEquals(expectedIconId, payload.getString("icon_id"))
    }

    @Test
    fun testGetPermissionsOverSocket() {
        val clientWriter = FrameWriter(socketPair.clientSocket.outputStream)
        val clientReader = FrameReader(socketPair.clientSocket.inputStream)

        val req = """
            {
                "version": 1,
                "request_id": "req-get-perms-socket",
                "type": "request",
                "action": "get_permissions",
                "payload": {
                    "package_name": "com.whatsapp"
                }
            }
        """.trimIndent()

        clientWriter.writeFrame(
            BridgeFrame(ProtocolConstants.FRAME_JSON, req.toByteArray(Charsets.UTF_8))
        )

        val responseFrame = clientReader.readFrame()
        assertNotNull(responseFrame)
        assertEquals(ProtocolConstants.FRAME_JSON, responseFrame!!.type)

        val respJson = JSONObject(responseFrame.payload.toString(Charsets.UTF_8))
        assertEquals("req-get-perms-socket", respJson.getString("request_id"))
        assertEquals("get_permissions", respJson.getString("action"))
        assertTrue(respJson.getBoolean("success"))

        val payload = respJson.getJSONObject("payload")
        assertEquals("com.whatsapp", payload.getString("package_name"))
        assertEquals(1, payload.getInt("total_requested"))
        assertEquals(1, payload.getInt("total_granted"))
        assertEquals(0, payload.getInt("total_denied"))

        val perms = payload.getJSONArray("requested_permissions")
        assertEquals(1, perms.length())
        assertEquals("android.permission.CAMERA", perms.getJSONObject(0).getString("permission"))
        assertTrue(perms.getJSONObject(0).getBoolean("granted"))
    }
}
