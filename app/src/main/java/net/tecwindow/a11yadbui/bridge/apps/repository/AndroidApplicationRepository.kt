package net.tecwindow.a11yadbui.bridge.apps.repository

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.tecwindow.a11yadbui.bridge.apps.model.AppDetails
import net.tecwindow.a11yadbui.bridge.apps.model.AppFilter
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.AppPermissions
import net.tecwindow.a11yadbui.bridge.apps.model.DeclaredPermissionItem
import net.tecwindow.a11yadbui.bridge.apps.model.IconIdGenerator
import net.tecwindow.a11yadbui.bridge.apps.model.PermissionItem
import net.tecwindow.a11yadbui.bridge.apps.model.applySorting
import net.tecwindow.a11yadbui.bridge.logging.BridgeLogger

class AndroidApplicationRepository(
    private val context: Context
) : ApplicationRepository {

    // Android's shared 1 MB Binder buffer can overflow if multiple getInstalledPackages()
    // calls stream ParceledListSlice concurrently on devices with hundreds of apps.
    private val installedPackagesMutex = Mutex()

    override suspend fun getInstalledApps(filter: AppFilter): List<AppItem> = withContext(Dispatchers.IO) {
        val packageManager = context.packageManager

        val launchablePackages: Set<String>? = if (filter.launchableOnly) {
            val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            try {
                packageManager.queryIntentActivities(launcherIntent, 0)
                    .mapNotNull { it.activityInfo?.packageName }
                    .toSet()
            } catch (e: Exception) {
                BridgeLogger.w("Failed to query launcher activities: ${e.message}")
                null
            }
        } else {
            null
        }

        val packages = try {
            installedPackagesMutex.withLock {
                packageManager.installedPackagesCompat()
            }
        } catch (e: Exception) {
            BridgeLogger.e("Failed to get installed packages: ${e.message}", e)
            throw e
        }

        val appItems = mutableListOf<AppItem>()

        for (pkgInfo in packages) {
            try {
                val appInfo = pkgInfo.applicationInfo ?: continue
                val packageName = pkgInfo.packageName ?: continue

                if (launchablePackages != null && !launchablePackages.contains(packageName)) {
                    continue
                }

                val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

                if (if (isSystemApp) !filter.includeSystem else !filter.includeUser) {
                    continue
                }

                if (!filter.includeDisabled && !appInfo.enabled) {
                    continue
                }

                val rawLabel = try {
                    packageManager.getApplicationLabel(appInfo).toString().trim()
                } catch (_: Exception) {
                    ""
                }
                val label = if (rawLabel.isNotEmpty()) rawLabel else packageName

                val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
                val versionName = pkgInfo.versionName ?: ""
                val isEnabled = appInfo.enabled
                val iconId = IconIdGenerator.generate(packageName, versionCode, pkgInfo.lastUpdateTime)

                appItems.add(
                    AppItem(
                        packageName = packageName,
                        label = label,
                        versionName = versionName,
                        versionCode = versionCode,
                        isSystemApp = isSystemApp,
                        isEnabled = isEnabled,
                        iconId = iconId
                    )
                )
            } catch (e: Exception) {
                BridgeLogger.w("Failed to process package ${pkgInfo.packageName}: ${e.message}")
            }
        }

        appItems.applySorting(filter)
    }

    override suspend fun getAppDetails(packageName: String): AppDetails? = withContext(Dispatchers.IO) {
        val packageManager = context.packageManager
        try {
            val pkgInfo = packageManager.packageInfoCompat(packageName, 0)
            val appInfo = pkgInfo.applicationInfo ?: return@withContext null

            val rawLabel = try {
                packageManager.getApplicationLabel(appInfo).toString().trim()
            } catch (_: Exception) {
                ""
            }
            val label = if (rawLabel.isNotEmpty()) rawLabel else packageName

            val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
            val versionName = pkgInfo.versionName ?: ""
            val isEnabled = appInfo.enabled
            val iconId = IconIdGenerator.generate(packageName, versionCode, pkgInfo.lastUpdateTime)

            val installer: String? = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    packageManager.getInstallSourceInfo(packageName).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.getInstallerPackageName(packageName)
                }
            } catch (_: Exception) {
                null
            }

            val codePath = appInfo.sourceDir ?: ""
            val minSdk = appInfo.minSdkVersion
            val targetSdk = appInfo.targetSdkVersion

            AppDetails(
                packageName = packageName,
                label = label,
                versionName = versionName,
                versionCode = versionCode,
                isSystemApp = isSystemApp,
                isEnabled = isEnabled,
                installer = installer,
                codePath = codePath,
                minSdkVersion = minSdk,
                targetSdkVersion = targetSdk,
                firstInstallTimeMs = pkgInfo.firstInstallTime,
                lastUpdateTimeMs = pkgInfo.lastUpdateTime,
                iconId = iconId
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (e: Exception) {
            BridgeLogger.w("Error retrieving package info for $packageName: ${e.message}")
            null
        }
    }

    override suspend fun getAppPermissions(packageName: String): AppPermissions? = withContext(Dispatchers.IO) {
        val packageManager = context.packageManager
        try {
            val pkgInfo = packageManager.packageInfoCompat(packageName, PackageManager.GET_PERMISSIONS)

            val requestedList = mutableListOf<PermissionItem>()
            var grantedCount = 0
            var deniedCount = 0

            val reqPerms = pkgInfo.requestedPermissions
            val reqFlags = pkgInfo.requestedPermissionsFlags

            if (reqPerms != null) {
                for (i in reqPerms.indices) {
                    val permName = reqPerms[i]
                    val flag = if (reqFlags != null && i < reqFlags.size) reqFlags[i] else 0
                    val isGranted = (flag and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0

                    if (isGranted) {
                        grantedCount++
                    } else {
                        deniedCount++
                    }

                    val protectionLevel = try {
                        val permInfo = packageManager.getPermissionInfo(permName, 0)
                        formatProtectionLevel(permInfo.protectionLevel)
                    } catch (_: Exception) {
                        "unknown"
                    }

                    requestedList.add(
                        PermissionItem(
                            permission = permName,
                            granted = isGranted,
                            protectionLevel = protectionLevel,
                            flags = flag
                        )
                    )
                }
            }

            val declaredList = mutableListOf<DeclaredPermissionItem>()
            val permissions = pkgInfo.permissions
            if (permissions != null) {
                for (permInfo in permissions) {
                    declaredList.add(
                        DeclaredPermissionItem(
                            permission = permInfo.name,
                            protectionLevel = formatProtectionLevel(permInfo.protectionLevel)
                        )
                    )
                }
            }

            AppPermissions(
                packageName = packageName,
                totalRequested = requestedList.size,
                totalGranted = grantedCount,
                totalDenied = deniedCount,
                requestedPermissions = requestedList,
                declaredPermissions = declaredList
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (e: Exception) {
            BridgeLogger.w("Error retrieving permissions for $packageName: ${e.message}")
            null
        }
    }

    private fun PackageManager.installedPackagesCompat(): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        } else {
            getInstalledPackages(0)
        }

    private fun PackageManager.packageInfoCompat(packageName: String, flags: Int): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            getPackageInfo(packageName, flags)
        }

    private fun formatProtectionLevel(protectionLevel: Int): String {
        val base = protectionLevel and PermissionInfo.PROTECTION_MASK_BASE
        return when (base) {
            PermissionInfo.PROTECTION_NORMAL -> "normal"
            PermissionInfo.PROTECTION_DANGEROUS -> "dangerous"
            PermissionInfo.PROTECTION_SIGNATURE -> "signature"
            @Suppress("DEPRECATION")
            PermissionInfo.PROTECTION_SIGNATURE_OR_SYSTEM -> "signatureOrSystem"
            PermissionInfo.PROTECTION_INTERNAL -> "internal"
            else -> "unknown"
        }
    }
}
