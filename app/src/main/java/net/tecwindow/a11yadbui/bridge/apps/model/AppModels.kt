package net.tecwindow.a11yadbui.bridge.apps.model

import net.tecwindow.a11yadbui.bridge.protocol.InvalidArgumentException
import org.json.JSONObject

data class AppItem(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val isEnabled: Boolean,
    val iconId: String
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("package_name", packageName)
        put("label", label)
        put("version_name", versionName)
        put("version_code", versionCode)
        put("is_system_app", isSystemApp)
        put("is_enabled", isEnabled)
        put("icon_id", iconId)
    }
}

data class AppDetails(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val isEnabled: Boolean,
    val installer: String?,
    val codePath: String,
    val minSdkVersion: Int,
    val targetSdkVersion: Int,
    val firstInstallTimeMs: Long,
    val lastUpdateTimeMs: Long,
    val iconId: String
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("package_name", packageName)
        put("label", label)
        put("version_name", versionName)
        put("version_code", versionCode)
        put("is_system_app", isSystemApp)
        put("is_enabled", isEnabled)
        if (installer != null) {
            put("installer", installer)
        } else {
            put("installer", JSONObject.NULL)
        }
        put("code_path", codePath)
        put("min_sdk_version", minSdkVersion)
        put("target_sdk_version", targetSdkVersion)
        put("first_install_time_ms", firstInstallTimeMs)
        put("last_update_time_ms", lastUpdateTimeMs)
        put("icon_id", iconId)
    }
}

enum class SortField {
    LABEL,
    PACKAGE_NAME
}

enum class SortDirection {
    ASC,
    DESC
}

data class AppFilter(
    val includeSystem: Boolean = true,
    val includeDisabled: Boolean = true,
    val launchableOnly: Boolean = false,
    val sortBy: SortField = SortField.LABEL,
    val sortDirection: SortDirection = SortDirection.ASC
) {
    companion object {
        @Throws(InvalidArgumentException::class)
        fun fromJsonObject(
            payload: JSONObject,
            requestId: String? = null,
            action: String? = null
        ): AppFilter {
            // Check for contradictory or mutually exclusive parameters
            val hasUserOnly = payload.has("user_only")
            val hasSystemOnly = payload.has("system_only")
            val hasFilter = payload.has("filter")
            val hasScope = payload.has("scope")
            val hasIncludeSystem = payload.has("include_system")

            if (hasUserOnly && hasSystemOnly) {
                val u = payload.optBoolean("user_only", false)
                val s = payload.optBoolean("system_only", false)
                if (u && s) {
                    throw InvalidArgumentException(
                        "Contradictory filter parameters: 'user_only' and 'system_only' cannot both be true.",
                        requestId,
                        action
                    )
                }
            }

            if (hasFilter && hasSystemOnly) {
                val f = payload.optString("filter").trim().lowercase()
                val s = payload.optBoolean("system_only", false)
                if (f == "user" && s) {
                    throw InvalidArgumentException(
                        "Contradictory filter parameters: filter='user' conflicts with system_only=true.",
                        requestId,
                        action
                    )
                }
            }

            if (hasScope && hasFilter) {
                val sc = payload.optString("scope").trim().uppercase()
                val fi = payload.optString("filter").trim().lowercase()
                if (sc == "USER_ONLY" && (fi == "system" || fi == "system_only")) {
                    throw InvalidArgumentException(
                        "Contradictory filter parameters: scope='$sc' conflicts with filter='$fi'.",
                        requestId,
                        action
                    )
                }
            }

            // Check sort_order vs sort_direction conflict
            if (payload.has("sort_order") && payload.has("sort_direction")) {
                val so = payload.optString("sort_order").trim().lowercase()
                val sd = payload.optString("sort_direction").trim().lowercase()
                if (so != sd) {
                    throw InvalidArgumentException(
                        "Contradictory sorting parameters: sort_order='$so' conflicts with sort_direction='$sd'.",
                        requestId,
                        action
                    )
                }
            }

            // Canonical protocol field for system apps filtering: include_system
            val includeSystem = if (hasIncludeSystem) {
                val v = payload.opt("include_system")
                if (v !is Boolean) {
                    throw InvalidArgumentException(
                        "Field 'include_system' must be a boolean.",
                        requestId,
                        action
                    )
                }
                v
            } else if (hasUserOnly) {
                !payload.optBoolean("user_only", false)
            } else if (hasSystemOnly) {
                // If system_only is true, system apps are included
                true
            } else if (hasFilter) {
                val f = payload.optString("filter").trim().lowercase()
                f != "user"
            } else {
                // Default: true (all applications)
                true
            }

            // Canonical protocol field for disabled apps: include_disabled
            val includeDisabled = if (payload.has("include_disabled")) {
                val v = payload.opt("include_disabled")
                if (v !is Boolean) {
                    throw InvalidArgumentException(
                        "Field 'include_disabled' must be a boolean.",
                        requestId,
                        action
                    )
                }
                v
            } else {
                true
            }

            // Canonical protocol field for launchable filter: launchable_only
            val launchableOnly = if (payload.has("launchable_only")) {
                val v = payload.opt("launchable_only")
                if (v !is Boolean) {
                    throw InvalidArgumentException(
                        "Field 'launchable_only' must be a boolean.",
                        requestId,
                        action
                    )
                }
                v
            } else {
                false
            }

            // Canonical protocol field for sort field: sort_by ("label" | "package_name")
            val sortBy = if (payload.has("sort_by")) {
                when (val s = payload.optString("sort_by").trim().lowercase()) {
                    "label" -> SortField.LABEL
                    "package_name" -> SortField.PACKAGE_NAME
                    else -> throw InvalidArgumentException(
                        "Invalid value for 'sort_by': '$s'. Allowed values are 'label' or 'package_name'.",
                        requestId,
                        action
                    )
                }
            } else {
                SortField.LABEL
            }

            // Canonical protocol field for sort direction: sort_order ("asc" | "desc")
            val sortOrderParam = if (payload.has("sort_order")) {
                payload.optString("sort_order").trim().lowercase()
            } else if (payload.has("sort_direction")) {
                payload.optString("sort_direction").trim().lowercase()
            } else {
                "asc"
            }

            val sortDirection = when (sortOrderParam) {
                "asc", "ascending" -> SortDirection.ASC
                "desc", "descending" -> SortDirection.DESC
                else -> throw InvalidArgumentException(
                    "Invalid value for 'sort_order': '$sortOrderParam'. Allowed values are 'asc' or 'desc'.",
                    requestId,
                    action
                )
            }

            return AppFilter(
                includeSystem = includeSystem,
                includeDisabled = includeDisabled,
                launchableOnly = launchableOnly,
                sortBy = sortBy,
                sortDirection = sortDirection
            )
        }
    }
}

fun List<AppItem>.applySorting(filter: AppFilter): List<AppItem> {
    val comparator = when (filter.sortBy) {
        SortField.LABEL -> {
            val labelComparator = Comparator<AppItem> { a, b ->
                val cmp = a.label.compareTo(b.label, ignoreCase = true)
                if (cmp != 0) cmp else a.packageName.compareTo(b.packageName, ignoreCase = true)
            }
            if (filter.sortDirection == SortDirection.DESC) labelComparator.reversed() else labelComparator
        }
        SortField.PACKAGE_NAME -> {
            val pkgComparator = Comparator<AppItem> { a, b ->
                a.packageName.compareTo(b.packageName, ignoreCase = true)
            }
            if (filter.sortDirection == SortDirection.DESC) pkgComparator.reversed() else pkgComparator
        }
    }
    return this.sortedWith(comparator)
}
