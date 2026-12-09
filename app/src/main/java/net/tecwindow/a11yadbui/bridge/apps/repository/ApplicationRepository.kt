package net.tecwindow.a11yadbui.bridge.apps.repository

import net.tecwindow.a11yadbui.bridge.apps.model.AppDetails
import net.tecwindow.a11yadbui.bridge.apps.model.AppFilter
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.AppPermissions

interface ApplicationRepository {
    suspend fun getInstalledApps(filter: AppFilter): List<AppItem>
    suspend fun getAppDetails(packageName: String): AppDetails?
    suspend fun getAppPermissions(packageName: String): AppPermissions?
}
