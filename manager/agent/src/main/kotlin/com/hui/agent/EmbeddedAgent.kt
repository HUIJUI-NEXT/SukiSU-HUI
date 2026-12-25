package com.hui.agent

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hui.agent.ui.theme.HuiTheme
import com.hui.agent.ui.viewmodel.HuiViewModelFactory
import com.hui.agent.ui.viewmodel.SettingsViewModel

/** Embeds the Orbit workbench in a host activity without starting another task. */
@Composable
fun HuiAgentEmbedded(managerBridge: HuiManagerBridge? = null) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? ComponentActivity ?: return
    val application = context.applicationContext as? Application ?: return
    val container = remember(application, managerBridge) {
        AppContainer(
            app = application,
            onExternalAudit = { event, fields -> managerBridge?.audit(event, fields.mapValues { it.value.toString() }) },
            managerBridge = managerBridge,
        )
    }
    val factory = remember(container) { HuiViewModelFactory(container) }
    val settingsVm: SettingsViewModel = viewModel(factory = factory)
    val settings by settingsVm.state.collectAsStateWithLifecycle()

    HuiTheme(
        mode = settings.themeMode,
        wallpaperPath = settings.wallpaperPath,
        wallpaperIsVideo = settings.wallpaperIsVideo,
        wallpaperBlur = settings.wallpaperBlur,
        wallpaperAlpha = settings.wallpaperAlpha,
        wallpaperDim = settings.wallpaperDim,
        reduceMotion = settings.reduceMotion,
    ) {
        HuiNav(container, factory, settingsVm, activity, embedded = true, managerBridge = managerBridge)
    }
}
