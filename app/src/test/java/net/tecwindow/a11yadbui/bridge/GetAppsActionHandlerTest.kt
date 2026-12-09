package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.test.runTest
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.IconIdGenerator
import net.tecwindow.a11yadbui.bridge.apps.repository.MockApplicationRepository
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.handler.GetAppsActionHandler
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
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

class GetAppsActionHandlerTest {

    private lateinit var repository: MockApplicationRepository
    private lateinit var handler: GetAppsActionHandler

    private suspend fun handleRequest(request: BridgeRequest): BridgeResponse {
        val result = handler.handle(request) as ActionExecutionResult.Json
        return result.response
    }

    @Before
    fun setUp() {
        repository = MockApplicationRepository()
        handler = GetAppsActionHandler(repository)

        repository.addApp(
            AppItem(
                packageName = "com.whatsapp",
                label = "واتساب",
                versionName = "2.24.5.10",
                versionCode = 2405100L,
                isSystemApp = false,
                isEnabled = true,
                iconId = IconIdGenerator.generate("com.whatsapp", 2405100L, 1709251200000L)
            )
        )

        repository.addApp(
            AppItem(
                packageName = "com.android.settings",
                label = "الإعدادات",
                versionName = "14",
                versionCode = 34L,
                isSystemApp = true,
                isEnabled = true,
                iconId = IconIdGenerator.generate("com.android.settings", 34L, 1700000000000L)
            )
        )

        repository.addApp(
            AppItem(
                packageName = "org.mozilla.firefox",
                label = "Firefox",
                versionName = "123.0",
                versionCode = 2016001230L,
                isSystemApp = false,
                isEnabled = true,
                iconId = IconIdGenerator.generate("org.mozilla.firefox", 2016001230L, 1708000000000L)
            )
        )
    }

    @Test
    fun testGetAppsDefaultReturnsAll() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-apps-1",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject()
        )

        val response = handleRequest(request)

        assertEquals("req-apps-1", response.requestId)
        assertEquals(ActionName.GET_APPS, response.action)
        assertTrue(response.success)
        assertNotNull(response.payload)

        val payload = response.payload!!
        assertEquals(3, payload.getInt("total_count"))
        val apps = payload.getJSONArray("apps")
        assertEquals(3, apps.length())

        val app0 = apps.getJSONObject(0)
        assertTrue(app0.has("package_name"))
        assertTrue(app0.has("label"))
        assertTrue(app0.has("version_name"))
        assertTrue(app0.has("version_code"))
        assertTrue(app0.has("is_system_app"))
        assertTrue(app0.has("is_enabled"))
        assertTrue(app0.has("icon_id"))
    }

    @Test
    fun testGetAppsCanonicalIncludeSystemFalse() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-apps-user",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("include_system", false)
            }
        )

        val response = handleRequest(request)
        val payload = response.payload!!
        assertEquals(2, payload.getInt("total_count"))

        val apps = payload.getJSONArray("apps")
        for (i in 0 until apps.length()) {
            assertFalse(apps.getJSONObject(i).getBoolean("is_system_app"))
        }
    }

    @Test
    fun testGetAppsCanonicalIncludeSystemTrue() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-apps-all",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("include_system", true)
            }
        )

        val response = handleRequest(request)
        val payload = response.payload!!
        assertEquals(3, payload.getInt("total_count"))
    }

    @Test
    fun testGetAppsSortingCanonical() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-apps-sort",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("sort_by", "package_name")
                put("sort_order", "desc")
            }
        )

        val response = handleRequest(request)
        val apps = response.payload!!.getJSONArray("apps")
        assertEquals("org.mozilla.firefox", apps.getJSONObject(0).getString("package_name"))
        assertEquals("com.whatsapp", apps.getJSONObject(1).getString("package_name"))
        assertEquals("com.android.settings", apps.getJSONObject(2).getString("package_name"))
    }

    @Test
    fun testContradictoryUserOnlyAndSystemOnlyThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-conflict-1",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("user_only", true)
                put("system_only", true)
            }
        )

        try {
            handleRequest(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
            assertEquals("req-conflict-1", e.requestId)
        }
    }

    @Test
    fun testContradictoryFilterAndSystemOnlyThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-conflict-2",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("filter", "user")
                put("system_only", true)
            }
        )

        try {
            handleRequest(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testContradictoryScopeAndFilterThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-conflict-3",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("scope", "USER_ONLY")
                put("filter", "system")
            }
        )

        try {
            handleRequest(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testContradictorySortOrderAndSortDirectionThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-conflict-4",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("sort_order", "asc")
                put("sort_direction", "desc")
            }
        )

        try {
            handleRequest(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testInvalidIncludeSystemTypeThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-invalid-type",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("include_system", "yes")
            }
        )

        try {
            handleRequest(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testInvalidSortByValueThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-invalid-sort-by",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("sort_by", "version")
            }
        )

        try {
            handleRequest(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testInvalidSortOrderValueThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-invalid-sort-order",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject().apply {
                put("sort_order", "random")
            }
        )

        try {
            handleRequest(request)
            fail("Expected InvalidArgumentException")
        } catch (e: InvalidArgumentException) {
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code)
        }
    }

    @Test
    fun testGetAppsEmptyResult() = runTest {
        val emptyRepo = MockApplicationRepository()
        val emptyHandler = GetAppsActionHandler(emptyRepo)

        val request = BridgeRequest(
            version = 1,
            requestId = "req-apps-empty",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_APPS,
            payload = JSONObject()
        )

        val result = emptyHandler.handle(request) as ActionExecutionResult.Json
        val response = result.response
        val payload = response.payload!!
        assertEquals(0, payload.getInt("total_count"))
        assertEquals(0, payload.getJSONArray("apps").length())
    }
}
