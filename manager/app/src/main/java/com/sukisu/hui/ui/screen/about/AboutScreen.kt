package com.sukisu.hui.ui.screen.about

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.sukisu.hui.data.update.UpdateChecker
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sukisu.hui.BuildConfig
import com.sukisu.hui.R
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.theme.Shapes
import com.sukisu.hui.ui.theme.ThemeController
import com.sukisu.hui.ui.theme.Typography
import com.sukisu.hui.ui.theme.animateAsState
import com.sukisu.hui.ui.theme.rememberKernelSUColorScheme
import com.sukisu.hui.ui.util.BuiltinAppIcons
import com.sukisu.hui.ui.util.customText
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.viewmodel.SettingsViewModel

// Miuix's own default accent, used when the Miuix skin runs without Monet or a custom key color.
private val MiuixDefaultSeed = Color(0xFF3482FF)

@Composable
fun AboutScreen() {
    val navigator = LocalNavigator.current
    val uriHandler = LocalUriHandler.current
    val viewModel = viewModel<SettingsViewModel>()
    val settingsState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // 打开关于页时查一次更新（GitHub 未认证接口 60 次/小时，所以只在进入时查）
    LaunchedEffect(Unit) {
        if (!settingsState.checkUpdate) return@LaunchedEffect
        UpdateChecker.latestRelease().onSuccess { info ->
            if (info == null) return@onSuccess
            val current = BuildConfig.VERSION_NAME
            val latest = info.tag.trimStart('v')
            val message = if (latest != current && latest.isNotEmpty()) {
                "发现新版本 ${info.tag}（当前 $current），点「检查更新」前往下载"
            } else {
                "已是最新版本 $current"
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val htmlString = stringResource(
        id = R.string.about_source_code,
        "<b><a href=\"https://github.com/HUIJUI-NEXT\">GitHub</a></b>",
        "<b><a href=\"https://t.me/HuiJuiSU\">Telegram</a></b>",
    ) + "<br/><a href=\"https://huijui-next.github.io/SukiSU-HUI/sponsor.html\">赞助 SukiSU HUI</a>" +
        "<br/><a href=\"https://github.com/HUIJUI-NEXT/SukiSU-HUI/releases/latest\">检查更新</a>" +
        "<br/><a href=\"https://github.com/HUIJUI-NEXT/SukiSU-HUI/actions\">检查 CI 构建</a>"
    val state = AboutUiState(
        title = customText(CustomTextKey.PAGE_ABOUT),
        appName = stringResource(R.string.app_name),
        versionName = BuildConfig.VERSION_NAME,
        icon = BuiltinAppIcons.find(settingsState.appIconId),
        links = extractLinks(htmlString),
        checkUpdate = settingsState.checkUpdate,
        checkCiUpdate = settingsState.checkCiUpdate,
        checkModuleUpdate = settingsState.checkModuleUpdate,
    )
    val actions = AboutScreenActions(
        onBack = dropUnlessResumed { navigator.pop() },
        onOpenLink = uriHandler::openUri,
        onSetCheckUpdate = viewModel::setCheckUpdate,
        onSetCheckCiUpdate = viewModel::setCheckCiUpdate,
        onSetCheckModuleUpdate = viewModel::setCheckModuleUpdate,
    )

    // The Material 3 Expressive page is shared by both skins; the Miuix skin has no Material theme above it.
    when (LocalUiMode.current) {
        UiMode.Material -> AboutScreenMaterial(state, actions)
        UiMode.Miuix -> MiuixSkinMaterialTheme { AboutScreenMaterial(state, actions) }
    }
}

@Composable
private fun MiuixSkinMaterialTheme(content: @Composable () -> Unit) {
    val appSettings = remember { ThemeController.getAppSettings() }
    val colorMode = appSettings.colorMode
    val darkTheme = colorMode.isDark || (colorMode.isSystem && isSystemInDarkTheme())
    val seedColor = when {
        appSettings.keyColor != 0 -> Color(appSettings.keyColor)
        colorMode.isMonet -> Color.Unspecified
        else -> MiuixDefaultSeed
    }
    val colorScheme = rememberKernelSUColorScheme(
        seedColor = seedColor,
        isDark = darkTheme,
        isAmoled = colorMode.isAmoled,
        paletteStyle = appSettings.paletteStyle,
        colorSpec = appSettings.colorSpec,
    )

    MaterialExpressiveTheme(
        colorScheme = colorScheme.animateAsState(),
        motionScheme = MotionScheme.expressive(),
        shapes = Shapes,
        typography = Typography,
        content = content,
    )
}
