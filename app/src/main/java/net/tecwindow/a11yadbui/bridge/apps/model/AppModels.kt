package net.tecwindow.a11yadbui.bridge.apps.model

import net.tecwindow.a11yadbui.bridge.protocol.InvalidArgumentException
import org.json.JSONObject
import java.text.Collator
import java.util.Locale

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
    val includeUser: Boolean = true,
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
            val scope = resolveScope(payload, requestId, action)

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

            // Canonical protocol field for disabled apps: include_disabled
            val includeDisabled = optionalBoolean(payload, "include_disabled", requestId, action) ?: true

            // Canonical protocol field for launchable filter: launchable_only
            val launchableOnly = optionalBoolean(payload, "launchable_only", requestId, action) ?: false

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
                includeSystem = scope != AppScope.USER,
                includeUser = scope != AppScope.SYSTEM,
                includeDisabled = includeDisabled,
                launchableOnly = launchableOnly,
                sortBy = sortBy,
                sortDirection = sortDirection
            )
        }

        /**
         * Resolves the canonical `include_system` field and its aliases (`user_only`, `system_only`,
         * `filter`, `scope`) to one scope. Parameters that ask for different scopes are rejected.
         */
        private fun resolveScope(payload: JSONObject, requestId: String?, action: String?): AppScope {
            val requested = LinkedHashMap<String, AppScope>()

            val includeSystem = optionalBoolean(payload, "include_system", requestId, action)
            if (includeSystem == false) requested["include_system=false"] = AppScope.USER
            if (optionalBoolean(payload, "user_only", requestId, action) == true) {
                requested["user_only=true"] = AppScope.USER
            }
            if (optionalBoolean(payload, "system_only", requestId, action) == true) {
                requested["system_only=true"] = AppScope.SYSTEM
            }
            for (field in listOf("filter", "scope")) {
                if (!payload.has(field)) continue
                val value = payload.optString(field).trim().lowercase()
                requested["$field='$value'"] = when (value) {
                    "all" -> AppScope.ALL
                    "user", "user_only" -> AppScope.USER
                    "system", "system_only" -> AppScope.SYSTEM
                    else -> throw InvalidArgumentException(
                        "Invalid value for '$field': '$value'. Allowed values are 'all', 'user' or 'system'.",
                        requestId,
                        action
                    )
                }
            }
            // include_system=true is compatible with "all" and "system", but not with "user".
            if (includeSystem == true && AppScope.USER in requested.values) {
                requested["include_system=true"] = AppScope.ALL
            }

            if (requested.values.toSet().size > 1) {
                throw InvalidArgumentException(
                    "Contradictory filter parameters: ${requested.keys.joinToString()}.",
                    requestId,
                    action
                )
            }
            return requested.values.firstOrNull() ?: AppScope.ALL
        }

        private fun optionalBoolean(
            payload: JSONObject,
            field: String,
            requestId: String?,
            action: String?
        ): Boolean? {
            if (!payload.has(field)) return null
            return payload.opt(field) as? Boolean
                ?: throw InvalidArgumentException("Field '$field' must be a boolean.", requestId, action)
        }
    }
}

private enum class AppScope { ALL, USER, SYSTEM }

fun List<AppItem>.applySorting(filter: AppFilter): List<AppItem> {
    val comparator = when (filter.sortBy) {
        SortField.LABEL -> {
            // Order labels by the device language's rules, ignoring case.
            val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.SECONDARY }
            val labelComparator = Comparator<AppItem> { a, b ->
                val cmp = collator.compare(a.label, b.label)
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
