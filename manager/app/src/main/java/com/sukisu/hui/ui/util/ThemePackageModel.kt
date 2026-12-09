package com.sukisu.hui.ui.util

import kotlinx.serialization.Serializable
import java.io.File

/**
 * Appearance fields shared by both halves of an adaptive theme. A variant is applied as a whole
 * when the system switches between light and dark mode.
 */
@Serializable
data class ThemeVariantData(
    val themeMode: Int? = null,
    val miuixMonet: Boolean? = null,
    val keyColor: Int? = null,
    val colorStyle: String? = null,
    val colorSpec: String? = null,
    val cardBackgroundAlphaPercent: Int? = null,
    val customBackgroundBlurPercent: Int? = null,
    val customBackgroundScrimPercent: Int? = null,
    val hasBackground: Boolean? = null,
    val hasCardBackground: Boolean? = null,
    val hideHomeCardStatusText: Boolean? = null,
    val hideHomeCardDecoration: Boolean? = null,
    val homeCardStickerTransforms: List<HomeCardStickerTransform>? = null,
    val homeLayout: String? = null,
    val homeStatusAlignment: String? = null,
    val homeStatusScale: Float? = null,
    val homePillScale: Float? = null,
    val homeStatusWidthFraction: Float? = null,
    val homeCardImageStyle: String? = null,
    val showHomeCardImageWithoutBackground: Boolean? = null,
    val uiMode: String? = null,
    val enableFloatingBottomBar: Boolean? = null,
    val enableFloatingBottomBarBlur: Boolean? = null,
    val enableNavigationBadge: Boolean? = null,
    val enablePredictiveBack: Boolean? = null,
    val enableSwipeDismiss: Boolean? = null,
    val enableBlur: Boolean? = null,
    val enableProgressiveBlur: Boolean? = null,
    val pagerInterceptionMode: Int? = null,
    val pageScale: Float? = null,
    val moduleDescriptionMaxLines: Int? = null,
)

/**
 * Serializable part of a theme package. Fields are nullable so that packages written by newer
 * builds can still be applied by older ones as long as the known fields are valid.
 *
 * Format v3 adds [adaptive]: when it is set, [light] and [dark] each describe one complete
 * appearance and the package stores the image set for each mode. Older managers reject v3 rather
 * than applying only one half of the theme.
 */
@Suppress("SpellCheckingInspection")
@Serializable
data class ThemePackageData(
    val version: Int = ThemePackageStorage.BASE_VERSION,
    val themeMode: Int? = null,
    val miuixMonet: Boolean? = null,
    val keyColor: Int? = null,
    val colorStyle: String? = null,
    val colorSpec: String? = null,
    val cardBackgroundAlphaPercent: Int? = null,
    val customBackgroundBlurPercent: Int? = null,
    val customBackgroundScrimPercent: Int? = null,
    val hasBackground: Boolean? = null,
    val hasCardBackground: Boolean? = null,
    val hideHomeCardStatusText: Boolean? = null,
    val hideHomeCardDecoration: Boolean? = null,
    val homeCardStickerTransforms: List<HomeCardStickerTransform>? = null,
    val homeLayout: String? = null,
    val homeStatusAlignment: String? = null,
    val homeStatusScale: Float? = null,
    val homePillScale: Float? = null,
    val homeStatusWidthFraction: Float? = null,
    val homeCardImageStyle: String? = null,
    val showHomeCardImageWithoutBackground: Boolean? = null,
    val uiMode: String? = null,
    val appIconId: String? = null,
    val enableFloatingBottomBar: Boolean? = null,
    val enableFloatingBottomBarBlur: Boolean? = null,
    val enableNavigationBadge: Boolean? = null,
    val enablePredictiveBack: Boolean? = null,
    val enableSwipeDismiss: Boolean? = null,
    val enableBlur: Boolean? = null,
    val enableProgressiveBlur: Boolean? = null,
    val pagerInterceptionMode: Int? = null,
    val pageScale: Float? = null,
    val moduleDescriptionMaxLines: Int? = null,
    val moduleSortEnabledFirst: Boolean? = null,
    val moduleSortActionFirst: Boolean? = null,
    val moduleSortWebUiFirst: Boolean? = null,
    val moduleSortZygiskFirst: Boolean? = null,
    val moduleSortMetamoduleFirst: Boolean? = null,
    val moduleSortNameOrder: String? = null,
    val moduleSortManual: Boolean? = null,
    val customHomeTitle: String? = null,
    val customTexts: Map<String, String>? = null,
    /**
     * Bottom bar icon slots that carry a custom image. The images themselves live in
     * `bottom_bar_icon_<slot>` entries. Global for both adaptive and plain packages.
     */
    val bottomBarIcons: List<String>? = null,
    /**
     * Static color / image-effect overlay. Top-level for both adaptive and plain packages:
     * the overlay itself carries the light/dark split. Added in package format v4.
     */
    val appearance: AppearanceOverlayData? = null,
    
    val adaptive: Boolean? = null,
    val light: ThemeVariantData? = null,
    val dark: ThemeVariantData? = null,
)


data class ImportedThemeVariant(
    val data: ThemeVariantData,
    val backgroundPath: String? = null,
    val cardBackgroundPath: String? = null,
    val stickerPaths: List<String> = emptyList(),
)

/**
 * Parsed theme package plus paths to extracted temporary image files.
 * Callers are responsible for deleting or promoting these temporary files.
 */
data class ImportedTheme(
    val data: ThemePackageData,
    val backgroundPath: String? = null,
    val cardBackgroundPath: String? = null,
    val stickerPaths: List<String> = emptyList(),
    val bottomBarIconPaths: Map<String, String> = emptyMap(),
    val light: ImportedThemeVariant? = null,
    val dark: ImportedThemeVariant? = null,
) {
    val isAdaptive: Boolean
        get() = data.adaptive == true && light != null && dark != null


    fun temporaryFiles(): List<String> = buildList {
        backgroundPath?.let(::add)
        cardBackgroundPath?.let(::add)
        addAll(stickerPaths)
        addAll(bottomBarIconPaths.values)
        light?.let { variant ->
            variant.backgroundPath?.let(::add)
            variant.cardBackgroundPath?.let(::add)
            addAll(variant.stickerPaths)
        }
        dark?.let { variant ->
            variant.backgroundPath?.let(::add)
            variant.cardBackgroundPath?.let(::add)
            addAll(variant.stickerPaths)
        }
    }
}


data class ThemePackageVariantExport(
    val data: ThemeVariantData,
    val backgroundFile: File? = null,
    val cardBackgroundFile: File? = null,
    val cardStickerFiles: List<File> = emptyList(),
)


data class ThemePackageAdaptiveExport(
    val light: ThemePackageVariantExport,
    val dark: ThemePackageVariantExport,
)
