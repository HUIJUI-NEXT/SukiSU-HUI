package com.sukisu.hui.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.system.OsConstants
import android.widget.Toast
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.sukisu.hui.Natives
import com.sukisu.hui.R
import com.sukisu.hui.data.repository.SettingsRepository
import com.sukisu.hui.data.repository.SettingsRepositoryImpl
import com.sukisu.hui.ksuApp
import com.sukisu.hui.ui.screen.colorpalette.ColorPaletteUiState
import com.sukisu.hui.ui.screen.module.ModuleNameSort
import com.sukisu.hui.ui.screen.settings.SettingsUiState
import com.sukisu.hui.ui.screen.settings.ThemePackageOptions
import com.sukisu.hui.ui.theme.ColorMode
import com.sukisu.hui.ui.util.AdaptiveThemeDraft
import com.sukisu.hui.ui.util.AdaptiveThemeState
import com.sukisu.hui.ui.util.AdaptiveThemeStore
import com.sukisu.hui.ui.util.AdaptiveThemeVariantState
import com.sukisu.hui.ui.util.AppearanceOverlayData
import com.sukisu.hui.ui.util.AppearanceOverlayStore
import com.sukisu.hui.ui.util.BottomBarIconSlot
import com.sukisu.hui.ui.util.BuiltinAppIcon
import com.sukisu.hui.ui.util.BuiltinAppIcons
import com.sukisu.hui.ui.util.CustomTextGroup
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.HomeCardImageStyle
import com.sukisu.hui.ui.util.HomeCardSticker
import com.sukisu.hui.ui.util.HomeCardStickerTransform
import com.sukisu.hui.ui.util.HomeLayout
import com.sukisu.hui.ui.util.HomeStatusAlignment
import com.sukisu.hui.ui.util.HomeStatusStyle
import com.sukisu.hui.ui.util.ImageStorage
import com.sukisu.hui.ui.util.ImportedTheme
import com.sukisu.hui.ui.util.ImportedThemeVariant
import com.sukisu.hui.ui.util.ThemePackageAdaptiveExport
import com.sukisu.hui.ui.util.ThemePackageData
import com.sukisu.hui.ui.util.ThemePackageStorage
import com.sukisu.hui.ui.util.ThemePackageVariantExport
import com.sukisu.hui.ui.util.ThemeTrialManager
import com.sukisu.hui.ui.util.ThemeVariantData
import com.sukisu.hui.ui.util.customTextsInGroups
import com.sukisu.hui.ui.util.findActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File


internal fun SettingsViewModel.currentThemePayload(
    options: ThemePackageOptions,
    preferDraft: Boolean = true,
): CurrentThemePayload {
    val adaptive = adaptiveExportForPayload(options, preferDraft)
    val files = themePayloadFiles(options)
    return CurrentThemePayload(
        themePayloadData(options, files, adaptive),
        files.backgroundFile,
        files.cardBackgroundFile,
        files.cardStickerFiles,
        files.bottomBarIconFiles,
        adaptive,
    )
}

/** The draft wins over the applied adaptive theme, so an edited-but-unsaved draft exports. */
internal fun SettingsViewModel.adaptiveExportForPayload(
    options: ThemePackageOptions,
    preferDraft: Boolean,
): ThemePackageAdaptiveExport? {
    val draft = if (preferDraft) {
        AdaptiveThemeStore.loadDraft(repo)?.takeIf { it.complete }
    } else {
        null
    }
    val activeAdaptive = AdaptiveThemeStore.load(repo)
    return when {
        draft != null -> ThemePackageAdaptiveExport(
            light = buildVariantExport(requireNotNull(draft.light), options),
            dark = buildVariantExport(requireNotNull(draft.dark), options),
        )

        activeAdaptive != null -> buildAdaptiveExport(activeAdaptive, options)
        else -> null
    }
}

/** The files a theme package carries, resolved once before the payload is assembled. */
internal data class ThemePayloadFiles(
    val backgroundFile: File?,
    val cardBackgroundFile: File?,
    val stickerEntries: List<HomeCardSticker>,
    val cardStickerFiles: List<File>,
    val bottomBarIconFiles: Map<String, File>,
    val exportedIconId: String,
)

internal fun SettingsViewModel.themePayloadFiles(options: ThemePackageOptions): ThemePayloadFiles {
    val backgroundFile = if (options.backgroundImage) {
        if (repo.useSystemWallpaper) {
            ImageStorage.systemWallpaperFile(ksuApp).takeIf { it.isFile }
        } else {
            repo.customBackgroundUri
                .takeIf { it.isNotEmpty() }
                ?.let { path -> File(path).takeIf { it.isFile } }
        }
    } else null
    val cardBackgroundFile = if (options.homeCardImage) {
        repo.homeCardImagePath
            .takeIf { it.isNotEmpty() }
            ?.let { path -> File(path).takeIf { it.isFile } }
    } else null
    val stickerEntries = if (options.stickers) {
        repo.homeCardStickers.filter { File(it.path).isFile }
    } else {
        emptyList()
    }
    val bottomBarIconFiles = if (options.bottomBarIcons) {
        repo.bottomBarIcons.mapNotNull { (slot, path) ->
            if (BottomBarIconSlot.fromKey(slot) == null) return@mapNotNull null
            File(path).takeIf { it.isFile }?.let { slot to it }
        }.toMap()
    } else {
        emptyMap()
    }
    val builtinIconIds = setOf(
        BuiltinAppIcons.DEFAULT_ID,
        BuiltinAppIcons.KERNELSU_ID,
        BuiltinAppIcons.LOGO_ID,
        BuiltinAppIcons.ZAKO_ID,
    )
    val exportedIconId = if (repo.appIconId in builtinIconIds) {
        repo.appIconId
    } else {
        BuiltinAppIcons.DEFAULT_ID
    }
    return ThemePayloadFiles(
        backgroundFile = backgroundFile,
        cardBackgroundFile = cardBackgroundFile,
        stickerEntries = stickerEntries,
        cardStickerFiles = stickerEntries.map { File(it.path) },
        bottomBarIconFiles = bottomBarIconFiles,
        exportedIconId = exportedIconId,
    )
}

/** The package body: every group the user selected, `null` for the ones left out. */
internal fun SettingsViewModel.themePayloadData(
    options: ThemePackageOptions,
    files: ThemePayloadFiles,
    adaptive: ThemePackageAdaptiveExport?,
): ThemePackageData {
    return ThemePackageData(
        version = if (adaptive != null) {
            ThemePackageStorage.ADAPTIVE_VERSION
        } else {
            ThemePackageStorage.BASE_VERSION
        },
        themeMode = repo.themeMode.takeIf { options.colors },
        miuixMonet = repo.miuixMonet.takeIf { options.colors },
        keyColor = repo.keyColor.takeIf { options.colors },
        colorStyle = repo.colorStyle.takeIf { options.colors },
        colorSpec = repo.colorSpec.takeIf { options.colors },
        cardBackgroundAlphaPercent = repo.cardBackgroundAlphaPercent.takeIf { options.backgroundAppearance },
        customBackgroundBlurPercent = repo.customBackgroundBlurPercent.takeIf { options.backgroundAppearance },
        customBackgroundScrimPercent = repo.customBackgroundScrimPercent.takeIf { options.backgroundAppearance },
        hasBackground = if (options.backgroundImage) files.backgroundFile != null else null,
        hasCardBackground = if (options.homeCardImage) files.cardBackgroundFile != null else null,
        hideHomeCardStatusText = repo.hideHomeCardStatusText.takeIf { options.homeCardDisplay },
        hideHomeCardDecoration = repo.hideHomeCardDecoration.takeIf { options.homeCardDisplay },
        homeLayout = HomeLayout.fromValue(repo.homeLayout).value.takeIf { options.homeCardDisplay },
        homeStatusAlignment = HomeStatusAlignment.fromValue(repo.homeStatusAlignment).value
            .takeIf { options.homeCardDisplay },
        homeStatusScale = HomeStatusStyle.coerceScale(repo.homeStatusScale)
            .takeIf { options.homeCardDisplay },
        homePillScale = HomeStatusStyle.coercePillScale(repo.homePillScale)
            .takeIf { options.homeCardDisplay },
        homeStatusWidthFraction = HomeStatusStyle.coerceWidth(repo.homeStatusWidthFraction)
            .takeIf { options.homeCardDisplay },
        homeCardImageStyle = HomeCardImageStyle.fromValue(repo.homeCardImageStyle).value
            .takeIf { options.homeCardDisplay },
        showHomeCardImageWithoutBackground = repo.showHomeCardImageWithoutBackground
            .takeIf { options.homeCardDisplay },
        homeCardStickerTransforms = if (options.stickers) {
            files.stickerEntries.map { it.transform }
        } else {
            null
        },
        uiMode = repo.uiMode.takeIf { options.interfaceMode },
        appIconId = files.exportedIconId.takeIf { options.appIcon },
        enableBlur = repo.enableBlur.takeIf { options.interfaceSwitches },
        enableProgressiveBlur = repo.enableProgressiveBlur.takeIf { options.interfaceSwitches },
        enableFloatingBottomBar = repo.enableFloatingBottomBar.takeIf { options.interfaceSwitches },
        enableFloatingBottomBarBlur = repo.enableFloatingBottomBarBlur.takeIf { options.interfaceSwitches },
        enableNavigationBadge = repo.enableNavigationBadge.takeIf { options.interfaceSwitches },
        enablePredictiveBack = repo.enablePredictiveBack.takeIf { options.interactionBehavior },
        enableSwipeDismiss = repo.enableSwipeDismiss.takeIf { options.interactionBehavior },
        pagerInterceptionMode = repo.pagerInterceptionMode.takeIf { options.interactionBehavior },
        pageScale = repo.pageScale.takeIf { options.interactionBehavior },
        moduleSortEnabledFirst = repo.moduleSortEnabledFirst.takeIf { options.moduleDisplay },
        moduleSortActionFirst = repo.moduleSortActionFirst.takeIf { options.moduleDisplay },
        moduleSortWebUiFirst = repo.moduleSortWebUiFirst.takeIf { options.moduleDisplay },
        moduleSortZygiskFirst = repo.moduleSortZygiskFirst.takeIf { options.moduleDisplay },
        moduleSortMetamoduleFirst = repo.moduleSortMetamoduleFirst.takeIf { options.moduleDisplay },
        moduleSortNameOrder = repo.moduleSortNameOrder.takeIf { options.moduleDisplay },
        moduleSortManual = repo.moduleSortManual.takeIf { options.moduleDisplay },
        moduleDescriptionMaxLines = repo.moduleDescriptionMaxLines.takeIf { options.moduleDisplay },
        customHomeTitle = if (options.customTexts && CustomTextGroup.HOME in options.customTextGroups) {
            repo.customHomeTitle.takeIf { it.isNotBlank() }
        } else {
            null
        },
        customTexts = if (options.customTexts) {
            customTextsInGroups(repo.customTexts, options.customTextGroups)
                .takeIf { it.isNotEmpty() }
        } else {
            null
        },
        bottomBarIcons = files.bottomBarIconFiles.keys.toList().takeIf {
            options.bottomBarIcons
        },
        appearance = currentAppearanceForExport(options),
    )
}
internal fun SettingsViewModel.currentAppearanceForExport(options: ThemePackageOptions): AppearanceOverlayData? {
    val data = AppearanceOverlayStore.data(repo) ?: return null
    val colors = data.colors.takeIf { options.customColors }
    val image = data.image.takeIf { options.imageEffects }
    if (colors == null && image == null) return null
    return AppearanceOverlayData(colors = colors, image = image)
}

internal fun SettingsViewModel.buildAdaptiveExport(
    state: AdaptiveThemeState,
    options: ThemePackageOptions,
): ThemePackageAdaptiveExport = ThemePackageAdaptiveExport(
    light = buildVariantExport(state.light, options),
    dark = buildVariantExport(state.dark, options),
)

internal fun SettingsViewModel.buildVariantExport(
    variant: AdaptiveThemeVariantState,
    options: ThemePackageOptions,
): ThemePackageVariantExport {
    val source = variant.data
    val background = if (options.backgroundImage && source.hasBackground == true) {
        File(variant.backgroundPath).takeIf { it.isFile }
    } else {
        null
    }
    val card = if (options.homeCardImage && source.hasCardBackground == true) {
        File(variant.cardBackgroundPath).takeIf { it.isFile }
    } else {
        null
    }
    val stickers = if (options.stickers) {
        variant.stickers.map { File(it.path) }.filter { it.isFile }
    } else {
        emptyList()
    }
    return ThemePackageVariantExport(
        data = source.maskedForExport(
            repo = repo,
            options = options,
            backgroundFlag = exportBackgroundFlag(options, source, background),
            cardFlag = exportCardFlag(options, source, card),
            stickerTransforms = exportStickerTransforms(options, source, stickers),
        ),
        backgroundFile = background,
        cardBackgroundFile = card,
        cardStickerFiles = stickers,
    )
}

internal fun SettingsViewModel.exportBackgroundFlag(
    options: ThemePackageOptions,
    source: ThemeVariantData,
    background: File?,
): Boolean? {
    return when {
        !options.backgroundImage -> null
        source.hasBackground == false -> false
        source.hasBackground == true && background != null -> true
        // A missing file must not produce a package that claims to contain it.
        else -> null
    }
}

internal fun SettingsViewModel.exportCardFlag(
    options: ThemePackageOptions,
    source: ThemeVariantData,
    card: File?,
): Boolean? {
    return when {
        !options.homeCardImage -> null
        source.hasCardBackground == false -> false
        source.hasCardBackground == true && card != null -> true
        else -> null
    }
}

internal fun SettingsViewModel.exportStickerTransforms(
    options: ThemePackageOptions,
    source: ThemeVariantData,
    stickers: List<File>,
): List<HomeCardStickerTransform>? {
    return when {
        !options.stickers -> null
        source.homeCardStickerTransforms == null -> null
        source.homeCardStickerTransforms.isEmpty() -> source.homeCardStickerTransforms
        stickers.isEmpty() -> null
        else -> source.homeCardStickerTransforms
    }
}

/** Masks the groups the user did not export; [uiMode] and the switches stay global. */
internal fun ThemeVariantData.maskedForExport(
    repo: SettingsRepository,
    options: ThemePackageOptions,
    backgroundFlag: Boolean?,
    cardFlag: Boolean?,
    stickerTransforms: List<HomeCardStickerTransform>?,
): ThemeVariantData {
    return copy(
        themeMode = if (options.colors) themeMode else null,
        miuixMonet = if (options.colors) miuixMonet else null,
        keyColor = if (options.colors) keyColor else null,
        colorStyle = if (options.colors) colorStyle else null,
        colorSpec = if (options.colors) colorSpec else null,
        cardBackgroundAlphaPercent = if (options.backgroundAppearance) {
            cardBackgroundAlphaPercent
        } else {
            null
        },
        customBackgroundBlurPercent = if (options.backgroundAppearance) {
            customBackgroundBlurPercent
        } else {
            null
        },
        customBackgroundScrimPercent = if (options.backgroundAppearance) {
            customBackgroundScrimPercent
        } else {
            null
        },
        hasBackground = backgroundFlag,
        hasCardBackground = cardFlag,
        hideHomeCardStatusText = if (options.homeCardDisplay) {
            hideHomeCardStatusText
        } else {
            null
        },
        hideHomeCardDecoration = if (options.homeCardDisplay) {
            hideHomeCardDecoration
        } else {
            null
        },
        homeLayout = if (options.homeCardDisplay) homeLayout else null,
        homeStatusAlignment = if (options.homeCardDisplay) homeStatusAlignment else null,
        homeStatusScale = if (options.homeCardDisplay) homeStatusScale else null,
        homePillScale = if (options.homeCardDisplay) homePillScale else null,
        homeStatusWidthFraction = if (options.homeCardDisplay) {
            homeStatusWidthFraction
        } else {
            null
        },
        homeCardImageStyle = if (options.homeCardDisplay) homeCardImageStyle else null,
        showHomeCardImageWithoutBackground = if (options.homeCardDisplay) {
            showHomeCardImageWithoutBackground
        } else {
            null
        },
        homeCardStickerTransforms = stickerTransforms,
        uiMode = if (options.interfaceMode) repo.uiMode else null,
        // The chrome and behavior switches are global settings, not per light/dark appearance,
        // so both halves always carry the live values instead of what the state captured.
        enableBlur = if (options.interfaceSwitches) repo.enableBlur else null,
        enableProgressiveBlur = if (options.interfaceSwitches) {
            repo.enableProgressiveBlur
        } else {
            null
        },
        enableFloatingBottomBar = if (options.interfaceSwitches) {
            repo.enableFloatingBottomBar
        } else {
            null
        },
        enableFloatingBottomBarBlur = if (options.interfaceSwitches) {
            repo.enableFloatingBottomBarBlur
        } else {
            null
        },
        enableNavigationBadge = if (options.interfaceSwitches) {
            repo.enableNavigationBadge
        } else {
            null
        },
        enablePredictiveBack = if (options.interactionBehavior) {
            repo.enablePredictiveBack
        } else {
            null
        },
        enableSwipeDismiss = if (options.interactionBehavior) {
            repo.enableSwipeDismiss
        } else {
            null
        },
        pagerInterceptionMode = if (options.interactionBehavior) repo.pagerInterceptionMode else null,
        pageScale = if (options.interactionBehavior) repo.pageScale else null,
        moduleDescriptionMaxLines = if (options.moduleDisplay) repo.moduleDescriptionMaxLines else null,
    )
}
