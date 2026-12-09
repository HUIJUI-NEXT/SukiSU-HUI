package com.sukisu.hui.ui.screen.susfs.content.miuix

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import com.sukisu.hui.R
import com.sukisu.hui.ui.screen.susfs.component.miuix.AppPathGroupCardMiuix
import com.sukisu.hui.ui.screen.susfs.component.miuix.PathItemCardMiuix
import com.sukisu.hui.ui.screen.susfs.component.miuix.SectionHeaderMiuix
import com.sukisu.hui.ui.screen.susfs.util.AppInfoCache
import com.sukisu.hui.ui.viewmodel.SuperUserViewModel
import kotlinx.coroutines.flow.distinctUntilChanged

/** Section bodies for [SusPathsContentMiuix]; composition order lives in the screen file. */

/** Keeps the app list and the resolved-app cache in sync with [SuperUserViewModel.apps]. */
@Composable
internal fun SusPathsCacheEffects(
    forceRefreshApps: Boolean,
    onAppsChanged: (List<SuperUserViewModel.AppInfo>) -> Unit
) {
    LaunchedEffect(Unit) {
        snapshotFlow { SuperUserViewModel.apps }
            .distinctUntilChanged()
            .collect { _ ->
                val apps = SuperUserViewModel.getAppsSafely()
                onAppsChanged(apps)
                if (apps.isNotEmpty()) {
                    try {
                        AppInfoCache.clearCache()
                    } catch (_: Exception) {
                    }
                }
            }
    }

    LaunchedEffect(forceRefreshApps) {
        if (forceRefreshApps) {
            try {
                AppInfoCache.clearCache()
            } catch (_: Exception) {
                // Ignore cache clear errors
            }
        }
    }
}

/** Groups configured paths by owning package; unowned paths land in the second component. */
internal fun buildSusPathGroups(
    susPaths: Set<String>,
    superUserApps: List<SuperUserViewModel.AppInfo>
): Pair<List<Pair<String, List<String>>>, List<String>> {
    val appPathRegex = Regex(".*/Android/data/([^/]+)/?.*")
    val uidPathRegex = Regex("/sys/fs/cgroup(?:/[^/]+)*/uid_([0-9]+)")
    val appPathMap = mutableMapOf<String, MutableList<String>>()
    val uidToPackageMap = mutableMapOf<String, String>()
    val others = mutableListOf<String>()

    // 构建UID到包名的映射
    try {
        superUserApps.forEach { app: SuperUserViewModel.AppInfo ->
            try {
                val uid = app.packageInfo.applicationInfo?.uid
                if (uid != null) {
                    uidToPackageMap[uid.toString()] = app.packageName
                }
            } catch (_: Exception) {
                // Ignore individual app errors
            }
        }
    } catch (_: Exception) {
        // Ignore mapping errors
    }

    susPaths.forEach { path ->
        val appDataMatch = appPathRegex.find(path)
        val uidMatch = uidPathRegex.find(path)

        when {
            appDataMatch != null -> {
                val packageName = appDataMatch.groupValues[1]
                appPathMap.getOrPut(packageName) { mutableListOf() }.add(path)
            }

            uidMatch != null -> {
                val uid = uidMatch.groupValues[1]
                val packageName = uidToPackageMap[uid]
                if (packageName != null) {
                    appPathMap.getOrPut(packageName) { mutableListOf() }.add(path)
                } else {
                    others.add(path)
                }
            }

            else -> {
                others.add(path)
            }
        }
    }

    val sortedAppGroups = appPathMap.toList()
        .sortedBy { it.first }
        .map { (packageName, paths) -> packageName to paths.sorted() }

    return Pair(sortedAppGroups, others.sorted())
}

@Composable
internal fun SusPathAppGroupsMiuix(
    groups: List<Pair<String, List<String>>>,
    isLoading: Boolean,
    onRemovePath: (String) -> Unit,
    onEditPath: ((String) -> Unit)?
) {
    if (groups.isEmpty()) return

    SectionHeaderMiuix(
        title = stringResource(R.string.app_paths_section),
        subtitle = null,
        icon = Icons.Default.Apps,
        count = groups.size
    )

    groups.forEach { (packageName, paths) ->
        AppPathGroupCardMiuix(
            packageName = packageName,
            paths = paths,
            onDeleteGroup = {
                paths.forEach { path -> onRemovePath(path) }
            },
            onEditGroup = if (onEditPath != null) {
                {
                    onEditPath(paths.first())
                }
            } else null,
            isLoading = isLoading
        )
    }
}

@Composable
internal fun SusPathOtherPathsMiuix(
    paths: List<String>,
    isLoading: Boolean,
    onRemovePath: (String) -> Unit,
    onEditPath: ((String) -> Unit)?
) {
    if (paths.isEmpty()) return

    SectionHeaderMiuix(
        title = stringResource(R.string.other_paths_section),
        subtitle = null,
        icon = Icons.Default.Folder,
        count = paths.size
    )

    paths.forEach { path ->
        PathItemCardMiuix(
            path = path,
            icon = Icons.Default.Folder,
            onDelete = { onRemovePath(path) },
            onEdit = if (onEditPath != null) {
                { onEditPath(path) }
            } else null,
            isLoading = isLoading
        )
    }
}
