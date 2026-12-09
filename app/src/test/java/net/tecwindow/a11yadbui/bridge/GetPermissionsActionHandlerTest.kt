package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.test.runTest
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.AppPermissions
import net.tecwindow.a11yadbui.bridge.apps.model.DeclaredPermissionItem
import net.tecwindow.a11yadbui.bridge.apps.model.PermissionItem
import net.tecwindow.a11yadbui.bridge.apps.repository.MockApplicationRepository
import net.tecwindow.a11yadbui.bridge.handler.ActionExecutionResult
import net.tecwindow.a11yadbui.bridge.handler.GetPermissionsActionHandler
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeException
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.InvalidArgumentException
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GetPermissionsActionHandlerTest {

    private lateinit var repository: MockApplicationRepository
    private lateinit var handler: GetPermissionsActionHandler

    @Before
    fun setUp() {
        repository = MockApplicationRepository()
        handler = GetPermissionsActionHandler(repository)

        val appItem = AppItem(
            packageName = "com.whatsapp",
            label = "واتساب",
            versionName = "2.24.5.10",
            versionCode = 2405100L,
            isSystemApp = false,
            isEnabled = true,
            iconId = "sha256:whatsappicon"
        )

        val permissions = AppPermissions(
            packageName = "com.whatsapp",
            totalRequested = 3,
            totalGranted = 2,
            totalDenied = 1,
            requestedPermissions = listOf(
                PermissionItem(
                    permission = "android.permission.CAMERA",
                    granted = true,
                    protectionLevel = "dangerous",
                    flags = 2
                ),
                PermissionItem(
                    permission = "android.permission.RECORD_AUDIO",
                    granted = true,
                    protectionLevel = "dangerous",
                    flags = 2
                ),
                PermissionItem(
                    permission = "android.permission.ACCESS_FINE_LOCATION",
                    granted = false,
                    protectionLevel = "dangerous",
                    flags = 0
                )
            ),
            declaredPermissions = listOf(
                DeclaredPermissionItem(
                    permission = "com.whatsapp.permission.BROADCAST",
                    protectionLevel = "signature"
                )
            )
        )

        repository.addApp(app = appItem, permissions = permissions)
    }

    @Test
    fun testGetPermissionsSuccess() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-perm-1",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_PERMISSIONS,
            payload = JSONObject().apply {
                put("package_name", "com.whatsapp")
            }
        )

        val result = handler.handle(request) as ActionExecutionResult.Json
        val response = result.response

        assertEquals("req-perm-1", response.requestId)
        assertEquals(ActionName.GET_PERMISSIONS, response.action)
        assertTrue(response.success)
        assertNotNull(response.payload)

        val payload = response.payload!!
        assertEquals("com.whatsapp", payload.getString("package_name"))
        assertEquals(3, payload.getInt("total_requested"))
        assertEquals(2, payload.getInt("total_granted"))
        assertEquals(1, payload.getInt("total_denied"))

        val reqPerms = payload.getJSONArray("requested_permissions")
        assertEquals(3, reqPerms.length())

        val camera = reqPerms.getJSONObject(0)
        assertEquals("android.permission.CAMERA", camera.getString("permission"))
        assertTrue(camera.getBoolean("granted"))
        assertEquals("dangerous", camera.getString("protection_level"))

        val location = reqPerms.getJSONObject(2)
        assertEquals("android.permission.ACCESS_FINE_LOCATION", location.getString("permission"))
        assertTrue(!location.getBoolean("granted"))

        val declPerms = payload.getJSONArray("declared_permissions")
        assertEquals(1, declPerms.length())
        assertEquals("com.whatsapp.permission.BROADCAST", declPerms.getJSONObject(0).getString("permission"))
    }

    @Test
    fun testGetPermissionsPackageNotFoundThrowsAppNotFound() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-perm-unknown",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_PERMISSIONS,
            payload = JSONObject().apply {
                put("package_name", "com.unknown.app")
            }
        )

        try {
            handler.handle(request)
            fail("Expected BridgeException")
        } catch (e: BridgeException) {
            assertEquals(ErrorCode.APP_NOT_FOUND, e.code)
            assertEquals("req-perm-unknown", e.requestId)
            assertEquals("com.unknown.app", e.details!!.getString("package_name"))
        }
    }

    @Test
    fun testGetPermissionsMissingPackageNameThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-perm-missing",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_PERMISSIONS,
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
    fun testGetPermissionsBlankPackageNameThrowsInvalidArgument() = runTest {
        val request = BridgeRequest(
            version = 1,
            requestId = "req-perm-blank",
            type = ProtocolConstants.TYPE_REQUEST,
            action = ActionName.GET_PERMISSIONS,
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
