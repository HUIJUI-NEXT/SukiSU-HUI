package com.sukisu.hui.ui.screen.susfs.component.miuix

import com.sukisu.hui.design.tokens.HuiSpacing
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.screen.susfs.util.AppInfoCache
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * Holds the thirteen static-kstat inputs so the dialog body can stay a layout description.
 * The values, their reset semantics and the `default` substitution on confirm are unchanged.
 */
internal class KstatStaticFieldsMiuix {
    var path by mutableStateOf("")
    var ino by mutableStateOf("")
    var dev by mutableStateOf("")
    var nlink by mutableStateOf("")
    var size by mutableStateOf("")
    var atime by mutableStateOf("")
    var atimeNsec by mutableStateOf("")
    var mtime by mutableStateOf("")
    var mtimeNsec by mutableStateOf("")
    var ctime by mutableStateOf("")
    var ctimeNsec by mutableStateOf("")
    var blocks by mutableStateOf("")
    var blksize by mutableStateOf("")

    fun reset() {
        path = ""
        ino = ""
        dev = ""
        nlink = ""
        size = ""
        atime = ""
        atimeNsec = ""
        mtime = ""
        mtimeNsec = ""
        ctime = ""
        ctimeNsec = ""
        blocks = ""
        blksize = ""
    }

    /** Fills the fields from a stored `path|ino|...|blksize` row; short rows leave them untouched. */
    fun applyConfig(initialConfig: String) {
        val parts = initialConfig.split("|")
        if (parts.size < 13) return
        path = parts[0]
        ino = parts[1].takeUnless { it == "default" }.orEmpty()
        dev = parts[2].takeUnless { it == "default" }.orEmpty()
        nlink = parts[3].takeUnless { it == "default" }.orEmpty()
        size = parts[4].takeUnless { it == "default" }.orEmpty()
        atime = parts[5].takeUnless { it == "default" }.orEmpty()
        atimeNsec = parts[6].takeUnless { it == "default" }.orEmpty()
        mtime = parts[7].takeUnless { it == "default" }.orEmpty()
        mtimeNsec = parts[8].takeUnless { it == "default" }.orEmpty()
        ctime = parts[9].takeUnless { it == "default" }.orEmpty()
        ctimeNsec = parts[10].takeUnless { it == "default" }.orEmpty()
        blocks = parts[11].takeUnless { it == "default" }.orEmpty()
        blksize = parts[12].takeUnless { it == "default" }.orEmpty()
    }
}

@Composable
fun AddKstatStaticallyDialogMiuix(
    showDialog: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String, String, String, String, String, String, String, String, String, String) -> Unit,
    isLoading: Boolean,
    initialConfig: String = ""
) {
    val fields = remember { KstatStaticFieldsMiuix() }

    LaunchedEffect(showDialog, initialConfig) {
        if (showDialog && initialConfig.isNotEmpty()) {
            fields.applyConfig(initialConfig)
        } else if (showDialog) {
            fields.reset()
        }
    }

    if (!showDialog) return

    WindowDialog(
        show = true,
        title = stringResource(
            if (initialConfig.isNotEmpty()) R.string.edit_kstat_statically_title else R.string.add_kstat_statically_title
        ),
        onDismissRequest = {
            onDismiss()
            fields.reset()
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
            ) {
                TextField(
                    value = fields.path,
                    onValueChange = { fields.path = it },
                    label = stringResource(R.string.file_or_directory_path_label),
                    useLabelAsPlaceholder = true,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isLoading,
                    singleLine = true
                )

                KstatIdentitySectionMiuix(fields, isLoading)
                KstatTimestampSectionMiuix(fields, isLoading)
                KstatStorageSectionMiuix(fields, isLoading)
                KstatDefaultHintMiuix()
            }

            KstatStaticActionsMiuix(fields, initialConfig, isLoading, onDismiss, onConfirm)
        }
    }
}

@Composable
internal fun KstatIdentitySectionMiuix(fields: KstatStaticFieldsMiuix, isLoading: Boolean) {
    KstatSectionMiuix(stringResource(R.string.kstat_section_identity)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMiuix("ino", fields.ino, { fields.ino = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMiuix("dev", fields.dev, { fields.dev = it }, !isLoading, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMiuix("nlink", fields.nlink, { fields.nlink = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMiuix("size", fields.size, { fields.size = it }, !isLoading, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun KstatTimestampSectionMiuix(fields: KstatStaticFieldsMiuix, isLoading: Boolean) {
    KstatSectionMiuix(stringResource(R.string.kstat_section_timestamps)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMiuix("atime", fields.atime, { fields.atime = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMiuix("atime_nsec", fields.atimeNsec, { fields.atimeNsec = it }, !isLoading, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMiuix("mtime", fields.mtime, { fields.mtime = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMiuix("mtime_nsec", fields.mtimeNsec, { fields.mtimeNsec = it }, !isLoading, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMiuix("ctime", fields.ctime, { fields.ctime = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMiuix("ctime_nsec", fields.ctimeNsec, { fields.ctimeNsec = it }, !isLoading, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun KstatStorageSectionMiuix(fields: KstatStaticFieldsMiuix, isLoading: Boolean) {
    KstatSectionMiuix(stringResource(R.string.kstat_section_storage)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMiuix("blocks", fields.blocks, { fields.blocks = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMiuix("blksize", fields.blksize, { fields.blksize = it }, !isLoading, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun KstatDefaultHintMiuix() {
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = colorScheme.secondaryContainer)
    ) {
        Text(
            text = stringResource(R.string.hint_use_default_value),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MiuixTheme.textStyles.body2,
            color = colorScheme.onSecondaryContainer
        )
    }
}

@Composable
internal fun KstatStaticActionsMiuix(
    fields: KstatStaticFieldsMiuix,
    initialConfig: String,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String, String, String, String, String, String, String, String, String, String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
    ) {
        MiuixTextButton(
            text = stringResource(R.string.cancel),
            onClick = {
                onDismiss()
                fields.reset()
            },
            enabled = !isLoading,
            modifier = Modifier.weight(1f)
        )
        MiuixTextButton(
            text = stringResource(if (initialConfig.isNotEmpty()) R.string.susfs_save else R.string.add),
            onClick = { confirmKstatStaticallyMiuix(fields, onConfirm) },
            enabled = fields.path.isNotBlank() && !isLoading,
            modifier = Modifier.weight(1f),
            colors = MiuixButtonDefaults.textButtonColorsPrimary()
        )
    }
}

/** Submits the trimmed fields, substituting `default` for empty ones, then clears the dialog. */
internal fun confirmKstatStaticallyMiuix(
    fields: KstatStaticFieldsMiuix,
    onConfirm: (String, String, String, String, String, String, String, String, String, String, String, String, String) -> Unit
) {
    if (fields.path.isBlank()) return
    onConfirm(
        fields.path.trim(),
        fields.ino.trim().ifBlank { "default" },
        fields.dev.trim().ifBlank { "default" },
        fields.nlink.trim().ifBlank { "default" },
        fields.size.trim().ifBlank { "default" },
        fields.atime.trim().ifBlank { "default" },
        fields.atimeNsec.trim().ifBlank { "default" },
        fields.mtime.trim().ifBlank { "default" },
        fields.mtimeNsec.trim().ifBlank { "default" },
        fields.ctime.trim().ifBlank { "default" },
        fields.ctimeNsec.trim().ifBlank { "default" },
        fields.blocks.trim().ifBlank { "default" },
        fields.blksize.trim().ifBlank { "default" }
    )
    fields.reset()
}

@Composable
internal fun KstatSectionMiuix(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)
        ) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.body1,
                fontWeight = FontWeight.Medium,
                color = colorScheme.primary
            )
            content()
        }
    }
}

@Composable
internal fun KstatNumberFieldMiuix(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        useLabelAsPlaceholder = true,
        modifier = modifier,
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.NumberSigned
        )
    )
}

/** Resolves the label/icon for one package, mirroring the result into [AppInfoCache]. */
internal suspend fun resolveAppInfoMiuix(context: Context, packageName: String): AppInfoCache.CachedAppInfo {
    val packageManager = context.packageManager
    return try {
        val superUserAppInfo = AppInfoCache.getAppInfoFromSuperUser(packageName)

        if (superUserAppInfo != null) {
            val drawable = try {
                superUserAppInfo.packageInfo?.applicationInfo?.let {
                    packageManager.getApplicationIcon(it)
                }
            } catch (_: Exception) {
                null
            }

            AppInfoCache.CachedAppInfo(
                appName = superUserAppInfo.appName,
                packageInfo = superUserAppInfo.packageInfo,
                drawable = drawable
            ).also { AppInfoCache.putAppInfo(packageName, it) }
        } else {
            val appInfo = packageManager.getPackageInfo(packageName, PackageManager.GET_META_DATA)

            val appName = try {
                appInfo.applicationInfo?.let {
                    packageManager.getApplicationLabel(it).toString()
                } ?: packageName
            } catch (_: Exception) {
                packageName
            }

            val drawable = try {
                appInfo.applicationInfo?.let {
                    packageManager.getApplicationIcon(it)
                }
            } catch (_: Exception) {
                null
            }

            AppInfoCache.CachedAppInfo(
                appName = appName,
                packageInfo = appInfo,
                drawable = drawable
            ).also { AppInfoCache.putAppInfo(packageName, it) }
        }
    } catch (_: Exception) {
        AppInfoCache.CachedAppInfo(
            appName = packageName,
            packageInfo = null,
            drawable = null
        ).also { AppInfoCache.putAppInfo(packageName, it) }
    }
}

@Composable
internal fun AppPathGroupHeaderMiuix(
    packageName: String,
    appName: String?,
    packageInfo: PackageInfo?,
    isLoadingAppInfo: Boolean,
    onEditGroup: (() -> Unit)?,
    onDeleteGroup: () -> Unit,
    isLoading: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppIconMiuix(
            packageName = packageName,
            packageInfo = packageInfo,
            modifier = Modifier.size(32.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            val displayName = appName?.ifEmpty { packageName } ?: packageName
            Text(
                text = displayName,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onSurface
            )
            if (!isLoadingAppInfo && appName?.isNotEmpty() == true && appName != packageName) {
                Text(
                    text = packageName,
                    style = MiuixTheme.textStyles.body2,
                    color = colorScheme.onSurfaceVariantSummary
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)
        ) {
            if (onEditGroup != null) {
                IconButton(
                    onClick = onEditGroup,
                    enabled = !isLoading
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.edit),
                        tint = colorScheme.primary
                    )
                }
            }
            IconButton(
                onClick = onDeleteGroup,
                enabled = !isLoading
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.delete),
                    tint = colorScheme.error
                )
            }
        }
    }
}

@Composable
internal fun AppPathGroupPathListMiuix(paths: List<String>) {
    paths.forEach { path ->
        Text(
            text = path,
            style = MiuixTheme.textStyles.body2,
            color = colorScheme.onSurfaceVariantSummary,
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    colorScheme.surfaceVariant.copy(alpha = 0.3f),
                    RoundedCornerShape(6.dp)
                )
                .padding(8.dp)
        )

        if (path != paths.last()) {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
