package net.tecwindow.a11yadbui.bridge

import kotlinx.coroutines.test.runTest
import net.tecwindow.a11yadbui.bridge.apps.model.AppDetails
import net.tecwindow.a11yadbui.bridge.apps.model.AppFilter
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.AppPermissions
import net.tecwindow.a11yadbui.bridge.apps.model.DeclaredPermissionItem
import net.tecwindow.a11yadbui.bridge.apps.model.IconIdGenerator
import net.tecwindow.a11yadbui.bridge.apps.model.PermissionItem
import net.tecwindow.a11yadbui.bridge.apps.model.SortDirection
import net.tecwindow.a11yadbui.bridge.apps.model.SortField
import net.tecwindow.a11yadbui.bridge.apps.repository.MockApplicationRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ApplicationRepositoryTest {

    private lateinit var repository: MockApplicationRepository

    @Before
    fun setUp() {
        repository = MockApplicationRepository()

        // Add mock apps
        repository.addApp(
            app = AppItem(
                packageName = "com.whatsapp",
                label = "WhatsApp",
                versionName = "2.24.5.10",
                versionCode = 2405100L,
                isSystemApp = false,
                isEnabled = true,
                iconId = IconIdGenerator.generate("com.whatsapp", 2405100L, 1709251200000L)
            ),
            details = AppDetails(
                packageName = "com.whatsapp",
                label = "WhatsApp",
                versionName = "2.24.5.10",
                versionCode = 2405100L,
                isSystemApp = false,
                isEnabled = true,
                installer = "com.android.vending",
                codePath = "/data/app/com.whatsapp/base.apk",
                minSdkVersion = 21,
                targetSdkVersion = 34,
                firstInstallTimeMs = 1704067200000L,
                lastUpdateTimeMs = 1709251200000L,
                iconId = IconIdGenerator.generate("com.whatsapp", 2405100L, 1709251200000L)
            ),
            permissions = AppPermissions(
                packageName = "com.whatsapp",
                totalRequested = 2,
                totalGranted = 1,
                totalDenied = 1,
                requestedPermissions = listOf(
                    PermissionItem("android.permission.CAMERA", granted = true, protectionLevel = "dangerous", flags = 2),
                    PermissionItem("android.permission.ACCESS_FINE_LOCATION", granted = false, protectionLevel = "dangerous", flags = 0)
                ),
                declaredPermissions = listOf(
                    DeclaredPermissionItem("com.whatsapp.permission.BROADCAST", protectionLevel = "signature")
                )
            )
        )

        repository.addApp(
            AppItem(
                packageName = "com.android.settings",
                label = "Settings",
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

        repository.addApp(
            AppItem(
                packageName = "com.android.calculator2",
                label = "Calculator",
                versionName = "2.0",
                versionCode = 200L,
                isSystemApp = true,
                isEnabled = false,
                iconId = IconIdGenerator.generate("com.android.calculator2", 200L, 1700000000000L)
            )
        )

        // Same label to test tie-breaking
        repository.addApp(
            AppItem(
                packageName = "com.thirdparty.calculator",
                label = "Calculator",
                versionName = "1.0",
                versionCode = 10L,
                isSystemApp = false,
                isEnabled = true,
                iconId = IconIdGenerator.generate("com.thirdparty.calculator", 10L, 1700000000000L)
            )
        )
    }

    @Test
    fun testDefaultReturnsAllApps() = runTest {
        val filter = AppFilter(includeSystem = true, includeDisabled = true)
        val apps = repository.getInstalledApps(filter)
        assertEquals(5, apps.size)
    }

    @Test
    fun testUserOnlyFilter() = runTest {
        val filter = AppFilter(includeSystem = false)
        val apps = repository.getInstalledApps(filter)
        assertEquals(3, apps.size)
        assertTrue(apps.all { !it.isSystemApp })
    }

    @Test
    fun testExcludeDisabledFilter() = runTest {
        val filter = AppFilter(includeSystem = true, includeDisabled = false)
        val apps = repository.getInstalledApps(filter)
        assertEquals(4, apps.size)
        assertTrue(apps.all { it.isEnabled })
        assertFalse(apps.any { it.packageName == "com.android.calculator2" })
    }

    @Test
    fun testSortingByLabelAscendingWithTieBreaker() = runTest {
        val filter = AppFilter(sortBy = SortField.LABEL, sortDirection = SortDirection.ASC)
        val apps = repository.getInstalledApps(filter)
        assertEquals("Calculator", apps[0].label)
        assertEquals("com.android.calculator2", apps[0].packageName)

        assertEquals("Calculator", apps[1].label)
        assertEquals("com.thirdparty.calculator", apps[1].packageName)

        assertEquals("Firefox", apps[2].label)
        assertEquals("Settings", apps[3].label)
        assertEquals("WhatsApp", apps[4].label)
    }

    @Test
    fun testSortingByLabelDescending() = runTest {
        val filter = AppFilter(sortBy = SortField.LABEL, sortDirection = SortDirection.DESC)
        val apps = repository.getInstalledApps(filter)
        assertEquals("WhatsApp", apps[0].label)
        assertEquals("Settings", apps[1].label)
        assertEquals("Firefox", apps[2].label)
    }

    @Test
    fun testSortingByPackageName() = runTest {
        val filter = AppFilter(sortBy = SortField.PACKAGE_NAME, sortDirection = SortDirection.ASC)
        val apps = repository.getInstalledApps(filter)
        assertEquals("com.android.calculator2", apps[0].packageName)
        assertEquals("com.android.settings", apps[1].packageName)
        assertEquals("com.thirdparty.calculator", apps[2].packageName)
        assertEquals("com.whatsapp", apps[3].packageName)
        assertEquals("org.mozilla.firefox", apps[4].packageName)
    }

    @Test
    fun testGetAppDetailsFound() = runTest {
        val details = repository.getAppDetails("com.whatsapp")
        assertNotNull(details)
        assertEquals("com.whatsapp", details!!.packageName)
        assertEquals("WhatsApp", details.label)
        assertEquals("2.24.5.10", details.versionName)
        assertEquals(2405100L, details.versionCode)
        assertFalse(details.isSystemApp)
        assertTrue(details.isEnabled)
        assertEquals("com.android.vending", details.installer)
        assertEquals(21, details.minSdkVersion)
        assertEquals(34, details.targetSdkVersion)
    }

    @Test
    fun testGetAppDetailsNotFound() = runTest {
        val details = repository.getAppDetails("com.unknown.app")
        assertNull(details)
    }

    @Test
    fun testGetAppPermissionsFound() = runTest {
        val perms = repository.getAppPermissions("com.whatsapp")
        assertNotNull(perms)
        assertEquals("com.whatsapp", perms!!.packageName)
        assertEquals(2, perms.totalRequested)
        assertEquals(1, perms.totalGranted)
        assertEquals(1, perms.totalDenied)
        assertEquals(2, perms.requestedPermissions.size)
        assertEquals("android.permission.CAMERA", perms.requestedPermissions[0].permission)
        assertTrue(perms.requestedPermissions[0].granted)
        assertEquals(1, perms.declaredPermissions.size)
        assertEquals("com.whatsapp.permission.BROADCAST", perms.declaredPermissions[0].permission)
    }

    @Test
    fun testGetAppPermissionsNotFound() = runTest {
        val perms = repository.getAppPermissions("com.unknown.app")
        assertNull(perms)
    }
}
