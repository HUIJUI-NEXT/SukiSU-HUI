package com.sukisu.hui.ui.component.themeimport

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.sukisu.hui.R
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.screen.settings.ThemePackageOptions
import com.sukisu.hui.ui.util.CustomTextGroup

/**
 * Which parts of an imported theme package to apply.
 *
 * This function is deliberately the whole state of the dialog and nothing else: nineteen
 * saveable flags, one derived [ThemePackageOptions], then a hand-off to the Miuix or Material
 * rendering in ThemeOptionsParts.kt. The flags keep their own `rememberSaveable` call each, so
 * the saveable slots, their order and their restore behaviour are what they always were.
 */
@Composable
fun ThemeOptionsDialog(
    show: Boolean,
    title: String,
    message: String,
    hasBackgroundImage: Boolean,
    hasCardImage: Boolean,
    hasStickers: Boolean,
    hasAppIcon: Boolean,
    availableCustomTextGroups: Set<CustomTextGroup>,
    onDismissRequest: () -> Unit,
    onConfirm: (ThemePackageOptions) -> Unit,
    formatVersion: Int? = null,
    adaptive: Boolean = false,
    adaptiveNotice: Int = R.string.theme_adaptive_import_notice,
    forceMaterial: Boolean = false,
    hasCustomColors: Boolean = false,
    hasImageEffects: Boolean = false,
    hasBottomBarIcons: Boolean = false,
    onUpload: ((ThemePackageOptions) -> Unit)? = null,
) {
    if (!show) return

    val ui = ThemeOptionsUi(
        colors = rememberSaveable { mutableStateOf(true) },
        customColors = rememberSaveable { mutableStateOf(true) },
        imageEffects = rememberSaveable { mutableStateOf(true) },
        backgroundImage = rememberSaveable { mutableStateOf(true) },
        backgroundAppearance = rememberSaveable { mutableStateOf(true) },
        homeCardImage = rememberSaveable { mutableStateOf(true) },
        stickers = rememberSaveable { mutableStateOf(true) },
        homeCardDisplay = rememberSaveable { mutableStateOf(true) },
        appIcon = rememberSaveable { mutableStateOf(true) },
        customTexts = rememberSaveable { mutableStateOf(true) },
        customTextHome = rememberSaveable { mutableStateOf(true) },
        customTextPageMain = rememberSaveable { mutableStateOf(true) },
        customTextPageFeature = rememberSaveable { mutableStateOf(true) },
        customTextSettings = rememberSaveable { mutableStateOf(true) },
        interfaceMode = rememberSaveable { mutableStateOf(true) },
        interfaceSwitches = rememberSaveable { mutableStateOf(true) },
        interactionBehavior = rememberSaveable { mutableStateOf(true) },
        moduleDisplay = rememberSaveable { mutableStateOf(true) },
        bottomBarIcons = rememberSaveable { mutableStateOf(true) },
    )

    val options = ui.toOptions(
        hasBackgroundImage = hasBackgroundImage,
        hasCardImage = hasCardImage,
        hasStickers = hasStickers,
        hasAppIcon = hasAppIcon,
        hasCustomColors = hasCustomColors,
        hasImageEffects = hasImageEffects,
        hasBottomBarIcons = hasBottomBarIcons,
        availableCustomTextGroups = availableCustomTextGroups,
    )

    when (if (forceMaterial) UiMode.Material else LocalUiMode.current) {
        UiMode.Miuix -> MiuixOptionsDialog(
            ui = ui,
            options = options,
            availableCustomTextGroups = availableCustomTextGroups,
            title = title,
            message = message,
            formatVersion = formatVersion,
            adaptive = adaptive,
            adaptiveNotice = adaptiveNotice,
            hasCustomColors = hasCustomColors,
            hasBackgroundImage = hasBackgroundImage,
            hasCardImage = hasCardImage,
            hasStickers = hasStickers,
            hasAppIcon = hasAppIcon,
            hasImageEffects = hasImageEffects,
            hasBottomBarIcons = hasBottomBarIcons,
            onDismissRequest = onDismissRequest,
            onConfirm = onConfirm,
            onUpload = onUpload,
        )

        UiMode.Material -> MaterialOptionsDialog(
            ui = ui,
            options = options,
            availableCustomTextGroups = availableCustomTextGroups,
            title = title,
            message = message,
            formatVersion = formatVersion,
            adaptive = adaptive,
            adaptiveNotice = adaptiveNotice,
            hasCustomColors = hasCustomColors,
            hasBackgroundImage = hasBackgroundImage,
            hasCardImage = hasCardImage,
            hasStickers = hasStickers,
            hasAppIcon = hasAppIcon,
            hasImageEffects = hasImageEffects,
            hasBottomBarIcons = hasBottomBarIcons,
            onDismissRequest = onDismissRequest,
            onConfirm = onConfirm,
            onUpload = onUpload,
        )
    }
}