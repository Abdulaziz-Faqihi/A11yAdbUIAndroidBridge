package net.tecwindow.a11yadbui.bridge.apps.repository

import net.tecwindow.a11yadbui.bridge.apps.model.AppDetails
import net.tecwindow.a11yadbui.bridge.apps.model.AppFilter
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.AppPermissions
import net.tecwindow.a11yadbui.bridge.apps.model.applySorting

class MockApplicationRepository(
    private val appItems: MutableList<AppItem> = mutableListOf(),
    private val appDetailsMap: MutableMap<String, AppDetails> = mutableMapOf(),
    private val appPermissionsMap: MutableMap<String, AppPermissions> = mutableMapOf()
) : ApplicationRepository {

    override suspend fun getInstalledApps(filter: AppFilter): List<AppItem> {
        val filtered = appItems.filter { app ->
            val systemMatch = if (app.isSystemApp) filter.includeSystem else filter.includeUser
            val enabledMatch = filter.includeDisabled || app.isEnabled
            systemMatch && enabledMatch
        }
        return filtered.applySorting(filter)
    }

    override suspend fun getAppDetails(packageName: String): AppDetails? {
        return appDetailsMap[packageName]
    }

    override suspend fun getAppPermissions(packageName: String): AppPermissions? {
        return appPermissionsMap[packageName]
    }

    fun addApp(
        app: AppItem,
        details: AppDetails? = null,
        permissions: AppPermissions? = null
    ) {
        appItems.add(app)
        if (details != null) {
            appDetailsMap[app.packageName] = details
        } else {
            appDetailsMap[app.packageName] = AppDetails(
                packageName = app.packageName,
                label = app.label,
                versionName = app.versionName,
                versionCode = app.versionCode,
                isSystemApp = app.isSystemApp,
                isEnabled = app.isEnabled,
                installer = "com.android.vending",
                codePath = "/data/app/${app.packageName}/base.apk",
                minSdkVersion = 21,
                targetSdkVersion = 34,
                firstInstallTimeMs = 1704067200000L,
                lastUpdateTimeMs = 1709251200000L,
                iconId = app.iconId
            )
        }

        if (permissions != null) {
            appPermissionsMap[app.packageName] = permissions
        } else {
            appPermissionsMap[app.packageName] = AppPermissions(
                packageName = app.packageName,
                totalRequested = 0,
                totalGranted = 0,
                totalDenied = 0,
                requestedPermissions = emptyList(),
                declaredPermissions = emptyList()
            )
        }
    }
}
