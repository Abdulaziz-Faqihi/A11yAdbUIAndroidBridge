package net.tecwindow.a11yadbui.bridge.apps.model

import org.json.JSONArray
import org.json.JSONObject

data class PermissionItem(
    val permission: String,
    val granted: Boolean,
    val protectionLevel: String,
    val flags: Int
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("permission", permission)
        put("granted", granted)
        put("protection_level", protectionLevel)
        put("flags", flags)
    }
}

data class DeclaredPermissionItem(
    val permission: String,
    val protectionLevel: String
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("permission", permission)
        put("protection_level", protectionLevel)
    }
}

data class AppPermissions(
    val packageName: String,
    val totalRequested: Int,
    val totalGranted: Int,
    val totalDenied: Int,
    val requestedPermissions: List<PermissionItem>,
    val declaredPermissions: List<DeclaredPermissionItem>
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("package_name", packageName)
        put("total_requested", totalRequested)
        put("total_granted", totalGranted)
        put("total_denied", totalDenied)

        val reqArray = JSONArray()
        for (item in requestedPermissions) {
            reqArray.put(item.toJsonObject())
        }
        put("requested_permissions", reqArray)

        val declArray = JSONArray()
        for (item in declaredPermissions) {
            declArray.put(item.toJsonObject())
        }
        put("declared_permissions", declArray)
    }
}
