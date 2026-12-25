package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.test.runTest
import net.tecwindow.a11yadbui.bridge.apps.model.AppDetails
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.IconIdGenerator
import net.tecwindow.a11yadbui.bridge.apps.repository.MockApplicationRepository
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.handler.GetIconActionHandler
import net.tecwindow.a11yadbui.bridge.icons.cache.MemoryLruIconCache
import net.tecwindow.a11yadbui.bridge.icons.provider.MockIconProvider
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BinaryIconFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeException
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.InvalidArgumentException
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GetIconActionHandlerTest {

    private lateinit var repository: MockApplicationRepository
    private lateinit var iconProvider: MockIconProvider
    private lateinit var iconCache: MemoryLruIconCache
    private lateinit var handler: GetIconActionHandler

    private val whatsappIconBytes = byteArrayOf(10, 20, 30, 40, 50)
    private val expectedIconId = IconIdGenerator.generate("com.whatsapp", 2405100L, 1709251200000L)

    @Before
    fun setUp() {
        repository = MockApplicationRepository()
        iconProvider = MockIconProvider()
        iconCache = MemoryLruIconCache(maxEntries = 50)
        handler = GetIconActionHandler(repository, iconProvider, iconCache)

        repository.addApp(
            AppItem(
                packageName = "com.whatsapp",
                label = "واتساب",
                versionName = "2.24.5.10",
                versionCode = 2405100L,
                isSystemApp = false,
                isEnabled = true,
                iconId = expectedIconId
            ),
            AppDetails(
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
            )
        )

        iconProvider.setIcon("com.whatsapp", whatsappIconBytes)
    }

    @Test
    fun testGetIconSuccessBinaryFrame() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-icon-1",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
                put("requested_size", 96)
                put("preferred_format", "webp")
            }
        )

        val result = handler.handle(request)
        assertTrue(result is ActionExecutionResult.Binary)

        val binaryResult = result as ActionExecutionResult.Binary
        assertEquals(ProtocolConstants.FRAME_BINARY, binaryResult.frame.type)

        val decoded = BinaryIconFrame.fromBridgeFrame(binaryResult.frame)
        assertEquals("req-icon-1", decoded.requestId)
        assertEquals("image/webp", decoded.mimeType)
        assertEquals(96, decoded.width)
        assertEquals(96, decoded.height)
        assertEquals(expectedIconId, decoded.iconId)
        assertArrayEquals(whatsappIconBytes, decoded.imageBytes)
    }

    @Test
    fun testGetIconPngFormat() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-icon-png",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
                put("preferred_format", "png")
            }
        )

        val result = handler.handle(request) as ActionExecutionResult.Binary
        val decoded = BinaryIconFrame.fromBridgeFrame(result.frame)
        assertEquals("image/png", decoded.mimeType)
        assertEquals(96, decoded.width)
    }

    @Test
    fun testGetIconIfNoneMatchHitReturnsJsonNotModified() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-icon-cache-hit",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
                put("if_none_match", expectedIconId)
            }
        )

        val result = handler.handle(request)
        assertTrue(result is ActionExecutionResult.Json)

        val jsonResult = result as ActionExecutionResult.Json
        val response = jsonResult.response

        assertEquals("req-icon-cache-hit", response.requestId)
        assertEquals(ActionName.GET_ICON, response.action)
        assertTrue(response.success)
        assertNotNull(response.payload)

        val payload = response.payload!!
        assertTrue(payload.getBoolean("not_modified"))
        assertEquals(expectedIconId, payload.getString("icon_id"))
    }

    @Test
    fun testGetIconIfNoneMatchMismatchReturnsBinaryFrame() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-icon-cache-mismatch",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
                put("if_none_match", "sha256:old-outdated-hash")
            }
        )

        val result = handler.handle(request)
        assertTrue(result is ActionExecutionResult.Binary)
    }

    @Test
    fun testGetIconCachesSubsequentCalls() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-icon-caching",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
                put("requested_size", 128)
            }
        )

        assertEquals(0, iconCache.size())

        val result1 = handler.handle(request) as ActionExecutionResult.Binary
        assertEquals(1, iconCache.size())

        // Mutate provider to ensure handler reads from cache
        iconProvider.setIcon("com.whatsapp", byteArrayOf(99, 99))

        val result2 = handler.handle(request) as ActionExecutionResult.Binary
        val decoded = BinaryIconFrame.fromBridgeFrame(result2.frame)
        assertArrayEquals(whatsappIconBytes, decoded.imageBytes)
    }

    @Test
    fun testGetIconMissingPackageNameThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-no-pkg",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject()
        )

        try {
            handler.handle(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testGetIconInvalidSizeThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-bad-size",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
                put("requested_size", 1024)
            }
        )

        try {
            handler.handle(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testGetIconInvalidFormatThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-bad-format",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
                put("preferred_format", "bmp")
            }
        )

        try {
            handler.handle(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testGetIconInvalidIfNoneMatchThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-bad-match",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
                put("if_none_match", 12345)
            }
        )

        try {
            handler.handle(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testGetIconPackageNotFoundThrowsAppNotFound() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-unknown-pkg",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.unknown.app")
            }
        )

        try {
            handler.handle(request)
            fail("Expected BridgeException")
        } catch (e: BridgeException) {
            assertEquals(ErrorCode.APP_NOT_FOUND, e.code)
            assertEquals("com.unknown.app", e.details!!.getString("package_name"))
        }
    }

    @Test
    fun testGetIconProviderFailsThrowsIconNotFound() = runTest {
        repository.addApp(
            AppItem(
                packageName = "com.broken.icon",
                label = "Broken",
                versionName = "1.0",
                versionCode = 1L,
                isSystemApp = false,
                isEnabled = true,
                iconId = "sha256:broken"
            ),
            AppDetails(
                packageName = "com.broken.icon",
                label = "Broken",
                versionName = "1.0",
                versionCode = 1L,
                isSystemApp = false,
                isEnabled = true,
                installer = "system",
                codePath = "/system/app/Broken.apk",
                minSdkVersion = 29,
                targetSdkVersion = 34,
                firstInstallTimeMs = 1000L,
                lastUpdateTimeMs = 2000L,
                iconId = "sha256:broken"
            )
        )
        // IconProvider has no icon for com.broken.icon

        val request = BridgeRequest(
            version = 1,
            requestId = "req-broken",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_ICON,
            payload = JSONObject().apply {
                put("package_name", "com.broken.icon")
            }
        )

        try {
            handler.handle(request)
            fail("Expected BridgeException")
        } catch (e: BridgeException) {
            assertEquals(ErrorCode.ICON_NOT_FOUND, e.code)
            assertEquals("com.broken.icon", e.details!!.getString("package_name"))
        }
    }
}
