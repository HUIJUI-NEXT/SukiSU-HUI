package com.sukisu.hui.ui.viewmodel

import com.sukisu.hui.design.style.HuiVisualStyle

/**
 * Skin half of the settings surface.
 *
 * Kept beside [SettingsViewModel] instead of inside it: the value carries no per-screen cache,
 * because [com.sukisu.hui.design.style.LocalHuiVisualStyle] is read from the theme root and
 * is what both the selector and every consumer see. Persisting the key is therefore the whole
 * write path — the preference listener in [MainActivityViewModel] rebuilds the root state, and
 * the new skin is on screen without a restart.
 */
fun SettingsViewModel.setVisualStyle(key: String) {
    repo.visualStyle = HuiVisualStyle.fromKey(key).key
}
