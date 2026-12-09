package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.test.runTest
import net.tecwindow.a11yadbui.bridge.apps.model.AppDetails
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.IconIdGenerator
import net.tecwindow.a11yadbui.bridge.apps.repository.MockApplicationRepository
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.handler.GetAppActionHandler
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeException
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.InvalidArgumentException
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GetAppActionHandlerTest {

    private lateinit var repository: MockApplicationRepository
    private lateinit var handler: GetAppActionHandler

    @Before
    fun setUp() {
        repository = MockApplicationRepository()
        handler = GetAppActionHandler(repository)

        repository.addApp(
            AppItem(
                packageName = "com.whatsapp",
                label = "واتساب",
                versionName = "2.24.5.10",
                versionCode = 2405100L,
                isSystemApp = false,
                isEnabled = true,
                iconId = IconIdGenerator.generate("com.whatsapp", 2405100L, 1709251200000L)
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
                iconId = IconIdGenerator.generate("com.whatsapp", 2405100L, 1709251200000L)
            )
        )
    }

    @Test
    fun testGetAppFound() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-app-1",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APP,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
            }
        )

        val result = handler.handle(request) as ActionExecutionResult.Json
        val response = result.response

        assertEquals("req-app-1", response.requestId)
        assertEquals(ActionName.GET_APP, response.action)
        assertTrue(response.success)
        assertNotNull(response.payload)

        val payload = response.payload!!
        assertEquals("com.whatsapp", payload.getString("package_name"))
        assertEquals("واتساب", payload.getString("label"))
        assertEquals("2.24.5.10", payload.getString("version_name"))
        assertEquals(2405100L, payload.getLong("version_code"))
        assertFalse(payload.getBoolean("is_system_app"))
        assertTrue(payload.getBoolean("is_enabled"))
        assertEquals("com.android.vending", payload.getString("installer"))
        assertEquals("/data/app/~~aBc123==/com.whatsapp-xyz/base.apk", payload.getString("code_path"))
        assertEquals(21, payload.getInt("min_sdk_version"))
        assertEquals(34, payload.getInt("target_sdk_version"))
        assertEquals(1704067200000L, payload.getLong("first_install_time_ms"))
        assertEquals(1709251200000L, payload.getLong("last_update_time_ms"))
        assertEquals(IconIdGenerator.generate("com.whatsapp", 2405100L, 1709251200000L), payload.getString("icon_id"))
    }

    @Test
    fun testGetAppNotFoundThrowsAppNotFound() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-app-not-found",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APP,
            payload = JSONObject().apply {
                put("package_name", "com.unknown.app")
            }
        )

        try {
            handler.handle(request)
            fail("Expected BridgeException")
        } catch (e: BridgeException) {
            assertEquals(ErrorCode.APP_NOT_FOUND, e.code)
            assertEquals("req-app-not-found", e.requestId)
            assertEquals("com.unknown.app", e.details!!.getString("package_name"))
        }
    }

    @Test
    fun testGetAppMissingPackageNameThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-app-missing",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APP,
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
    fun testGetAppBlankPackageNameThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-app-blank",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APP,
            payload = JSONObject().apply {
                put("package_name", "   ")
            }
        )

        try {
            handler.handle(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }
}
