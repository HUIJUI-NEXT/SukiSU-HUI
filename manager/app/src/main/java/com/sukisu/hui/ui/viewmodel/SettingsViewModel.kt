@file:Suppress("SpellCheckingInspection")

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

internal data class CurrentThemePayload(
    val data: ThemePackageData,
    val backgroundFile: File?,
    val cardBackgroundFile: File?,
    val stickerFiles: List<File>,
    val bottomBarIconFiles: Map<String, File> = emptyMap(),
    val adaptive: ThemePackageAdaptiveExport? = null,
)

class SettingsViewModel(
    internal val repo: SettingsRepository = SettingsRepositoryImpl()
) : ViewModel() {

    /** Parsed once when the view model is created; the store caches by raw JSON afterward. */
    private val initialAppearanceData = AppearanceOverlayStore.data(repo)

    private val _uiState = MutableStateFlow(SettingsUiState(
        checkUpdate = repo.checkUpdate,
        checkCiUpdate = repo.checkCiUpdate,
        checkModuleUpdate = repo.checkModuleUpdate,
        backgroundAppearanceExpanded = repo.backgroundAppearanceExpanded,
        backgroundSectionExpanded = repo.backgroundSectionExpanded,
        themePackageSectionExpanded = repo.themePackageSectionExpanded,
        appearanceSectionExpanded = repo.appearanceSectionExpanded,
        homeCardSectionExpanded = repo.homeCardSectionExpanded,
        colorsSectionExpanded = repo.colorsSectionExpanded,
        bottomBarSectionExpanded = repo.bottomBarSectionExpanded,
        interactionSectionExpanded = repo.interactionSectionExpanded,
        detailsSectionExpanded = repo.detailsSectionExpanded,
        customHomeTitle = repo.customHomeTitle,
        customTexts = repo.customTexts,
        themeStoreBaseUrl = repo.themeStoreBaseUrl,
        themeStoreToken = repo.themeStoreToken,
        themeStoreAuthorId = repo.themeStoreAuthorId,
        themeStoreAuthorName = repo.themeStoreAuthorName,
        themeStoreAdminUrl = repo.themeStoreAdminUrl,
        themeStoreExtraSources = repo.themeStoreExtraSources,
        homeCardImagePath = repo.homeCardImagePath,
        hideHomeCardStatusText = repo.hideHomeCardStatusText,
        hideHomeCardDecoration = repo.hideHomeCardDecoration,
        homeCardStickers = repo.homeCardStickers,
        adaptiveThemeActive = AdaptiveThemeStore.isActive(repo),
        adaptiveDraftLightCaptured = AdaptiveThemeStore.loadDraft(repo)?.light != null,
        adaptiveDraftDarkCaptured = AdaptiveThemeStore.loadDraft(repo)?.dark != null,
        adaptiveDraftComplete = AdaptiveThemeStore.loadDraft(repo)?.complete == true,
        customAppearanceJson = repo.customAppearanceJson,
        customColorsPresent = initialAppearanceData?.colors != null,
        imageEffectsPresent = initialAppearanceData?.image != null,
        appearance = AppearanceOverlayStore.load(repo),
        appearanceData = initialAppearanceData,
    ))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    /**
     * The appearance page's own state. It is derived from [uiState] only when a setting actually
     * changes, so enum/string parsing and the preview inputs never run per recomposition.
     */
    val colorPaletteState: StateFlow<ColorPaletteUiState> = _uiState
        .map { it.toColorPaletteUiState() }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = _uiState.value.toColorPaletteUiState(),
        )

    /**
     * Incremented whenever the background seed is about to be recomputed or replaced. A scoring
     * run only commits its result while its generation is still current, so a slower run started
     * by an earlier tap cannot overwrite a newer choice.
     */
    private var seedGeneration = 0

    
    private var wallpaperGeneration = 0

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val appearanceData = withContext(Dispatchers.IO) { AppearanceOverlayStore.data(repo) }
            val systemWallpaperPath = ImageStorage.systemWallpaperFile(ksuApp)
                .takeIf { it.isFile }?.absolutePath.orEmpty()
            _uiState.update {
                it.refreshedGeneral()
                    .refreshedHomeCard()
                    .refreshedTheme()
                    .refreshedAppearance(appearanceData)
                    .refreshedSystemStatus()
                    .refreshedBackground(systemWallpaperPath)
            }
        }
    }

    /** Static settings: update checks, icon, expanded sections, custom texts, adaptive flags. */
    private fun SettingsUiState.refreshedGeneral(): SettingsUiState {
        return copy(
            uiMode = repo.uiMode,
            appLanguage = repo.appLanguage,
            checkUpdate = repo.checkUpdate,
            checkCiUpdate = repo.checkCiUpdate,
            checkModuleUpdate = repo.checkModuleUpdate,
            appIconId = repo.appIconId,
            appIconDynamicColor = repo.appIconDynamicColor,
            backgroundAppearanceExpanded = repo.backgroundAppearanceExpanded,
            backgroundSectionExpanded = repo.backgroundSectionExpanded,
            themePackageSectionExpanded = repo.themePackageSectionExpanded,
            appearanceSectionExpanded = repo.appearanceSectionExpanded,
            homeCardSectionExpanded = repo.homeCardSectionExpanded,
            colorsSectionExpanded = repo.colorsSectionExpanded,
            bottomBarSectionExpanded = repo.bottomBarSectionExpanded,
            interactionSectionExpanded = repo.interactionSectionExpanded,
            detailsSectionExpanded = repo.detailsSectionExpanded,
            customHomeTitle = repo.customHomeTitle,
            customTexts = repo.customTexts,
            adaptiveThemeActive = AdaptiveThemeStore.isActive(repo),
            adaptiveDraftLightCaptured = AdaptiveThemeStore.loadDraft(repo)?.light != null,
            adaptiveDraftDarkCaptured = AdaptiveThemeStore.loadDraft(repo)?.dark != null,
            adaptiveDraftComplete = AdaptiveThemeStore.loadDraft(repo)?.complete == true,
        )
    }

    /** Home card, stickers, bottom bar icons and the home status style. */
    private fun SettingsUiState.refreshedHomeCard(): SettingsUiState {
        return copy(
            homeCardImagePath = repo.homeCardImagePath,
            hideHomeCardStatusText = repo.hideHomeCardStatusText,
            hideHomeCardDecoration = repo.hideHomeCardDecoration,
            homeCardStickers = repo.homeCardStickers,
            bottomBarIcons = repo.bottomBarIcons,
            homeLayout = HomeLayout.fromValue(repo.homeLayout),
            homeStatusAlignment = HomeStatusAlignment.fromValue(repo.homeStatusAlignment),
            homeStatusScale = HomeStatusStyle.coerceScale(repo.homeStatusScale),
            homePillScale = HomeStatusStyle.coercePillScale(repo.homePillScale),
            homeStatusWidthFraction = HomeStatusStyle.coerceWidth(repo.homeStatusWidthFraction),
            homeCardImageStyle = HomeCardImageStyle.fromValue(repo.homeCardImageStyle),
            showHomeCardImageWithoutBackground = repo.showHomeCardImageWithoutBackground,
        )
    }

    /** Theme mode, colour spec and the appearance-switch toggles. */
    private fun SettingsUiState.refreshedTheme(): SettingsUiState {
        return copy(
            themeMode = repo.themeMode,
            miuixMonet = repo.miuixMonet,
            keyColor = repo.keyColor,
            colorStyle = repo.colorStyle,
            colorSpec = repo.colorSpec,
            enablePredictiveBack = repo.enablePredictiveBack,
            enableSwipeDismiss = repo.enableSwipeDismiss,
            pagerInterceptionMode = repo.pagerInterceptionMode,
            enableBlur = repo.enableBlur,
            enableProgressiveBlur = repo.enableProgressiveBlur,
            enableFloatingBottomBar = repo.enableFloatingBottomBar,
            enableFloatingBottomBarBlur = repo.enableFloatingBottomBarBlur,
            enableNavigationBadge = repo.enableNavigationBadge,
            pageScale = repo.pageScale,
            moduleDescriptionMaxLines = repo.moduleDescriptionMaxLines,
            enableWebDebugging = repo.enableWebDebugging,
            autoDeleteModuleZip = repo.autoDeleteModuleZip,
            autoDeleteUpdateApk = repo.autoDeleteUpdateApk,
            showFullStatus = repo.showFullStatus,
            hideHomeWarnings = repo.hideHomeWarnings,
            showAiHomeCard = repo.showAiHomeCard,
        )
    }

    /** The stored colour / image-effect overlay, parsed once per refresh. */
    private fun SettingsUiState.refreshedAppearance(
        appearanceData: AppearanceOverlayData?,
    ): SettingsUiState {
        return copy(
            customAppearanceJson = repo.customAppearanceJson,
            customColorsPresent = appearanceData?.colors != null,
            imageEffectsPresent = appearanceData?.image != null,
            appearance = AppearanceOverlayStore.load(repo),
            appearanceData = appearanceData,
        )
    }

    /** Root-side feature switches, read once and normalised for the UI. */
    private suspend fun SettingsUiState.refreshedSystemStatus(): SettingsUiState {
        val suCompatStatus = repo.getSuCompatStatus()
        val suCompatPersistValue = repo.getSuCompatPersistValue()
        val isSuEnabled = repo.isSuEnabled()
        // Forced features show the value in effect, the persisted one is ignored
        val suCompatMode = when {
            suCompatStatus == "forced" -> if (isSuEnabled) 0 else 2
            suCompatPersistValue == 0L -> 2
            !isSuEnabled -> 1
            else -> 0
        }
        val kernelUmountStatus = repo.getKernelUmountStatus()
        val isKernelUmountEnabled = repo.isKernelUmountEnabled()
        val selinuxHideStatus = repo.getSelinuxHideStatus()
        val isSelinuxHideEnabled = repo.isSelinuxHideEnabled()
        val avcSpoofStatus = repo.getAvcSpoofStatus()
        val isAvcSpoofEnabled = repo.isAvcSpoofEnabled()
        val mountHideStatus = repo.getMountHideStatus()
        val isMountHideEnabled = repo.isMountHideEnabled()
        val sulogStatus = repo.getSulogStatus()
        val isSulogEnabled = if (sulogStatus == "forced") {
            repo.getSulogValue() == 1L
        } else {
            repo.getSulogPersistValue() == 1L
        }
        val adbRootStatus = repo.getAdbRootStatus()
        val isAdbRootEnabled = if (adbRootStatus == "forced") {
            repo.getAdbRootValue() == 1L
        } else {
            repo.getAdbRootPersistValue() == 1L
        }
        val shellSuAdbOnlyStatus = repo.getShellSuAdbOnlyStatus()
        val isShellSuAdbOnlyEnabled = if (shellSuAdbOnlyStatus == "forced") {
            repo.getShellSuAdbOnlyValue() == 1L
        } else {
            repo.getShellSuAdbOnlyPersistValue() == 1L
        }
        return copy(
            suCompatStatus = suCompatStatus,
            suCompatMode = suCompatMode,
            isSuEnabled = isSuEnabled,
            kernelUmountStatus = kernelUmountStatus,
            isKernelUmountEnabled = isKernelUmountEnabled,
            selinuxHideStatus = selinuxHideStatus,
            isSelinuxHideEnabled = isSelinuxHideEnabled,
            avcSpoofStatus = avcSpoofStatus,
            isAvcSpoofEnabled = isAvcSpoofEnabled,
            mountHideStatus = mountHideStatus,
            isMountHideEnabled = isMountHideEnabled,
            sulogStatus = sulogStatus,
            isSulogEnabled = isSulogEnabled,
            adbRootStatus = adbRootStatus,
            isAdbRootEnabled = isAdbRootEnabled,
            shellSuAdbOnlyStatus = shellSuAdbOnlyStatus,
            isShellSuAdbOnlyEnabled = isShellSuAdbOnlyEnabled,
            isDefaultUmountModules = repo.isDefaultUmountModules(),
            isLkmMode = repo.isLkmMode(),
            autoJailbreak = repo.autoJailbreak,
            builtinZygisk = repo.builtinZygisk,
            useSoftReboot = repo.useSoftReboot,
            isLateLoadMode = Natives.isLateLoadMode,
        )
    }

    /** Background file, wallpaper mode and the background colour sliders. */
    private fun SettingsUiState.refreshedBackground(
        systemWallpaperPath: String,
    ): SettingsUiState {
        return copy(
            customBackgroundUri = repo.customBackgroundUri,
            customBackgroundUpdatedAt = repo.customBackgroundUpdatedAt,
            useSystemWallpaper = repo.useSystemWallpaper && systemWallpaperPath.isNotEmpty(),
            systemWallpaperPath = systemWallpaperPath,
            extractColorFromBackground = repo.derivesKeyColorFromBackground(),
            cardBackgroundAlphaPercent = repo.cardBackgroundAlphaPercent,
            customBackgroundBlurPercent = repo.customBackgroundBlurPercent,
            customBackgroundScrimPercent = repo.customBackgroundScrimPercent,
        )
    }

    fun stagePickedBackground(context: Context, uri: Uri, onReady: (String?) -> Unit) {
        viewModelScope.launch {
            val path = ImageStorage.stageUri(context, uri)
            if (path == null) {
                Toast.makeText(
                    ksuApp,
                    R.string.background_crop_prepare_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
            onReady(path)
        }
    }

    fun stageCurrentBackground(context: Context, onReady: (String?) -> Unit) {
        viewModelScope.launch {
            val current = repo.customBackgroundUri
            val path = if (current.isNotEmpty()) {
                ImageStorage.stageFile(context, File(current))
            } else {
                null
            }
            if (path == null) {
                Toast.makeText(
                    ksuApp,
                    R.string.background_crop_prepare_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
            onReady(path)
        }
    }

    suspend fun finishBackgroundCrop(
        context: Context,
        output: File,
        sourcePath: String?,
    ): Boolean = withContext(Dispatchers.IO) {
        val savedPath = ImageStorage.replace(context, output) ?: return@withContext false
        deactivateAdaptiveTheme()
        runCatching { if (output.isFile) output.delete() }
        ImageStorage.discardStaged(sourcePath)
        val seed = if (repo.derivesKeyColorFromBackground()) {
            ImageStorage.extractSeedColor(File(savedPath), repo.keyColor)
        } else {
            repo.keyColor
        }
        repo.customBackgroundUri = savedPath
        repo.customBackgroundUpdatedAt = System.currentTimeMillis()
        repo.keyColor = seed
        _uiState.update {
            it.copy(
                customBackgroundUri = savedPath,
                customBackgroundUpdatedAt = repo.customBackgroundUpdatedAt,
                keyColor = seed,
            )
        }
        true
    }

    suspend fun applyOriginalBackground(context: Context, sourcePath: String): Boolean =
        withContext(Dispatchers.IO) {
            val source = File(sourcePath)
            if (!source.isFile) return@withContext false
            finishBackgroundCrop(context, source, null)
        }

    fun refreshBackgroundAppearance() {
        if (repo.useSystemWallpaper) {
            viewModelScope.launch {
                refreshSystemWallpaperCache()
                updateBackgroundAppearanceState()
            }
        } else {
            updateBackgroundAppearanceState()
        }
    }

    private suspend fun refreshSystemWallpaperCache() {
        val generation = wallpaperGeneration
        val derivesKeyColor = repo.derivesKeyColorFromBackground()
        val result = ImageStorage.captureSystemWallpaper(ksuApp, force = false)
        if (generation != wallpaperGeneration) return
        if (result.changed) {
            repo.customBackgroundUpdatedAt = System.currentTimeMillis()
            if (derivesKeyColor && result.path != null) {
                repo.keyColor = ImageStorage.extractSeedColor(File(result.path), repo.keyColor)
            }
        }
        if (result.path == null) {
            // The cache cannot be decoded or rebuilt; fall back to the picked image.
            repo.useSystemWallpaper = false
        }
    }

    private fun updateBackgroundAppearanceState() {
        val useSystemWallpaper = repo.useSystemWallpaper
        val systemWallpaperPath = ImageStorage.systemWallpaperFile(ksuApp)
            .takeIf { it.isFile }?.absolutePath.orEmpty()
        _uiState.update {
            it.copy(
                customBackgroundUri = repo.customBackgroundUri,
                customBackgroundUpdatedAt = repo.customBackgroundUpdatedAt,
                cardBackgroundAlphaPercent = repo.cardBackgroundAlphaPercent,
                customBackgroundBlurPercent = repo.customBackgroundBlurPercent,
                customBackgroundScrimPercent = repo.customBackgroundScrimPercent,
                keyColor = repo.keyColor,
                useSystemWallpaper = useSystemWallpaper && systemWallpaperPath.isNotEmpty(),
                systemWallpaperPath = systemWallpaperPath,
                extractColorFromBackground = repo.derivesKeyColorFromBackground(),
            )
        }
    }

    fun setUseSystemWallpaper(context: Context, enabled: Boolean) {
        if (!enabled) {
            wallpaperGeneration++
            repo.useSystemWallpaper = false
            _uiState.update {
                it.copy(
                    useSystemWallpaper = false,
                    systemWallpaperPath = "",
                    isSystemWallpaperBusy = false,
                )
            }
            return
        }
        if (_uiState.value.isSystemWallpaperBusy) return
        val generation = ++wallpaperGeneration
        _uiState.update { it.copy(isSystemWallpaperBusy = true) }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    ImageStorage.captureSystemWallpaper(context, force = true)
                }
                if (generation != wallpaperGeneration) return@launch
                if (result.path == null) {
                    Toast.makeText(
                        ksuApp,
                        R.string.settings_system_wallpaper_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@launch
                }

                val keyColor = if (repo.derivesKeyColorFromBackground()) {
                    withContext(Dispatchers.IO) {
                        ImageStorage.extractSeedColor(File(result.path), repo.keyColor)
                    }
                } else {
                    repo.keyColor
                }
                val updatedAt = System.currentTimeMillis()
                deactivateAdaptiveTheme()
                repo.useSystemWallpaper = true
                repo.customBackgroundUpdatedAt = updatedAt
                if (repo.derivesKeyColorFromBackground()) repo.keyColor = keyColor
                _uiState.update {
                    it.copy(
                        useSystemWallpaper = true,
                        systemWallpaperPath = result.path,
                        customBackgroundUpdatedAt = updatedAt,
                        keyColor = keyColor,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(
                    ksuApp,
                    R.string.settings_system_wallpaper_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            } finally {
                _uiState.update { it.copy(isSystemWallpaperBusy = false) }
            }
        }
    }

    fun setExtractColorFromBackground(enabled: Boolean) {
        val generation = ++seedGeneration
        repo.extractColorFromBackground = enabled
        if (!enabled) {
            _uiState.update { it.copy(extractColorFromBackground = false) }
            return
        }
        // The palette keeps the current color until the background has been scored, so there is
        // no flash through the system default; the pending color is published to the activity.
        val previousKeyColor = repo.keyColor
        // Commit the flip first so the switch responds immediately; the seed lands when the
        // background has been scored (decoding it can take a while on large wallpapers).
        _uiState.update { it.copy(extractColorFromBackground = true) }

        val background = repo.activeBackgroundFile() ?: return

        viewModelScope.launch {
            publishPendingSeed(previousKeyColor)
            val seed = ImageStorage.extractSeedColor(background, previousKeyColor)
            // Skip the write if another tap or color pick started a newer run in the meantime.
            if (generation != seedGeneration) return@launch
            clearPendingSeed()
            repo.keyColor = seed
            _uiState.update { it.copy(keyColor = seed) }
        }
    }

    fun clearCustomBackground(context: Context) {
        deactivateAdaptiveTheme()
        viewModelScope.launch(Dispatchers.IO) {
            ImageStorage.clear(context)
            repo.customBackgroundUri = ""
            repo.customBackgroundUpdatedAt = System.currentTimeMillis()
            _uiState.update {
                it.copy(
                    customBackgroundUri = "",
                    customBackgroundUpdatedAt = repo.customBackgroundUpdatedAt,
                )
            }
        }
    }

    fun setCardBackgroundAlphaPercent(percent: Int) {
        repo.cardBackgroundAlphaPercent = percent
        _uiState.update { it.copy(cardBackgroundAlphaPercent = percent) }
    }

    fun setCustomBackgroundBlurPercent(percent: Int) {
        repo.customBackgroundBlurPercent = percent
        _uiState.update { it.copy(customBackgroundBlurPercent = percent) }
    }

    fun setCustomBackgroundScrimPercent(percent: Int) {
        repo.customBackgroundScrimPercent = percent
        _uiState.update { it.copy(customBackgroundScrimPercent = percent) }
    }

    fun pickBottomBarIcon(context: Context, slot: BottomBarIconSlot, uri: Uri) {
        viewModelScope.launch {
            val path = ImageStorage.saveBottomBarIcon(context, slot, uri)
            if (path != null) {
                val updated = _uiState.value.bottomBarIcons + (slot.key to path)
                repo.bottomBarIcons = updated
                _uiState.update { it.copy(bottomBarIcons = updated) }
            } else {
                Toast.makeText(context, R.string.bottom_bar_icon_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun clearBottomBarIcon(context: Context, slot: BottomBarIconSlot) {
        viewModelScope.launch {
            ImageStorage.clearBottomBarIcon(context, slot)
            val updated = _uiState.value.bottomBarIcons - slot.key
            repo.bottomBarIcons = updated
            _uiState.update { it.copy(bottomBarIcons = updated) }
        }
    }

    fun pickHomeCardImage(context: Context, uri: Uri) {
        viewModelScope.launch {
            val path = ImageStorage.saveHomeCardImage(context, uri)
            if (path != null) {
                deactivateAdaptiveTheme()
                repo.homeCardImagePath = path
                _uiState.update { it.copy(homeCardImagePath = path) }
            } else {
                Toast.makeText(context, R.string.home_card_image_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun clearHomeCardImage() {
        deactivateAdaptiveTheme()
        viewModelScope.launch {
            ImageStorage.clearHomeCardImage(ksuApp)
            repo.homeCardImagePath = ""
            repo.hideHomeCardStatusText = false
            repo.hideHomeCardDecoration = false
            _uiState.update {
                it.copy(
                    homeCardImagePath = "",
                    hideHomeCardStatusText = false,
                    hideHomeCardDecoration = false,
                )
            }
        }
    }

    fun setHideHomeCardStatusText(hidden: Boolean) {
        repo.hideHomeCardStatusText = hidden
        _uiState.update { it.copy(hideHomeCardStatusText = hidden) }
    }

    fun setHideHomeCardDecoration(hidden: Boolean) {
        repo.hideHomeCardDecoration = hidden
        _uiState.update { it.copy(hideHomeCardDecoration = hidden) }
    }

    fun setHomeLayout(layout: HomeLayout) {
        repo.homeLayout = layout.value
        _uiState.update { it.copy(homeLayout = layout) }
    }

    fun setHomeStatusAlignment(alignment: HomeStatusAlignment) {
        repo.homeStatusAlignment = alignment.value
        _uiState.update { it.copy(homeStatusAlignment = alignment) }
    }

    fun setHomeStatusScale(scale: Float) {
        val coerced = HomeStatusStyle.coerceScale(scale)
        repo.homeStatusScale = coerced
        _uiState.update { it.copy(homeStatusScale = coerced) }
    }

    fun setHomePillScale(scale: Float) {
        val coerced = HomeStatusStyle.coercePillScale(scale)
        repo.homePillScale = coerced
        _uiState.update { it.copy(homePillScale = coerced) }
    }

    fun setHomeStatusWidthFraction(fraction: Float) {
        val coerced = HomeStatusStyle.coerceWidth(fraction)
        repo.homeStatusWidthFraction = coerced
        _uiState.update { it.copy(homeStatusWidthFraction = coerced) }
    }

    fun setHomeCardImageStyle(style: HomeCardImageStyle) {
        repo.homeCardImageStyle = style.value
        _uiState.update { it.copy(homeCardImageStyle = style) }
    }

    fun setShowHomeCardImageWithoutBackground(show: Boolean) {
        repo.showHomeCardImageWithoutBackground = show
        _uiState.update { it.copy(showHomeCardImageWithoutBackground = show) }
    }

    fun addHomeCardSticker(context: Context, uri: Uri) {
        viewModelScope.launch {
            if (_uiState.value.homeCardStickers.size >= HomeCardSticker.MAX_COUNT) {
                Toast.makeText(context, R.string.settings_home_card_sticker_limit, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val path = ImageStorage.saveHomeCardSticker(context, uri)
            if (path == null) {
                Toast.makeText(context, R.string.home_card_image_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            // Re-read after the save: another add/remove may have completed while it ran.
            val updated = _uiState.value.homeCardStickers + HomeCardSticker(path)
            if (updated.size > HomeCardSticker.MAX_COUNT) {
                ImageStorage.deleteHomeCardSticker(ksuApp, path)
                Toast.makeText(context, R.string.settings_home_card_sticker_limit, Toast.LENGTH_SHORT).show()
                return@launch
            }
            repo.homeCardStickers = updated
            _uiState.update { it.copy(homeCardStickers = updated) }
        }
    }

    fun removeHomeCardSticker(index: Int) {
        val sticker = _uiState.value.homeCardStickers.getOrNull(index) ?: return
        viewModelScope.launch {
            ImageStorage.deleteHomeCardSticker(ksuApp, sticker.path)
            // Re-read after the delete and remove by path so concurrent edits cannot resurrect it.
            val current = _uiState.value.homeCardStickers
            val updated = current.filterNot { it.path == sticker.path }
            if (updated.size == current.size) return@launch
            repo.homeCardStickers = updated
            _uiState.update { it.copy(homeCardStickers = updated) }
        }
    }

    fun updateHomeCardStickerTransform(index: Int, transform: HomeCardStickerTransform) {
        val current = _uiState.value.homeCardStickers
        if (index !in current.indices) return
        val updated = current.toMutableList().apply {
            this[index] = this[index].copy(transform = transform.coerced())
        }
        repo.homeCardStickers = updated
        _uiState.update { it.copy(homeCardStickers = updated) }
    }

    fun exportImages(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val state = _uiState.value
            val backgroundFile = if (!state.useSystemWallpaper && state.customBackgroundUri.isNotEmpty()) {
                File(state.customBackgroundUri).takeIf { it.isFile }
            } else null
            val cardBackgroundFile = state.homeCardImagePath
                .takeIf { it.isNotEmpty() }
                ?.let { File(it).takeIf { f -> f.isFile } }
            val stickerFiles = state.homeCardStickers
                .map { File(it.path) }
                .filter { it.isFile }
            if (backgroundFile == null && cardBackgroundFile == null && stickerFiles.isEmpty()) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(ksuApp, R.string.theme_export_failed, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            ImageStorage.exportImages(context, uri, backgroundFile, cardBackgroundFile, stickerFiles)
                .onSuccess {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ksuApp, R.string.theme_export_success, Toast.LENGTH_SHORT).show()
                    }
                }
                .onFailure {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ksuApp, R.string.theme_export_failed, Toast.LENGTH_SHORT).show()
                    }
                }
        }
    }

    fun exportCustomBackground(context: Context, uri: Uri) = exportImages(context, uri)

    /** Applies a validated static overlay. Parsing happens in the editor/package boundary. */
    fun applyCustomAppearance(data: AppearanceOverlayData) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { AppearanceOverlayStore.save(repo, data) }
            val saved = AppearanceOverlayStore.data(repo)
            _uiState.update {
                it.copy(
                    customAppearanceJson = repo.customAppearanceJson,
                    customColorsPresent = saved?.colors != null,
                    imageEffectsPresent = saved?.image != null,
                    appearance = AppearanceOverlayStore.load(repo),
                    appearanceData = saved,
                )
            }
        }
    }

    fun resetCustomAppearance() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { AppearanceOverlayStore.clear(repo) }
            _uiState.update {
                it.copy(
                    customAppearanceJson = "",
                    customColorsPresent = false,
                    imageEffectsPresent = false,
                    appearance = null,
                    appearanceData = null,
                )
            }
        }
    }

    /** Re-reads the overlay after it may have changed outside this screen (AI, packages, ...). */
    fun refreshCustomAppearance() {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { AppearanceOverlayStore.data(repo) }
            _uiState.update {
                it.copy(
                    customAppearanceJson = repo.customAppearanceJson,
                    customColorsPresent = saved?.colors != null,
                    imageEffectsPresent = saved?.image != null,
                    appearance = AppearanceOverlayStore.load(repo),
                    appearanceData = saved,
                )
            }
        }
    }

    fun exportTheme(context: Context, uri: Uri, options: ThemePackageOptions) {
        viewModelScope.launch {
            val payload = currentThemePayload(options)
            ThemePackageStorage.export(
                context = context,
                uri = uri,
                data = payload.data,
                backgroundFile = payload.backgroundFile,
                cardBackgroundFile = payload.cardBackgroundFile,
                cardStickerFiles = payload.stickerFiles,
                bottomBarIconFiles = payload.bottomBarIconFiles,
                adaptive = payload.adaptive,
            )
                .onSuccess {
                    Toast.makeText(ksuApp, R.string.theme_export_success, Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    Toast.makeText(ksuApp, R.string.theme_export_failed, Toast.LENGTH_SHORT).show()
                }
        }
    }

    /** Options picked in the export dialog, reused when the upload form builds a preset package. */
    private var pendingThemeUploadOptions: ThemePackageOptions? = null

    fun prepareThemeUpload(options: ThemePackageOptions) {
        pendingThemeUploadOptions = options
    }

    fun clearPendingThemeUploadOptions() {
        pendingThemeUploadOptions = null
    }

    suspend fun createCurrentThemePackage(context: Context): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val options = pendingThemeUploadOptions ?: ThemePackageOptions()
            val payload = currentThemePayload(options, preferDraft = false)
            val file = File(context.cacheDir, "theme_upload_preset.sukisu")
            ThemePackageStorage.exportToFile(
                file = file,
                data = payload.data,
                backgroundFile = payload.backgroundFile,
                cardBackgroundFile = payload.cardBackgroundFile,
                cardStickerFiles = payload.stickerFiles,
                bottomBarIconFiles = payload.bottomBarIconFiles,
                adaptive = payload.adaptive,
            ).getOrThrow()
            file
        }
    }

    fun importTheme(context: Context, uri: Uri) {
        viewModelScope.launch {
            ThemePackageStorage.import(context, uri)
                .onSuccess { imported ->
                    _uiState.update {
                        it.copy(
                            pendingImportTheme = imported,
                            showThemeImportDialog = true,
                        )
                    }
                }
                .onFailure {
                    Toast.makeText(ksuApp, R.string.theme_import_failed, Toast.LENGTH_SHORT).show()
                }
        }
    }

    
    /**
     * Imports a downloaded or picked package.
     *
     * The source file is deleted only after a successful parse: the previous
     * version deleted it in both branches, so a package that failed to parse
     * vanished and the user was left with a bare "导入失败" and no file to retry.
     */
    fun importThemeFile(context: Context, file: File) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { ThemePackageStorage.import(context, Uri.fromFile(file)) }
            val imported = result.getOrNull()
            if (imported == null) {
                val detail = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                Toast.makeText(
                    ksuApp,
                    detail ?: ksuApp.getString(R.string.theme_import_failed),
                    Toast.LENGTH_LONG,
                ).show()
                return@launch
            }
            _uiState.update {
                it.copy(
                    pendingImportTheme = imported,
                    showThemeImportDialog = true,
                )
            }
            runCatching { file.delete() }
        }
    }

    fun dismissImportThemeDialog() {
        val pending = _uiState.value.pendingImportTheme
        pending?.temporaryFiles()?.forEach { path ->
            runCatching { File(path).delete() }
        }
        _uiState.update {
            it.copy(
                pendingImportTheme = null,
                showThemeImportDialog = false,
            )
        }
    }

    fun confirmImportTheme(context: Context, options: ThemePackageOptions) {
        val pending = _uiState.value.pendingImportTheme ?: return
        viewModelScope.launch {
            val rollbackPackage = runCatching {
                withContext(Dispatchers.IO) { createCurrentThemePackage(context).getOrThrow() }
            }.getOrNull()
            // Applying copies every extracted image and rewrites the appearance settings.
            // Keeping it off the main thread avoids an ANR while a large package is promoted.
            val applied = runCatching {
                withContext(Dispatchers.IO) { applyImportedTheme(context, pending, options, clearFirst = true) }
            }
            if (applied.isFailure) {
                AdaptiveThemeStore.clear(repo)
                if (pending.isAdaptive) {
                    withContext(Dispatchers.IO) {
                        runCatching { ImageStorage.clearAdaptiveImages(context) }
                    }
                }
                pending.temporaryFiles().forEach { path ->
                    runCatching { File(path).delete() }
                }
                _uiState.update {
                    it.copy(
                        pendingImportTheme = null,
                        showThemeImportDialog = false,
                        adaptiveThemeActive = false,
                    )
                }
                val rolledBack = rollbackPackage != null && runCatching {
                    withContext(NonCancellable + Dispatchers.IO) {
                        val restored = ThemePackageStorage.import(context, Uri.fromFile(rollbackPackage))
                            .getOrNull() ?: return@withContext false
                        applyImportedTheme(context, restored, ThemePackageOptions())
                    }
                }.isSuccess
                rollbackPackage?.let { file -> runCatching { file.delete() } }
                Toast.makeText(
                    ksuApp,
                    if (rolledBack) R.string.theme_import_failed_restored else R.string.theme_import_failed,
                    Toast.LENGTH_LONG,
                ).show()
                return@launch
            }
            rollbackPackage?.let { file -> runCatching { file.delete() } }
            // A normal import is a permanent choice; it supersedes any running trial.
            ThemeTrialManager.clear(context)
            _uiState.update {
                it.copy(
                    pendingImportTheme = null,
                    showThemeImportDialog = false,
                )
            }
            Toast.makeText(ksuApp, R.string.theme_import_success, Toast.LENGTH_SHORT).show()
        }
    }

    fun startThemeTrial(context: Context, packageFile: File) {
        val appContext = context.applicationContext
        val taskId = context.findActivity()?.taskId
        viewModelScope.launch {
            val result = beginThemeTrial(appContext, packageFile, taskId)
            Toast.makeText(
                ksuApp,
                if (result.isSuccess) R.string.theme_store_trial_started
                else R.string.theme_store_trial_failed,
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private suspend fun beginThemeTrial(
        context: Context,
        packageFile: File,
        taskId: Int?,
    ): Result<Unit> =
        withContext(NonCancellable + Dispatchers.IO) {
            runCatching {
                if (ThemeTrialManager.activeBackup(context) == null) {
                    val backup = createCurrentThemePackage(context).getOrThrow()
                    val target = ThemeTrialManager.backupFile(context)
                    target.parentFile?.mkdirs()
                    backup.copyTo(target, overwrite = true)
                    backup.delete()
                    ThemeTrialManager.markActive(context, target, taskId)
                }
                try {
                    val imported = ThemePackageStorage.import(context, Uri.fromFile(packageFile)).getOrThrow()
                    // Do not switch launcher aliases for a temporary trial; it also avoids
                    // disabling the alias that is currently hosting the task on restore.
                    applyImportedTheme(
                        context,
                        imported,
                        ThemePackageOptions(appIcon = false),
                        clearFirst = true,
                    )
                } catch (error: Exception) {
                    restoreTrialBackup(context)
                    throw error
                }
            }.also {
                runCatching { packageFile.delete() }
            }
        }

    fun restoreThemeTrial(context: Context, taskId: Int? = null) {
        if (!ThemeTrialManager.shouldRestore(context, taskId)) return
        val appContext = context.applicationContext
        viewModelScope.launch {
            withContext(NonCancellable + Dispatchers.IO) {
                restoreTrialBackup(appContext)
            }
        }
    }

    private suspend fun restoreTrialBackup(context: Context): Boolean {
        val backup = ThemeTrialManager.activeBackup(context) ?: return false
        val imported = ThemePackageStorage.import(context, Uri.fromFile(backup)).getOrNull()
            ?: return false
        return runCatching {
            applyImportedTheme(context, imported, ThemePackageOptions())
        }.onSuccess {
            ThemeTrialManager.clear(context)
        }.isSuccess
    }

    private suspend fun resetAppearanceForImport(
        context: Context,
        state: SettingsUiState,
        options: ThemePackageOptions,
        imported: ImportedTheme,
    ): SettingsUiState {
        var updated = state
        if (options.colors) {
            updated = resetImportColors(updated)
        }
        // Packages that carry no background data hide the dialog option, so the previous
        // wallpaper is cleared along with the rest of the old preset; a package with a
        // background only keeps the current one when the user unticked the option.
        val backgroundImageOptionAvailable =
            imported.backgroundPath != null ||
                imported.light?.backgroundPath != null ||
                imported.dark?.backgroundPath != null ||
                (!imported.isAdaptive && imported.data.hasBackground == false)
        if (options.backgroundImage || !backgroundImageOptionAvailable) {
            updated = resetImportBackgroundImage(context, updated)
        }
        if (options.backgroundAppearance) {
            updated = resetImportBackgroundAppearance(context, updated)
        }
        // Packages without card image data leave the import dialog without the option, so the
        // previous image is cleared instead of being carried over the new theme. Keeping it is
        // only possible when the package declares the group and the user unticked it.
        val homeCardImageOptionAvailable =
            imported.cardBackgroundPath != null ||
                imported.light?.cardBackgroundPath != null ||
                imported.dark?.cardBackgroundPath != null ||
                (!imported.isAdaptive && imported.data.hasCardBackground == false)
        if (options.homeCardImage || !homeCardImageOptionAvailable) {
            updated = resetImportHomeCardImage(context, updated)
        }
        // Same rule as the card image: a package without sticker data clears the previous
        // stickers; the package stickers are imported afterward when it has them.
        val stickersOptionAvailable =
            imported.stickerPaths.isNotEmpty() ||
                imported.light?.stickerPaths?.isNotEmpty() == true ||
                imported.dark?.stickerPaths?.isNotEmpty() == true ||
                (!imported.isAdaptive && imported.data.homeCardStickerTransforms != null)
        if (options.stickers || !stickersOptionAvailable) {
            updated = resetImportStickers(context, updated)
        }
        if (options.homeCardDisplay) {
            updated = resetImportHomeCardDisplay(updated)
        }
        if (options.appIcon && updated.appIconId != BuiltinAppIcons.DEFAULT_ID) {
            updated = resetImportAppIcon(context, updated)
        }
        if (options.interfaceSwitches) {
            updated = resetImportInterfaceSwitches(updated)
        }
        // The icon group has no always-on switch in the import dialog, so treat a package that
        // carries no icon data as "no icons": clear the previous custom icons either way, and
        // let the apply step import the package icons when it has them.
        val packageHasBottomBarIcons =
            imported.data.bottomBarIcons != null || imported.bottomBarIconPaths.isNotEmpty()
        if (options.bottomBarIcons || !packageHasBottomBarIcons) {
            updated = resetImportBottomBarIcons(context, updated)
        }
        if (updated != state) {
            // Push only the fields the final apply update below does not republish.
            _uiState.update {
                it.copy(
                    extractColorFromBackground = updated.extractColorFromBackground,
                    isSystemWallpaperBusy = updated.isSystemWallpaperBusy,
                )
            }
        }
        return updated
    }

    private fun resetImportColors(updated: SettingsUiState): SettingsUiState {
        seedGeneration++
        clearPendingSeed()
        deactivateAdaptiveTheme()
        repo.themeMode = 0
        repo.miuixMonet = false
        repo.keyColor = 0
        repo.extractColorFromBackground = false
        repo.colorStyle = PaletteStyle.TonalSpot.name
        repo.colorSpec = ColorSpec.SpecVersion.SPEC_2025.name
        return updated.copy(
            themeMode = 0,
            miuixMonet = false,
            keyColor = 0,
            extractColorFromBackground = false,
            colorStyle = PaletteStyle.TonalSpot.name,
            colorSpec = ColorSpec.SpecVersion.SPEC_2025.name,
            adaptiveThemeActive = false,
        )
    }

    private suspend fun resetImportBackgroundImage(
        context: Context,
        updated: SettingsUiState,
    ): SettingsUiState {
        wallpaperGeneration++
        ImageStorage.clear(context)
        runCatching { ImageStorage.systemWallpaperFile(context).delete() }
        repo.customBackgroundUri = ""
        repo.customBackgroundUpdatedAt = 0L
        repo.useSystemWallpaper = false
        return updated.copy(
            customBackgroundUri = "",
            customBackgroundUpdatedAt = 0L,
            useSystemWallpaper = false,
            systemWallpaperPath = "",
            isSystemWallpaperBusy = false,
        )
    }

    private fun resetImportBackgroundAppearance(
        context: Context,
        updated: SettingsUiState,
    ): SettingsUiState {
        val defaultBlur = ImageStorage.defaultBackgroundBlurPercent(context)
        repo.cardBackgroundAlphaPercent = ImageStorage.DEFAULT_CARD_ALPHA
        repo.customBackgroundBlurPercent = defaultBlur
        repo.customBackgroundScrimPercent = ImageStorage.DEFAULT_BACKGROUND_SCRIM
        return updated.copy(
            cardBackgroundAlphaPercent = ImageStorage.DEFAULT_CARD_ALPHA,
            customBackgroundBlurPercent = defaultBlur,
            customBackgroundScrimPercent = ImageStorage.DEFAULT_BACKGROUND_SCRIM,
        )
    }

    private suspend fun resetImportHomeCardImage(
        context: Context,
        updated: SettingsUiState,
    ): SettingsUiState {
        ImageStorage.clearHomeCardImage(context)
        repo.homeCardImagePath = ""
        return updated.copy(homeCardImagePath = "")
    }

    private suspend fun resetImportStickers(
        context: Context,
        updated: SettingsUiState,
    ): SettingsUiState {
        ImageStorage.clearHomeCardSticker(context)
        repo.homeCardStickers = emptyList()
        return updated.copy(homeCardStickers = emptyList())
    }

    private fun resetImportHomeCardDisplay(updated: SettingsUiState): SettingsUiState {
        repo.hideHomeCardStatusText = false
        repo.hideHomeCardDecoration = false
        repo.homeLayout = HomeLayout.CLASSIC.value
        repo.homeStatusAlignment = HomeStatusAlignment.START.value
        repo.homeStatusScale = HomeStatusStyle.SCALE_DEFAULT
        repo.homePillScale = HomeStatusStyle.PILL_SCALE_DEFAULT
        repo.homeStatusWidthFraction = HomeStatusStyle.WIDTH_DEFAULT
        repo.homeCardImageStyle = HomeCardImageStyle.BANNER.value
        repo.showHomeCardImageWithoutBackground = false
        return updated.copy(
            hideHomeCardStatusText = false,
            hideHomeCardDecoration = false,
            homeLayout = HomeLayout.CLASSIC,
            homeStatusAlignment = HomeStatusAlignment.START,
            homeStatusScale = HomeStatusStyle.SCALE_DEFAULT,
            homePillScale = HomeStatusStyle.PILL_SCALE_DEFAULT,
            homeStatusWidthFraction = HomeStatusStyle.WIDTH_DEFAULT,
            homeCardImageStyle = HomeCardImageStyle.BANNER,
            showHomeCardImageWithoutBackground = false,
        )
    }

    private fun resetImportAppIcon(context: Context, updated: SettingsUiState): SettingsUiState {
        repo.appIconId = BuiltinAppIcons.DEFAULT_ID
        BuiltinAppIcons.apply(
            context = context,
            icon = BuiltinAppIcons.find(BuiltinAppIcons.DEFAULT_ID),
            dynamicColor = repo.appIconDynamicColor,
        )
        return updated.copy(appIconId = BuiltinAppIcons.DEFAULT_ID)
    }

    private fun resetImportInterfaceSwitches(updated: SettingsUiState): SettingsUiState {
        // The import replaces the interface-switch group as a whole: switches the package
        // does not carry fall back to the app defaults instead of surviving from the old
        // preset, and the apply step below restores the package values that are present.
        repo.enableBlur = false
        repo.enableProgressiveBlur = false
        repo.enableFloatingBottomBar = false
        repo.enableFloatingBottomBarBlur = false
        repo.enableNavigationBadge = true
        return updated.copy(
            enableBlur = false,
            enableProgressiveBlur = false,
            enableFloatingBottomBar = false,
            enableFloatingBottomBarBlur = false,
            enableNavigationBadge = true,
        )
    }

    private suspend fun resetImportBottomBarIcons(
        context: Context,
        updated: SettingsUiState,
    ): SettingsUiState {
        ImageStorage.clearBottomBarIcons(context)
        repo.bottomBarIcons = emptyMap()
        return updated.copy(bottomBarIcons = emptyMap())
    }
    /**
     * The values an import is building up, seeded from the state the import started from.
     * Each import step fills in its own group; only [publishedAfterImport] turns them into a
     * new [SettingsUiState].
     */
    private inner class ImportPendingState(startedFrom: SettingsUiState) {
        /** The state the import started from; fields the import does not touch are kept from it. */
        val original: SettingsUiState = startedFrom

        var themeMode = startedFrom.themeMode
        var miuixMonet = startedFrom.miuixMonet
        var keyColor = startedFrom.keyColor
        var colorStyle = startedFrom.colorStyle
        var colorSpec = startedFrom.colorSpec
        var cardAlpha = startedFrom.cardBackgroundAlphaPercent
        var blurPercent = startedFrom.customBackgroundBlurPercent
        var scrimPercent = startedFrom.customBackgroundScrimPercent
        var targetUiMode = startedFrom.uiMode
        var hideHomeCardDecoration = startedFrom.hideHomeCardDecoration
        var hideHomeCardStatusText = startedFrom.hideHomeCardStatusText
        var homeCardStickers = startedFrom.homeCardStickers
        var bottomBarIcons = startedFrom.bottomBarIcons
        var enableBlur = startedFrom.enableBlur
        var enableProgressiveBlur = startedFrom.enableProgressiveBlur
        var pagerMode = startedFrom.pagerInterceptionMode
        var pageScale = startedFrom.pageScale
        var moduleMaxLines = startedFrom.moduleDescriptionMaxLines
        var floatingBottomBar = startedFrom.enableFloatingBottomBar
        var floatingBottomBarBlur = startedFrom.enableFloatingBottomBarBlur
        var navigationBadge = startedFrom.enableNavigationBadge
        var predictiveBack = repo.enablePredictiveBack
        var swipeDismiss = repo.enableSwipeDismiss
        var backgroundUri = startedFrom.customBackgroundUri
        var homeCardImagePath = startedFrom.homeCardImagePath
        var effectiveIconId = startedFrom.appIconId
        var effectiveHomeTitle = startedFrom.customHomeTitle
        var effectiveCustomTexts = startedFrom.customTexts
    }

    /** Orchestrates the import pipeline: parse → validate → write stores → refresh → publish. */
    private suspend fun applyImportedTheme(
        context: Context,
        imported: ImportedTheme,
        options: ThemePackageOptions,
        clearFirst: Boolean = false,
    ) {
        val current = if (clearFirst) {
            resetAppearanceForImport(context, _uiState.value, options, imported)
        } else {
            _uiState.value
        }
        val adaptiveState = if (imported.isAdaptive) {
            withContext(Dispatchers.IO) { buildAdaptiveState(context, imported, options) }
        } else {
            null
        }
        if (adaptiveState != null) {
            AdaptiveThemeStore.save(repo, adaptiveState)
        } else {
            AdaptiveThemeStore.clear(repo)
        }
        // Adaptive packages keep their appearance on the two variants; the legacy sections below
        // are masked so they cannot overwrite what AdaptiveThemeStore applies.
        val data = maskedImportedData(imported)
        val pending = ImportPendingState(current)

        if (options.colors) importColors(pending, data)
        if (options.backgroundAppearance) importBackgroundAppearance(pending, data)
        if (options.homeCardDisplay) importHomeCardDisplay(pending, data)
        if (options.interfaceMode) importInterfaceMode(pending, data)
        if (options.interfaceSwitches) importInterfaceSwitches(pending, data)
        if (options.interactionBehavior) importInteractionBehavior(pending, data)
        if (options.moduleDisplay) importModuleDisplay(pending, data)
        importBackgroundImage(context, pending, data, imported, options)
        importHomeCardImage(context, pending, data, imported, options)
        importStickers(context, pending, data, imported, options)
        importBottomBarIcons(context, pending, data, imported, options)
        if (options.appIcon) importAppIcon(context, pending, data)
        if (options.customTexts) importCustomTexts(pending, data, options)
        if (options.customColors || options.imageEffects) importAppearanceSections(data, options)
        val savedAppearance = AppearanceOverlayStore.data(repo)

        if (adaptiveState != null) applyAdaptiveVariant(context, pending, adaptiveState)

        // Any extracted file that was not promoted above is no longer needed.
        imported.temporaryFiles().forEach { path ->
            runCatching { File(path).delete() }
        }

        val replacingBackground = options.backgroundImage &&
            (imported.backgroundPath != null ||
                data.hasBackground == false ||
                (adaptiveState != null && adaptiveState.light.data.hasBackground != null))

        _uiState.update {
            it.publishedAfterImport(
                pending = pending,
                savedAppearance = savedAppearance,
                adaptiveApplied = adaptiveState != null,
                replacingBackground = replacingBackground,
            )
        }
    }

    /** An adaptive package owns the appearance fields, so the legacy sections must not write them. */
    private fun maskedImportedData(imported: ImportedTheme): ThemePackageData {
        if (!imported.isAdaptive) return imported.data
        return imported.data.copy(
            themeMode = null,
            miuixMonet = null,
            keyColor = null,
            colorStyle = null,
            colorSpec = null,
            cardBackgroundAlphaPercent = null,
            customBackgroundBlurPercent = null,
            customBackgroundScrimPercent = null,
            hasBackground = null,
            hasCardBackground = null,
            hideHomeCardStatusText = null,
            hideHomeCardDecoration = null,
            homeCardStickerTransforms = null,
            homeLayout = null,
            homeStatusAlignment = null,
            homeStatusScale = null,
            homePillScale = null,
            homeStatusWidthFraction = null,
            homeCardImageStyle = null,
            showHomeCardImageWithoutBackground = null,
            uiMode = null,
            enableFloatingBottomBar = null,
            enableFloatingBottomBarBlur = null,
            enableNavigationBadge = null,
            enablePredictiveBack = null,
            enableSwipeDismiss = null,
            enableBlur = null,
            enableProgressiveBlur = null,
            pagerInterceptionMode = null,
            pageScale = null,
            moduleDescriptionMaxLines = null,
            moduleSortEnabledFirst = null,
            moduleSortActionFirst = null,
            moduleSortWebUiFirst = null,
            moduleSortZygiskFirst = null,
            moduleSortMetamoduleFirst = null,
            moduleSortNameOrder = null,
            moduleSortManual = null,
        )
    }

    private fun importColors(pending: ImportPendingState, data: ThemePackageData) {
        val current = pending.original
        pending.themeMode = data.themeMode?.takeIf { it in 0..6 } ?: current.themeMode
        pending.miuixMonet = data.miuixMonet ?: current.miuixMonet
        pending.keyColor = data.keyColor ?: current.keyColor
        pending.colorStyle = data.colorStyle
            ?.takeIf { name -> runCatching { PaletteStyle.valueOf(name) }.isSuccess }
            ?: current.colorStyle
        pending.colorSpec = data.colorSpec
            ?.takeIf { name -> runCatching { ColorSpec.SpecVersion.valueOf(name) }.isSuccess }
            ?: current.colorSpec

        repo.themeMode = pending.themeMode
        repo.miuixMonet = pending.miuixMonet
        repo.keyColor = pending.keyColor
        repo.colorStyle = pending.colorStyle
        repo.colorSpec = pending.colorSpec
    }

    private fun importBackgroundAppearance(pending: ImportPendingState, data: ThemePackageData) {
        val current = pending.original
        pending.cardAlpha = (data.cardBackgroundAlphaPercent ?: current.cardBackgroundAlphaPercent)
            .coerceIn(ImageStorage.CARD_ALPHA_MIN, ImageStorage.CARD_ALPHA_MAX)
        pending.blurPercent = (data.customBackgroundBlurPercent ?: current.customBackgroundBlurPercent)
            .coerceIn(ImageStorage.BACKGROUND_BLUR_PERCENT_MIN, ImageStorage.BACKGROUND_BLUR_PERCENT_MAX)
        pending.scrimPercent = (data.customBackgroundScrimPercent ?: current.customBackgroundScrimPercent)
            .coerceIn(ImageStorage.BACKGROUND_SCRIM_MIN, ImageStorage.BACKGROUND_SCRIM_MAX)

        repo.cardBackgroundAlphaPercent = pending.cardAlpha
        repo.customBackgroundBlurPercent = pending.blurPercent
        repo.customBackgroundScrimPercent = pending.scrimPercent
    }

    private fun importHomeCardDisplay(pending: ImportPendingState, data: ThemePackageData) {
        data.hideHomeCardDecoration?.let {
            repo.hideHomeCardDecoration = it
            pending.hideHomeCardDecoration = it
        }
        data.hideHomeCardStatusText?.let {
            repo.hideHomeCardStatusText = it
            pending.hideHomeCardStatusText = it
        }
        data.homeLayout?.let { repo.homeLayout = HomeLayout.fromValue(it).value }
        data.homeStatusAlignment?.let {
            repo.homeStatusAlignment = HomeStatusAlignment.fromValue(it).value
        }
        data.homeStatusScale?.let {
            repo.homeStatusScale = HomeStatusStyle.coerceScale(it)
        }
        data.homePillScale?.let {
            repo.homePillScale = HomeStatusStyle.coercePillScale(it)
        }
        data.homeStatusWidthFraction?.let {
            repo.homeStatusWidthFraction = HomeStatusStyle.coerceWidth(it)
        }
        data.homeCardImageStyle?.let {
            repo.homeCardImageStyle = HomeCardImageStyle.fromValue(it).value
        }
        data.showHomeCardImageWithoutBackground?.let {
            repo.showHomeCardImageWithoutBackground = it
        }
    }

    private fun importInterfaceMode(pending: ImportPendingState, data: ThemePackageData) {
        pending.targetUiMode = data.uiMode?.takeIf { it == "miuix" || it == "material" }
            ?: pending.original.uiMode
        repo.uiMode = pending.targetUiMode
    }

    private fun importInterfaceSwitches(pending: ImportPendingState, data: ThemePackageData) {
        val current = pending.original
        data.enableBlur?.let {
            repo.enableBlur = it
            pending.enableBlur = it
        }
        data.enableProgressiveBlur?.let {
            repo.enableProgressiveBlur = it
            pending.enableProgressiveBlur = it
        }
        pending.floatingBottomBar = data.enableFloatingBottomBar ?: current.enableFloatingBottomBar
        pending.floatingBottomBarBlur =
            data.enableFloatingBottomBarBlur ?: current.enableFloatingBottomBarBlur
        pending.navigationBadge = data.enableNavigationBadge ?: current.enableNavigationBadge
        repo.enableFloatingBottomBar = pending.floatingBottomBar
        repo.enableFloatingBottomBarBlur = pending.floatingBottomBarBlur
        repo.enableNavigationBadge = pending.navigationBadge
    }

    private fun importInteractionBehavior(pending: ImportPendingState, data: ThemePackageData) {
        pending.predictiveBack = data.enablePredictiveBack ?: repo.enablePredictiveBack
        pending.swipeDismiss = data.enableSwipeDismiss ?: repo.enableSwipeDismiss
        repo.enablePredictiveBack = pending.predictiveBack
        repo.enableSwipeDismiss = pending.swipeDismiss

        data.pagerInterceptionMode?.let { mode ->
            val coerced = mode.coerceIn(0, 2)
            repo.pagerInterceptionMode = coerced
            pending.pagerMode = coerced
        }
        data.pageScale?.let { scale ->
            val coerced = scale.coerceIn(0.8f, 1.1f)
            repo.pageScale = coerced
            pending.pageScale = coerced
        }
    }

    private fun importModuleDisplay(pending: ImportPendingState, data: ThemePackageData) {
        data.moduleSortEnabledFirst?.let { repo.moduleSortEnabledFirst = it }
        data.moduleSortActionFirst?.let { repo.moduleSortActionFirst = it }
        data.moduleSortWebUiFirst?.let { repo.moduleSortWebUiFirst = it }
        data.moduleSortZygiskFirst?.let { repo.moduleSortZygiskFirst = it }
        data.moduleSortMetamoduleFirst?.let { repo.moduleSortMetamoduleFirst = it }
        data.moduleSortNameOrder?.let { order ->
            if (runCatching { ModuleNameSort.valueOf(order) }.isSuccess) {
                repo.moduleSortNameOrder = order
            }
        }
        data.moduleSortManual?.let { repo.moduleSortManual = it }
        data.moduleDescriptionMaxLines?.let { lines ->
            val coerced = lines.coerceIn(1, 5)
            repo.moduleDescriptionMaxLines = coerced
            pending.moduleMaxLines = coerced
        }
    }

    private suspend fun importBackgroundImage(
        context: Context,
        pending: ImportPendingState,
        data: ThemePackageData,
        imported: ImportedTheme,
        options: ThemePackageOptions,
    ) {
        if (options.backgroundImage) {
            if (imported.backgroundPath != null) {
                pending.backgroundUri = ImageStorage.replace(context, File(imported.backgroundPath)) ?: ""
                repo.customBackgroundUri = pending.backgroundUri
                repo.useSystemWallpaper = false
                repo.customBackgroundUpdatedAt = System.currentTimeMillis()
            } else if (data.hasBackground == false) {
                // The package explicitly has no background, so restore the absence too.
                ImageStorage.clear(context)
                pending.backgroundUri = ""
                repo.customBackgroundUri = ""
                repo.useSystemWallpaper = false
                repo.customBackgroundUpdatedAt = System.currentTimeMillis()
            }
        } else if (imported.backgroundPath != null) {
            runCatching { File(imported.backgroundPath).delete() }
        }
    }

    private suspend fun importHomeCardImage(
        context: Context,
        pending: ImportPendingState,
        data: ThemePackageData,
        imported: ImportedTheme,
        options: ThemePackageOptions,
    ) {
        if (options.homeCardImage) {
            if (imported.cardBackgroundPath != null) {
                val cardPath = ImageStorage.replaceHomeCardImage(
                    context,
                    File(imported.cardBackgroundPath),
                ) ?: ""
                repo.homeCardImagePath = cardPath
                pending.homeCardImagePath = cardPath
            } else if (data.hasCardBackground == false) {
                ImageStorage.clearHomeCardImage(context)
                repo.homeCardImagePath = ""
                pending.homeCardImagePath = ""
            }
        } else if (imported.cardBackgroundPath != null) {
            runCatching { File(imported.cardBackgroundPath).delete() }
        }
    }

    private suspend fun importStickers(
        context: Context,
        pending: ImportPendingState,
        data: ThemePackageData,
        imported: ImportedTheme,
        options: ThemePackageOptions,
    ) {
        if (options.stickers) {
            if (imported.stickerPaths.isNotEmpty()) {
                val transforms = data.homeCardStickerTransforms.orEmpty()
                val importedStickers = imported.stickerPaths.mapIndexedNotNull { index, path ->
                    val saved = ImageStorage.importHomeCardSticker(context, File(path))
                        ?: return@mapIndexedNotNull null
                    HomeCardSticker(
                        path = saved,
                        transform = transforms.getOrNull(index)?.coerced()
                            ?: HomeCardStickerTransform(),
                    )
                }.take(HomeCardSticker.MAX_COUNT)
                if (importedStickers.isNotEmpty()) {
                    pending.original.homeCardStickers.forEach {
                        ImageStorage.deleteHomeCardSticker(ksuApp, it.path)
                    }
                    repo.homeCardStickers = importedStickers
                    pending.homeCardStickers = importedStickers
                }
            } else if (data.homeCardStickerTransforms != null) {
                // A v2 package with an empty list explicitly clears the existing stickers.
                pending.original.homeCardStickers.forEach {
                    ImageStorage.deleteHomeCardSticker(ksuApp, it.path)
                }
                repo.homeCardStickers = emptyList()
                pending.homeCardStickers = emptyList()
            }
        } else {
            imported.stickerPaths.forEach { runCatching { File(it).delete() } }
        }
    }

    private suspend fun importBottomBarIcons(
        context: Context,
        pending: ImportPendingState,
        data: ThemePackageData,
        imported: ImportedTheme,
        options: ThemePackageOptions,
    ) {
        if (options.bottomBarIcons) {
            // The field doubles as the "this package owns the icons" marker: an empty list
            // explicitly clears the current icons, a missing field leaves them untouched.
            if (data.bottomBarIcons != null) {
                ImageStorage.clearBottomBarIcons(context)
                pending.bottomBarIcons = imported.bottomBarIconPaths.mapNotNull { (slotKey, path) ->
                    val slot = BottomBarIconSlot.fromKey(slotKey) ?: return@mapNotNull null
                    ImageStorage.importBottomBarIcon(context, slot, File(path))
                        ?.let { slotKey to it }
                }.toMap()
                repo.bottomBarIcons = pending.bottomBarIcons
            }
        } else {
            imported.bottomBarIconPaths.values.forEach { runCatching { File(it).delete() } }
        }
    }

    private fun importAppIcon(context: Context, pending: ImportPendingState, data: ThemePackageData) {
        val builtinIconIds = setOf(
            BuiltinAppIcons.DEFAULT_ID,
            BuiltinAppIcons.KERNELSU_ID,
            BuiltinAppIcons.LOGO_ID,
            BuiltinAppIcons.ZAKO_ID,
        )
        val targetIconId = data.appIconId?.takeIf { it in builtinIconIds }
        if (targetIconId != null) {
            repo.appIconId = targetIconId
            val icon = BuiltinAppIcons.find(targetIconId)
            BuiltinAppIcons.apply(
                context = context,
                icon = icon,
                dynamicColor = repo.appIconDynamicColor,
            )
            pending.effectiveIconId = targetIconId
        }
    }

    private fun importCustomTexts(
        pending: ImportPendingState,
        data: ThemePackageData,
        options: ThemePackageOptions,
    ) {
        val selectedGroups = options.customTextGroups
        // Only the selected categories are replaced; the others keep their current text.
        val textsMap = pending.original.customTexts.toMutableMap()
        textsMap.keys.toList().forEach { key ->
            val group = CustomTextKey.fromKey(key)?.group
            if (group != null && group in selectedGroups) textsMap.remove(key)
        }
        (data.customTexts ?: emptyMap()).forEach { (key, value) ->
            val group = CustomTextKey.fromKey(key)?.group
            if (group != null && group in selectedGroups && value.isNotBlank()) {
                textsMap[key] = value
            }
        }
        if (CustomTextGroup.HOME in selectedGroups) {
            val homeTitle = data.customHomeTitle
                ?: textsMap[CustomTextKey.HOME_TITLE.key]
            if (!homeTitle.isNullOrBlank()) {
                textsMap[CustomTextKey.HOME_TITLE.key] = homeTitle
                repo.customHomeTitle = homeTitle
                pending.effectiveHomeTitle = homeTitle
            } else {
                repo.customHomeTitle = ""
                pending.effectiveHomeTitle = ""
            }
        }
        repo.customTexts = textsMap
        pending.effectiveCustomTexts = textsMap
    }

    private fun importAppearanceSections(data: ThemePackageData, options: ThemePackageOptions) {
        // Selected sections are replaced as a whole; unselected sections keep the user's
        // current overlay. A package without the selected section clears it, matching the
        // "clear first, then overwrite" behavior of the other groups.
        val merged = AppearanceOverlayStore.merge(
            current = AppearanceOverlayStore.data(repo),
            incoming = data.appearance,
            applyColors = options.customColors,
            applyImageEffects = options.imageEffects,
        )
        if (merged == null) {
            AppearanceOverlayStore.clear(repo)
        } else {
            AppearanceOverlayStore.save(repo, merged)
        }
    }

    private fun applyAdaptiveVariant(
        context: Context,
        pending: ImportPendingState,
        adaptiveState: AdaptiveThemeState,
    ) {
        val dark = isEffectiveDarkMode(context)
        AdaptiveThemeStore.apply(repo, adaptiveState.variant(dark))
        repo.adaptiveAppliedMode = if (dark) 1 else 0
        // The legacy sections above only touched non-appearance fields; mirror the applied
        // variant back into the local state so the final update cannot publish stale values.
        pending.themeMode = repo.themeMode
        pending.miuixMonet = repo.miuixMonet
        pending.keyColor = repo.keyColor
        pending.colorStyle = repo.colorStyle
        pending.colorSpec = repo.colorSpec
        pending.cardAlpha = repo.cardBackgroundAlphaPercent
        pending.blurPercent = repo.customBackgroundBlurPercent
        pending.scrimPercent = repo.customBackgroundScrimPercent
        pending.targetUiMode = repo.uiMode
        pending.hideHomeCardDecoration = repo.hideHomeCardDecoration
        pending.hideHomeCardStatusText = repo.hideHomeCardStatusText
        pending.homeCardStickers = repo.homeCardStickers
        pending.bottomBarIcons = repo.bottomBarIcons
        pending.backgroundUri = repo.customBackgroundUri
        pending.homeCardImagePath = repo.homeCardImagePath
        pending.floatingBottomBar = repo.enableFloatingBottomBar
        pending.floatingBottomBarBlur = repo.enableFloatingBottomBarBlur
        pending.navigationBadge = repo.enableNavigationBadge
        pending.predictiveBack = repo.enablePredictiveBack
        pending.swipeDismiss = repo.enableSwipeDismiss
        pending.enableBlur = repo.enableBlur
        pending.enableProgressiveBlur = repo.enableProgressiveBlur
        pending.pagerMode = repo.pagerInterceptionMode
        pending.pageScale = repo.pageScale
        pending.moduleMaxLines = repo.moduleDescriptionMaxLines
    }

    /** Publishes the import result as one state update, so observers never see a half import. */
    private fun SettingsUiState.publishedAfterImport(
        pending: ImportPendingState,
        savedAppearance: AppearanceOverlayData?,
        adaptiveApplied: Boolean,
        replacingBackground: Boolean,
    ): SettingsUiState {
        val current = pending.original
        return copy(
            uiMode = pending.targetUiMode,
            appIconId = pending.effectiveIconId,
            customHomeTitle = pending.effectiveHomeTitle,
            customTexts = pending.effectiveCustomTexts,
            themeMode = pending.themeMode,
            miuixMonet = pending.miuixMonet,
            keyColor = pending.keyColor,
            colorStyle = pending.colorStyle,
            colorSpec = pending.colorSpec,
            cardBackgroundAlphaPercent = pending.cardAlpha,
            customBackgroundBlurPercent = pending.blurPercent,
            customBackgroundScrimPercent = pending.scrimPercent,
            customBackgroundUri = pending.backgroundUri,
            customBackgroundUpdatedAt = repo.customBackgroundUpdatedAt,
            homeCardImagePath = pending.homeCardImagePath,
            hideHomeCardStatusText = pending.hideHomeCardStatusText,
            hideHomeCardDecoration = pending.hideHomeCardDecoration,
            homeCardStickers = pending.homeCardStickers,
            bottomBarIcons = pending.bottomBarIcons,
            homeLayout = HomeLayout.fromValue(repo.homeLayout),
            homeStatusAlignment = HomeStatusAlignment.fromValue(repo.homeStatusAlignment),
            homeStatusScale = HomeStatusStyle.coerceScale(repo.homeStatusScale),
            homePillScale = HomeStatusStyle.coercePillScale(repo.homePillScale),
            homeStatusWidthFraction = HomeStatusStyle.coerceWidth(repo.homeStatusWidthFraction),
            homeCardImageStyle = HomeCardImageStyle.fromValue(repo.homeCardImageStyle),
            showHomeCardImageWithoutBackground = repo.showHomeCardImageWithoutBackground,
            customAppearanceJson = repo.customAppearanceJson,
            customColorsPresent = savedAppearance?.colors != null,
            imageEffectsPresent = savedAppearance?.image != null,
            appearance = AppearanceOverlayStore.load(repo),
            appearanceData = savedAppearance,
            adaptiveThemeActive = adaptiveApplied,
            useSystemWallpaper = !replacingBackground && current.useSystemWallpaper,
            systemWallpaperPath = if (replacingBackground) "" else current.systemWallpaperPath,
            enableFloatingBottomBar = pending.floatingBottomBar,
            enableFloatingBottomBarBlur = pending.floatingBottomBarBlur,
            enableNavigationBadge = pending.navigationBadge,
            enablePredictiveBack = pending.predictiveBack,
            enableSwipeDismiss = pending.swipeDismiss,
            enableBlur = pending.enableBlur,
            enableProgressiveBlur = pending.enableProgressiveBlur,
            pagerInterceptionMode = pending.pagerMode,
            pageScale = pending.pageScale,
            moduleDescriptionMaxLines = pending.moduleMaxLines,
        )
    }
    
    private suspend fun buildAdaptiveState(
        context: Context,
        imported: ImportedTheme,
        options: ThemePackageOptions,
    ): AdaptiveThemeState {
        val light = imported.light ?: error("Light variant is missing")
        val dark = imported.dark ?: error("Dark variant is missing")
        return AdaptiveThemeState(
            light = buildVariantState(context, light, dark = false, options = options),
            dark = buildVariantState(context, dark, dark = true, options = options),
        )
    }

    private suspend fun buildVariantState(
        context: Context,
        variant: ImportedThemeVariant,
        dark: Boolean,
        options: ThemePackageOptions,
    ): AdaptiveThemeVariantState {
        val backgroundPath = saveVariantBackground(context, variant, dark, options)
        val cardBackgroundPath = saveVariantCardBackground(context, variant, dark, options)
        val stickers = saveVariantStickers(context, variant, dark, options)
        val stickerData = when {
            !options.stickers -> null
            variant.data.homeCardStickerTransforms != null || variant.stickerPaths.isNotEmpty() ->
                stickers.map { it.transform }
            else -> null
        }
        return AdaptiveThemeVariantState(
            data = variant.data
                .maskedAppearanceSections(options, stickerData)
                .maskedInterfaceSections(options),
            backgroundPath = backgroundPath,
            cardBackgroundPath = cardBackgroundPath,
            stickers = stickers,
        )
    }

    /** Promotes the variant background, or clears it when the package has none. */
    private suspend fun saveVariantBackground(
        context: Context,
        variant: ImportedThemeVariant,
        dark: Boolean,
        options: ThemePackageOptions,
    ): String {
        if (!options.backgroundImage) return ""
        if (variant.backgroundPath != null) {
            return requireNotNull(
                ImageStorage.replaceAdaptiveBackground(
                    context,
                    File(variant.backgroundPath),
                    dark,
                ),
            ) { "Failed to save adaptive background" }
        }
        ImageStorage.clearAdaptiveBackground(context, dark)
        return ""
    }

    /** Promotes the variant card image, or clears it when the package has none. */
    private suspend fun saveVariantCardBackground(
        context: Context,
        variant: ImportedThemeVariant,
        dark: Boolean,
        options: ThemePackageOptions,
    ): String {
        if (!options.homeCardImage) return ""
        if (variant.cardBackgroundPath != null) {
            return requireNotNull(
                ImageStorage.replaceAdaptiveHomeCardImage(
                    context,
                    File(variant.cardBackgroundPath),
                    dark,
                ),
            ) { "Failed to save adaptive card background" }
        }
        ImageStorage.clearAdaptiveHomeCardImage(context, dark)
        return ""
    }

    /** Replaces the variant's stickers; the slot order decides which transform each one keeps. */
    private suspend fun saveVariantStickers(
        context: Context,
        variant: ImportedThemeVariant,
        dark: Boolean,
        options: ThemePackageOptions,
    ): List<HomeCardSticker> {
        if (!options.stickers) return emptyList()
        ImageStorage.clearAdaptiveHomeCardStickers(context, dark)
        if (variant.stickerPaths.isEmpty()) return emptyList()
        return variant.stickerPaths.mapIndexedNotNull { index, path ->
            val saved = ImageStorage.importAdaptiveHomeCardSticker(
                context,
                File(path),
                dark,
                index,
            ) ?: return@mapIndexedNotNull null
            HomeCardSticker(
                path = saved,
                transform = variant.data.homeCardStickerTransforms?.getOrNull(index)?.coerced()
                    ?: HomeCardStickerTransform(),
            )
        }.take(HomeCardSticker.MAX_COUNT)
    }

    /** Masks the sections the package did not claim, so unselected groups stay untouched. */
    private fun ThemeVariantData.maskedAppearanceSections(
        options: ThemePackageOptions,
        stickerData: List<HomeCardStickerTransform>?,
    ): ThemeVariantData {
        return copy(
            // A missing mode still binds to the system switch; only the monet flavour is kept.
            themeMode = if (options.colors) themeMode ?: 0 else null,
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
            hasBackground = if (options.backgroundImage) hasBackground else null,
            hasCardBackground = if (options.homeCardImage) {
                hasCardBackground
            } else {
                null
            },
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
            homeCardImageStyle = if (options.homeCardDisplay) {
                homeCardImageStyle
            } else {
                null
            },
            showHomeCardImageWithoutBackground = if (options.homeCardDisplay) {
                showHomeCardImageWithoutBackground
            } else {
                null
            },
            homeCardStickerTransforms = stickerData,
            uiMode = if (options.interfaceMode) uiMode else null,
        )
    }

    /** Masks the interface, interaction and module sections the package did not claim. */
    private fun ThemeVariantData.maskedInterfaceSections(
        options: ThemePackageOptions,
    ): ThemeVariantData {
        return copy(
            enableBlur = if (options.interfaceSwitches) enableBlur else null,
            enableProgressiveBlur = if (options.interfaceSwitches) {
                enableProgressiveBlur
            } else {
                null
            },
            enableFloatingBottomBar = if (options.interfaceSwitches) {
                enableFloatingBottomBar
            } else {
                null
            },
            enableFloatingBottomBarBlur = if (options.interfaceSwitches) {
                enableFloatingBottomBarBlur
            } else {
                null
            },
            enableNavigationBadge = if (options.interfaceSwitches) {
                enableNavigationBadge
            } else {
                null
            },
            enablePredictiveBack = if (options.interactionBehavior) {
                enablePredictiveBack
            } else {
                null
            },
            enableSwipeDismiss = if (options.interactionBehavior) {
                enableSwipeDismiss
            } else {
                null
            },
            pagerInterceptionMode = if (options.interactionBehavior) {
                pagerInterceptionMode
            } else {
                null
            },
            pageScale = if (options.interactionBehavior) pageScale else null,
            moduleDescriptionMaxLines = if (options.moduleDisplay) {
                moduleDescriptionMaxLines
            } else {
                null
            },
        )
    }

    private fun isSystemDarkMode(context: Context): Boolean =
        context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun isEffectiveDarkMode(context: Context): Boolean {
        val mode = ColorMode.fromValue(repo.themeMode)
        return mode.isDark || (mode.isSystem && isSystemDarkMode(context))
    }

    private fun deactivateAdaptiveTheme() {
        if (!AdaptiveThemeStore.isActive(repo)) return
        AdaptiveThemeStore.clear(repo)
        _uiState.update { it.copy(adaptiveThemeActive = false) }
    }

    fun refreshAdaptiveAppearance() {
        viewModelScope.launch {
            AdaptiveThemeStore.sync(repo, isEffectiveDarkMode(ksuApp))
            val systemWallpaperPath = ImageStorage.systemWallpaperFile(ksuApp)
                .takeIf { it.isFile }?.absolutePath.orEmpty()
            _uiState.update {
                it.copy(
                    themeMode = repo.themeMode,
                    miuixMonet = repo.miuixMonet,
                    keyColor = repo.keyColor,
                    colorStyle = repo.colorStyle,
                    colorSpec = repo.colorSpec,
                    customBackgroundUri = repo.customBackgroundUri,
                    customBackgroundUpdatedAt = repo.customBackgroundUpdatedAt,
                    useSystemWallpaper = repo.useSystemWallpaper && systemWallpaperPath.isNotEmpty(),
                    systemWallpaperPath = systemWallpaperPath,
                    cardBackgroundAlphaPercent = repo.cardBackgroundAlphaPercent,
                    customBackgroundBlurPercent = repo.customBackgroundBlurPercent,
                    customBackgroundScrimPercent = repo.customBackgroundScrimPercent,
                    homeCardImagePath = repo.homeCardImagePath,
                    hideHomeCardStatusText = repo.hideHomeCardStatusText,
                    hideHomeCardDecoration = repo.hideHomeCardDecoration,
                    homeCardStickers = repo.homeCardStickers,
                    enableFloatingBottomBar = repo.enableFloatingBottomBar,
                    enableFloatingBottomBarBlur = repo.enableFloatingBottomBarBlur,
                    enableNavigationBadge = repo.enableNavigationBadge,
                    enablePredictiveBack = repo.enablePredictiveBack,
                    enableSwipeDismiss = repo.enableSwipeDismiss,
                    uiMode = repo.uiMode,
                    adaptiveThemeActive = AdaptiveThemeStore.isActive(repo),
                    adaptiveDraftLightCaptured = AdaptiveThemeStore.loadDraft(repo)?.light != null,
                    adaptiveDraftDarkCaptured = AdaptiveThemeStore.loadDraft(repo)?.dark != null,
                    adaptiveDraftComplete = AdaptiveThemeStore.loadDraft(repo)?.complete == true,
                    adaptiveDraftRevision = it.adaptiveDraftRevision + 1,
                )
            }
        }
    }

    fun captureAdaptiveDraft(context: Context, dark: Boolean) {
        viewModelScope.launch {
            val variant = withContext(Dispatchers.IO) { buildDraftVariant(context, dark) }
            if (variant == null) {
                Toast.makeText(ksuApp, R.string.theme_adaptive_capture_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val current = AdaptiveThemeStore.loadDraft(repo) ?: AdaptiveThemeDraft()
            val updated = if (dark) current.copy(dark = variant) else current.copy(light = variant)
            AdaptiveThemeStore.saveDraft(repo, updated)
            // The previously archived package no longer matches the edited draft.
            publishDraftFlags(updated)
            Toast.makeText(
                ksuApp,
                ksuApp.getString(
                    R.string.theme_adaptive_capture_success,
                    ksuApp.getString(
                        if (dark) R.string.theme_adaptive_draft_dark
                        else R.string.theme_adaptive_draft_light,
                    ),
                ),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun clearAdaptiveDraft(context: Context) {
        viewModelScope.launch {
            AdaptiveThemeStore.clearDraft(repo)
            withContext(Dispatchers.IO) {
                ImageStorage.clearAdaptiveBackground(context, dark = false, draft = true)
                ImageStorage.clearAdaptiveBackground(context, dark = true, draft = true)
                ImageStorage.clearAdaptiveHomeCardImage(context, dark = false, draft = true)
                ImageStorage.clearAdaptiveHomeCardImage(context, dark = true, draft = true)
                ImageStorage.clearAdaptiveHomeCardStickers(context, dark = false, draft = true)
                ImageStorage.clearAdaptiveHomeCardStickers(context, dark = true, draft = true)
            }
            publishDraftFlags(null)
            Toast.makeText(ksuApp, R.string.theme_adaptive_draft_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    fun applyAdaptiveDraft(context: Context) {
        viewModelScope.launch {
            val draft = AdaptiveThemeStore.loadDraft(repo)
            if (draft?.complete != true) {
                Toast.makeText(ksuApp, R.string.theme_adaptive_draft_incomplete, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val light = withContext(Dispatchers.IO) {
                promoteDraftVariant(context, draft.light, dark = false)
            }
            val darkVariant = withContext(Dispatchers.IO) {
                promoteDraftVariant(context, draft.dark, dark = true)
            }
            if (light == null || darkVariant == null) {
                Toast.makeText(ksuApp, R.string.theme_adaptive_capture_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val state = AdaptiveThemeState(light = light, dark = darkVariant)
            AdaptiveThemeStore.save(repo, state)
            val dark = isEffectiveDarkMode(context)
            AdaptiveThemeStore.apply(repo, state.variant(dark))
            repo.adaptiveAppliedMode = if (dark) 1 else 0
            refreshAdaptiveAppearance()
            Toast.makeText(ksuApp, R.string.theme_adaptive_applied, Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun promoteDraftVariant(
        context: Context,
        variant: AdaptiveThemeVariantState?,
        dark: Boolean,
    ): AdaptiveThemeVariantState? = withContext(Dispatchers.IO) {
        if (variant == null) return@withContext null
        runCatching {
            val backgroundSource = variant.backgroundPath
                .takeIf { it.isNotBlank() }
                ?.let { File(it).takeIf { file -> file.isFile } }
            check(variant.data.hasBackground != true || backgroundSource != null) {
                "Draft background is missing"
            }
            val backgroundPath = backgroundSource
                ?.let { ImageStorage.stageFile(context, it) }
                ?.let { staged -> ImageStorage.replaceAdaptiveBackground(context, File(staged), dark) }
                ?: run {
                    ImageStorage.clearAdaptiveBackground(context, dark)
                    ""
                }
            val cardSource = variant.cardBackgroundPath
                .takeIf { it.isNotBlank() }
                ?.let { File(it).takeIf { file -> file.isFile } }
            check(variant.data.hasCardBackground != true || cardSource != null) {
                "Draft card background is missing"
            }
            val cardPath = cardSource
                ?.let { ImageStorage.stageFile(context, it) }
                ?.let { staged -> ImageStorage.replaceAdaptiveHomeCardImage(context, File(staged), dark) }
                ?: run {
                    ImageStorage.clearAdaptiveHomeCardImage(context, dark)
                    ""
                }
            ImageStorage.clearAdaptiveHomeCardStickers(context, dark)
            val stickers = variant.stickers.mapIndexedNotNull { index, sticker ->
                val staged = ImageStorage.stageFile(context, File(sticker.path))
                    ?: return@mapIndexedNotNull null
                ImageStorage.importAdaptiveHomeCardSticker(
                    context,
                    File(staged),
                    dark,
                    index,
                )?.let { path -> HomeCardSticker(path = path, transform = sticker.transform) }
            }
            AdaptiveThemeVariantState(
                data = variant.data.copy(
                    hasBackground = backgroundPath.isNotEmpty(),
                    hasCardBackground = cardPath.isNotEmpty(),
                    homeCardStickerTransforms = stickers.map { it.transform },
                ),
                backgroundPath = backgroundPath,
                cardBackgroundPath = cardPath,
                stickers = stickers,
            )
        }.getOrNull()
    }

    fun hasAdaptiveThemeForUpload(): Boolean =
        AdaptiveThemeStore.loadDraft(repo)?.complete == true ||
            AdaptiveThemeStore.isActive(repo)

    fun loadAdaptiveDraft(): AdaptiveThemeDraft? = AdaptiveThemeStore.loadDraft(repo)

    suspend fun createAdaptiveThemePackage(context: Context): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = currentThemePayload(ThemePackageOptions(), preferDraft = true)
                requireNotNull(payload.adaptive) { "No adaptive theme available" }
                val file = File(
                    context.cacheDir,
                    "theme_upload_adaptive_${System.currentTimeMillis()}.sukisu",
                )
                ThemePackageStorage.exportToFile(
                    file = file,
                    data = payload.data,
                    backgroundFile = payload.backgroundFile,
                    cardBackgroundFile = payload.cardBackgroundFile,
                    cardStickerFiles = payload.stickerFiles,
                    bottomBarIconFiles = payload.bottomBarIconFiles,
                    adaptive = payload.adaptive,
                ).getOrThrow()
                file
            }
        }

    private fun publishDraftFlags(draft: AdaptiveThemeDraft?) {
        _uiState.update {
            it.copy(
                adaptiveDraftLightCaptured = draft?.light != null,
                adaptiveDraftDarkCaptured = draft?.dark != null,
                adaptiveDraftComplete = draft?.complete == true,
                adaptiveDraftRevision = it.adaptiveDraftRevision + 1,
            )
        }
    }

    private suspend fun buildDraftVariant(
        context: Context,
        dark: Boolean,
    ): AdaptiveThemeVariantState? = withContext(Dispatchers.IO) {
        runCatching {
            // Read from the repository rather than the UI projection: the builder can be opened
            // and used before the appearance state has finished loading.
            val backgroundSource = when {
                repo.useSystemWallpaper ->
                    ImageStorage.systemWallpaperFile(context).takeIf { it.isFile }

                repo.customBackgroundUri.isNotBlank() ->
                    File(repo.customBackgroundUri).takeIf { it.isFile }

                else -> null
            }
            val backgroundPath = if (backgroundSource != null) {
                val staged = ImageStorage.stageFile(context, backgroundSource)
                    ?: error("Could not stage the background")
                ImageStorage.replaceAdaptiveBackground(
                    context,
                    File(staged),
                    dark,
                    draft = true,
                ) ?: error("Could not save the background")
            } else {
                ImageStorage.clearAdaptiveBackground(context, dark, draft = true)
                ""
            }

            val cardSource = repo.homeCardImagePath
                .takeIf { it.isNotBlank() }
                ?.let { File(it).takeIf { file -> file.isFile } }
            val cardPath = if (cardSource != null) {
                val staged = ImageStorage.stageFile(context, cardSource)
                    ?: error("Could not stage the card image")
                ImageStorage.replaceAdaptiveHomeCardImage(
                    context,
                    File(staged),
                    dark,
                    draft = true,
                ) ?: error("Could not save the card image")
            } else {
                ImageStorage.clearAdaptiveHomeCardImage(context, dark, draft = true)
                ""
            }

            ImageStorage.clearAdaptiveHomeCardStickers(context, dark, draft = true)
            val stickers = repo.homeCardStickers.mapIndexedNotNull { index, sticker ->
                val source = File(sticker.path).takeIf { it.isFile }
                    ?: return@mapIndexedNotNull null
                val staged = ImageStorage.stageFile(context, source)
                    ?: return@mapIndexedNotNull null
                ImageStorage.importAdaptiveHomeCardSticker(
                    context,
                    File(staged),
                    dark,
                    index,
                    draft = true,
                )?.let { path ->
                    HomeCardSticker(path = path, transform = sticker.transform.coerced())
                }
            }.take(HomeCardSticker.MAX_COUNT)

            AdaptiveThemeVariantState(
                data = ThemeVariantData(
                    themeMode = repo.themeMode,
                    miuixMonet = repo.miuixMonet,
                    keyColor = repo.keyColor,
                    colorStyle = repo.colorStyle,
                    colorSpec = repo.colorSpec,
                    cardBackgroundAlphaPercent = repo.cardBackgroundAlphaPercent,
                    customBackgroundBlurPercent = repo.customBackgroundBlurPercent,
                    customBackgroundScrimPercent = repo.customBackgroundScrimPercent,
                    hasBackground = backgroundPath.isNotEmpty(),
                    hasCardBackground = cardPath.isNotEmpty(),
                    hideHomeCardStatusText = repo.hideHomeCardStatusText,
                    hideHomeCardDecoration = repo.hideHomeCardDecoration,
                    homeCardStickerTransforms = stickers.map { it.transform },
                    homeLayout = repo.homeLayout,
homeStatusAlignment = repo.homeStatusAlignment,
                    homeStatusScale = repo.homeStatusScale,
homePillScale = repo.homePillScale,
                    homeStatusWidthFraction = repo.homeStatusWidthFraction,
                    homeCardImageStyle = repo.homeCardImageStyle,
                    showHomeCardImageWithoutBackground = repo.showHomeCardImageWithoutBackground,
                    uiMode = repo.uiMode,
                    enableFloatingBottomBar = repo.enableFloatingBottomBar,
                    enableFloatingBottomBarBlur = repo.enableFloatingBottomBarBlur,
                    enableNavigationBadge = repo.enableNavigationBadge,
                    enablePredictiveBack = repo.enablePredictiveBack,
                    enableSwipeDismiss = repo.enableSwipeDismiss,
                ),
                backgroundPath = backgroundPath,
                cardBackgroundPath = cardPath,
                stickers = stickers,
            )
        }.getOrNull()
    }

    fun resetBackgroundAppearance() {
        ThemeTrialManager.clear(ksuApp)
        viewModelScope.launch {
            val defaultBlur = ImageStorage.defaultBackgroundBlurPercent(ksuApp)
            repo.cardBackgroundAlphaPercent = ImageStorage.DEFAULT_CARD_ALPHA
            repo.customBackgroundBlurPercent = defaultBlur
            repo.customBackgroundScrimPercent = ImageStorage.DEFAULT_BACKGROUND_SCRIM
            repo.hideHomeCardStatusText = false
            repo.hideHomeCardDecoration = false

            // Theme colors, dynamic color and the custom background image are user choices.
            _uiState.update {
                it.copy(
                    cardBackgroundAlphaPercent = ImageStorage.DEFAULT_CARD_ALPHA,
                    customBackgroundBlurPercent = defaultBlur,
                    customBackgroundScrimPercent = ImageStorage.DEFAULT_BACKGROUND_SCRIM,
                    hideHomeCardStatusText = false,
                    hideHomeCardDecoration = false,
                )
            }

            Toast.makeText(ksuApp, R.string.theme_reset_done, Toast.LENGTH_SHORT).show()
        }
    }

    fun clearAllAppearance() {
        ThemeTrialManager.clear(ksuApp)
        deactivateAdaptiveTheme()
        seedGeneration++
        wallpaperGeneration++
        clearPendingSeed()
        viewModelScope.launch {
            val defaultBlur = ImageStorage.defaultBackgroundBlurPercent(ksuApp)
            ImageStorage.clear(ksuApp)
            ImageStorage.clearHomeCardImage(ksuApp)
            ImageStorage.clearHomeCardSticker(ksuApp)
            ImageStorage.clearBottomBarIcons(ksuApp)
            ImageStorage.clearAdaptiveImages(ksuApp)
            AdaptiveThemeStore.clearDraft(repo)
            runCatching { ImageStorage.systemWallpaperFile(ksuApp).delete() }

            repo.customBackgroundUri = ""
            repo.customBackgroundUpdatedAt = 0L
            repo.useSystemWallpaper = false
            repo.homeCardImagePath = ""
            repo.homeCardStickers = emptyList()
            repo.bottomBarIcons = emptyMap()
            repo.cardBackgroundAlphaPercent = ImageStorage.DEFAULT_CARD_ALPHA
            repo.customBackgroundBlurPercent = defaultBlur
            repo.customBackgroundScrimPercent = ImageStorage.DEFAULT_BACKGROUND_SCRIM
            repo.hideHomeCardStatusText = false
            repo.hideHomeCardDecoration = false
            repo.homeLayout = HomeLayout.CLASSIC.value
            repo.homeStatusAlignment = HomeStatusAlignment.START.value
            repo.homeStatusScale = HomeStatusStyle.SCALE_DEFAULT
            repo.homePillScale = HomeStatusStyle.PILL_SCALE_DEFAULT
            repo.homeStatusWidthFraction = HomeStatusStyle.WIDTH_DEFAULT
            repo.homeCardImageStyle = HomeCardImageStyle.BANNER.value
            repo.showHomeCardImageWithoutBackground = false
            repo.themeMode = 0
            repo.miuixMonet = false
            repo.keyColor = 0
            repo.extractColorFromBackground = false
            repo.colorStyle = PaletteStyle.TonalSpot.name
            repo.colorSpec = ColorSpec.SpecVersion.SPEC_2025.name
            repo.customTexts = emptyMap()
            repo.customHomeTitle = ""
            repo.appIconId = BuiltinAppIcons.DEFAULT_ID
            BuiltinAppIcons.apply(
                context = ksuApp,
                icon = BuiltinAppIcons.find(BuiltinAppIcons.DEFAULT_ID),
                dynamicColor = repo.appIconDynamicColor,
            )

            _uiState.update {
                it.copy(
                    customBackgroundUri = "",
                    customBackgroundUpdatedAt = 0L,
                    useSystemWallpaper = false,
                    systemWallpaperPath = "",
                    isSystemWallpaperBusy = false,
                    homeCardImagePath = "",
                    homeCardStickers = emptyList(),
                    bottomBarIcons = emptyMap(),
                    cardBackgroundAlphaPercent = ImageStorage.DEFAULT_CARD_ALPHA,
                    customBackgroundBlurPercent = defaultBlur,
                    customBackgroundScrimPercent = ImageStorage.DEFAULT_BACKGROUND_SCRIM,
                    hideHomeCardStatusText = false,
                    hideHomeCardDecoration = false,
                    homeLayout = HomeLayout.CLASSIC,
                homeStatusAlignment = HomeStatusAlignment.START,
                    homeStatusScale = HomeStatusStyle.SCALE_DEFAULT,
                homePillScale = HomeStatusStyle.PILL_SCALE_DEFAULT,
                    homeCardImageStyle = HomeCardImageStyle.BANNER,
                    showHomeCardImageWithoutBackground = false,
                    themeMode = 0,
                    miuixMonet = false,
                    keyColor = 0,
                    extractColorFromBackground = false,
                    colorStyle = PaletteStyle.TonalSpot.name,
                    colorSpec = ColorSpec.SpecVersion.SPEC_2025.name,
                    customTexts = emptyMap(),
                    customHomeTitle = "",
                    appIconId = BuiltinAppIcons.DEFAULT_ID,
                    adaptiveThemeActive = false,
                    adaptiveDraftLightCaptured = false,
                    adaptiveDraftDarkCaptured = false,
                    adaptiveDraftComplete = false,
                )
            }

            Toast.makeText(ksuApp, R.string.theme_clear_all_done, Toast.LENGTH_SHORT).show()
        }
    }

    fun setCheckCiUpdate(enabled: Boolean) {
        repo.checkCiUpdate = enabled
        _uiState.update { it.copy(checkCiUpdate = enabled) }
    }

    fun setCheckUpdate(enabled: Boolean) {
        repo.checkUpdate = enabled
        _uiState.update { it.copy(checkUpdate = enabled) }
    }

    fun setUiMode(mode: String) {
        val oldMode = repo.uiMode
        val currentThemeMode = repo.themeMode

        val newThemeMode = when (oldMode) {
            "material" if mode == "miuix" -> {
                val colorMode = ColorMode.fromValue(currentThemeMode)
                val baseMode = if (colorMode == ColorMode.DARK_AMOLED) 2 else currentThemeMode
                if (repo.miuixMonet && !colorMode.isMonet) {
                    ColorMode.fromValue(baseMode).toMonetMode()
                } else if (!repo.miuixMonet && colorMode.isMonet) {
                    ColorMode.fromValue(baseMode).toNonMonetMode()
                } else baseMode
            }

            "miuix" if mode == "material" -> {
                val colorMode = ColorMode.fromValue(currentThemeMode)
                if (colorMode.isMonet) {
                    colorMode.toNonMonetMode()
                } else currentThemeMode
            }

            else -> currentThemeMode
        }

        repo.uiMode = mode
        repo.themeMode = newThemeMode
        _uiState.update { it.copy(uiMode = mode, themeMode = newThemeMode) }
    }

    fun setLanguage(context: Context, tag: String) {
        if (repo.appLanguage == tag) return
        repo.appLanguage = tag
        _uiState.update { it.copy(appLanguage = tag) }
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
            context.findActivity()?.recreate()
        }
    }

    fun setCheckModuleUpdate(enabled: Boolean) {
        repo.checkModuleUpdate = enabled
        _uiState.update { it.copy(checkModuleUpdate = enabled) }
    }

    fun setAutoDeleteModuleZip(enabled: Boolean) {
        repo.autoDeleteModuleZip = enabled
        _uiState.update { it.copy(autoDeleteModuleZip = enabled) }
    }

    fun setAutoDeleteUpdateApk(enabled: Boolean) {
        repo.autoDeleteUpdateApk = enabled
        _uiState.update { it.copy(autoDeleteUpdateApk = enabled) }
    }
    fun setAppIcon(context: Context, iconId: String) {
        val icon = BuiltinAppIcons.find(iconId)
        repo.appIconId = icon.id
        _uiState.update { it.copy(appIconId = icon.id) }
        applyAppIconSettings(context, icon)
    }

    fun setAppIconDynamicColor(context: Context, enabled: Boolean) {
        repo.appIconDynamicColor = enabled
        _uiState.update { it.copy(appIconDynamicColor = enabled) }
        applyAppIconSettings(context)
    }

    fun setBackgroundAppearanceExpanded(expanded: Boolean) {
        repo.backgroundAppearanceExpanded = expanded
        _uiState.update { it.copy(backgroundAppearanceExpanded = expanded) }
    }

    fun setBackgroundSectionExpanded(expanded: Boolean) {
        repo.backgroundSectionExpanded = expanded
        _uiState.update { it.copy(backgroundSectionExpanded = expanded) }
    }

    fun setThemePackageSectionExpanded(expanded: Boolean) {
        repo.themePackageSectionExpanded = expanded
        _uiState.update { it.copy(themePackageSectionExpanded = expanded) }
    }

    fun setAppearanceSectionExpanded(expanded: Boolean) {
        repo.appearanceSectionExpanded = expanded
        _uiState.update { it.copy(appearanceSectionExpanded = expanded) }
    }

    fun setHomeCardSectionExpanded(expanded: Boolean) {
        repo.homeCardSectionExpanded = expanded
        _uiState.update { it.copy(homeCardSectionExpanded = expanded) }
    }

    fun setColorsSectionExpanded(expanded: Boolean) {
        repo.colorsSectionExpanded = expanded
        _uiState.update { it.copy(colorsSectionExpanded = expanded) }
    }

    fun setBottomBarSectionExpanded(expanded: Boolean) {
        repo.bottomBarSectionExpanded = expanded
        _uiState.update { it.copy(bottomBarSectionExpanded = expanded) }
    }

    fun setInteractionSectionExpanded(expanded: Boolean) {
        repo.interactionSectionExpanded = expanded
        _uiState.update { it.copy(interactionSectionExpanded = expanded) }
    }

    fun setDetailsSectionExpanded(expanded: Boolean) {
        repo.detailsSectionExpanded = expanded
        _uiState.update { it.copy(detailsSectionExpanded = expanded) }
    }

    fun setCustomHomeTitle(title: String) {
        val normalizedTitle = title.trim()
        repo.customHomeTitle = normalizedTitle
        val updatedTexts = repo.customTexts.toMutableMap()
        if (normalizedTitle.isEmpty()) {
            updatedTexts.remove("home.title")
        } else {
            updatedTexts["home.title"] = normalizedTitle
        }
        repo.customTexts = updatedTexts
        _uiState.update {
            it.copy(
                customHomeTitle = normalizedTitle,
                customTexts = updatedTexts,
            )
        }
    }

    fun setCustomText(key: String, value: String) {
        val trimmed = value.trim()
        val current = repo.customTexts.toMutableMap()
        if (trimmed.isEmpty()) {
            current.remove(key)
        } else {
            current[key] = trimmed
        }
        repo.customTexts = current
        if (key == "home.title") {
            repo.customHomeTitle = trimmed
        }
        _uiState.update {
            it.copy(
                customTexts = current,
                customHomeTitle = if (key == "home.title") trimmed else it.customHomeTitle,
            )
        }
    }

    fun setThemeStoreBaseUrl(url: String) {
        val trimmed = url.trim()
        repo.themeStoreBaseUrl = trimmed
        _uiState.update { it.copy(themeStoreBaseUrl = trimmed) }
    }

    fun setThemeStoreToken(token: String) {
        val trimmed = token.trim()
        repo.themeStoreToken = trimmed
        _uiState.update { it.copy(themeStoreToken = trimmed) }
    }

    fun setThemeStoreAdminUrl(url: String) {
        val trimmed = url.trim()
        repo.themeStoreAdminUrl = trimmed
        _uiState.update { it.copy(themeStoreAdminUrl = trimmed) }
    }

    fun setThemeStoreExtraSources(sources: List<com.sukisu.hui.data.model.ThemeStoreSourceConfig>) {
        repo.themeStoreExtraSources = sources
        _uiState.update { it.copy(themeStoreExtraSources = sources) }
    }

    fun resetAllCustomTexts() {
        repo.customTexts = emptyMap()
        repo.customHomeTitle = ""
        _uiState.update {
            it.copy(
                customTexts = emptyMap(),
                customHomeTitle = "",
            )
        }
    }

    private fun applyAppIconSettings(
        context: Context,
        icon: BuiltinAppIcon = BuiltinAppIcons.find(repo.appIconId),
    ) {
        BuiltinAppIcons.apply(
            context = context,
            icon = icon,
            dynamicColor = repo.appIconDynamicColor,
        )
    }

    fun setThemeMode(mode: Int) {
        val currentUiMode = repo.uiMode
        val effectiveMode = if (currentUiMode == "miuix" && _uiState.value.miuixMonet) {
            mode + 3
        } else {
            mode
        }
        repo.themeMode = effectiveMode
        _uiState.update { it.copy(themeMode = effectiveMode) }
    }

    fun setColorMode(mode: ColorMode) {
        repo.themeMode = mode.value
        _uiState.update { it.copy(themeMode = mode.value) }
    }

    fun setMiuixMonet(enabled: Boolean) {
        val currentThemeMode = repo.themeMode
        val colorMode = ColorMode.fromValue(currentThemeMode)
        val newThemeMode = if (enabled) {
            if (!colorMode.isMonet) colorMode.toMonetMode() else currentThemeMode
        } else {
            if (colorMode.isMonet) colorMode.toNonMonetMode() else currentThemeMode
        }
        repo.miuixMonet = enabled
        repo.themeMode = newThemeMode
        _uiState.update { it.copy(miuixMonet = enabled, themeMode = newThemeMode) }
    }

    /**
     * Picks a theme seed by hand. A non-zero color replaces any key color derived from the
     * background; the default pick turns background extraction back on when a background is
     * active.
     */
    fun setKeyColor(color: Int) {
        val generation = ++seedGeneration
        repo.keyColor = color
        val extract = color == 0 && repo.hasActiveBackground()
        repo.extractColorFromBackground = extract
        _uiState.update { it.copy(keyColor = color, extractColorFromBackground = extract) }
        if (!extract) return

        val background = repo.activeBackgroundFile() ?: return
        viewModelScope.launch {
            publishPendingSeed(color)
            val seed = ImageStorage.extractSeedColor(background, color)
            // Skip the write if another color pick or the toggle started a newer run.
            if (generation != seedGeneration) return@launch
            clearPendingSeed()
            repo.keyColor = seed
            _uiState.update { it.copy(keyColor = seed) }
        }
    }

    fun setColorStyle(style: String) {
        repo.colorStyle = style
        _uiState.update { it.copy(colorStyle = style) }
    }

    fun setColorSpec(spec: String) {
        repo.colorSpec = spec
        _uiState.update { it.copy(colorSpec = spec) }
    }

    fun setEnablePredictiveBack(enabled: Boolean) {
        repo.enablePredictiveBack = enabled
        _uiState.update { it.copy(enablePredictiveBack = enabled) }
    }

    fun setEnableSwipeDismiss(enabled: Boolean) {
        repo.enableSwipeDismiss = enabled
        _uiState.update { it.copy(enableSwipeDismiss = enabled) }
    }

    fun setPagerInterceptionMode(mode: Int) {
        repo.pagerInterceptionMode = mode
        _uiState.update { it.copy(pagerInterceptionMode = mode.coerceIn(0, 2)) }
    }

    fun setEnableBlur(enabled: Boolean) {
        repo.enableBlur = enabled
        _uiState.update { it.copy(enableBlur = enabled) }
    }

    fun setEnableProgressiveBlur(enabled: Boolean) {
        repo.enableProgressiveBlur = enabled
        _uiState.update { it.copy(enableProgressiveBlur = enabled) }
    }

    fun setEnableFloatingBottomBar(enabled: Boolean) {
        repo.enableFloatingBottomBar = enabled
        _uiState.update { it.copy(enableFloatingBottomBar = enabled) }
    }

    fun setEnableFloatingBottomBarBlur(enabled: Boolean) {
        repo.enableFloatingBottomBarBlur = enabled
        _uiState.update { it.copy(enableFloatingBottomBarBlur = enabled) }
    }

    fun setEnableNavigationBadge(enabled: Boolean) {
        repo.enableNavigationBadge = enabled
        _uiState.update { it.copy(enableNavigationBadge = enabled) }
    }

    fun setPageScale(scale: Float) {
        repo.pageScale = scale
        _uiState.update { it.copy(pageScale = scale) }
    }

    fun setModuleDescriptionMaxLines(lines: Int) {
        repo.moduleDescriptionMaxLines = lines
        _uiState.update { it.copy(moduleDescriptionMaxLines = lines) }
    }

    fun setEnableWebDebugging(enabled: Boolean) {
        repo.enableWebDebugging = enabled
        _uiState.update { it.copy(enableWebDebugging = enabled) }
    }

    fun setShowFullStatus(enabled: Boolean) {
        repo.showFullStatus = enabled
        _uiState.update { it.copy(showFullStatus = enabled) }
    }

    fun setHideHomeWarnings(enabled: Boolean) {
        repo.hideHomeWarnings = enabled
        _uiState.update { it.copy(hideHomeWarnings = enabled) }
    }

    fun setShowAiHomeCard(enabled: Boolean) {
        repo.showAiHomeCard = enabled
        _uiState.update { it.copy(showAiHomeCard = enabled) }
    }

    fun setSuCompatMode(mode: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            when (mode) {
                0 -> if (repo.setSuEnabled(true)) {
                    repo.execKsudFeatureSave()
                    repo.setSuCompatModePref(0)
                    _uiState.update { it.copy(suCompatMode = 0, isSuEnabled = true) }
                }

                1 -> if (repo.setSuEnabled(true)) {
                    repo.execKsudFeatureSave()
                    if (repo.setSuEnabled(false)) {
                        // "Disable until reboot" implies it should be enabled on next boot.
                        // We set the preference to 0 (Enabled) to match the persistent state.
                        repo.setSuCompatModePref(0)
                        _uiState.update { it.copy(suCompatMode = 1, isSuEnabled = false) }
                    }
                }

                2 -> if (repo.setSuEnabled(false)) {
                    repo.execKsudFeatureSave()
                    repo.setSuCompatModePref(2)
                    _uiState.update { it.copy(suCompatMode = 2, isSuEnabled = false) }
                }
            }
        }
    }

    fun setKernelUmountEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (repo.setKernelUmountEnabled(enabled)) {
                repo.execKsudFeatureSave()
                _uiState.update { it.copy(isKernelUmountEnabled = enabled) }
            }
        }
    }

    fun setSelinuxHideEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val status = repo.setSelinuxHideEnabled(enabled)
            repo.execKsudFeatureSave()
            _uiState.update { it.copy(isSelinuxHideEnabled = enabled) }
            when (status) {
                0 -> {}
                -OsConstants.EAGAIN -> {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ksuApp, R.string.settings_selinux_hide_reboot_required,
                            Toast.LENGTH_LONG).show()
                    }
                }
                else -> {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ksuApp, ksuApp.getString(R.string.settings_selinux_hide_failed, status),
                            Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    fun setMountHideEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val status = repo.setMountHideEnabled(enabled)
            repo.execKsudFeatureSave()
            _uiState.update { it.copy(isMountHideEnabled = enabled) }
            when (status) {
                0 -> {}
                -OsConstants.EAGAIN -> {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ksuApp, R.string.settings_mount_hide_reboot_required,
                            Toast.LENGTH_LONG).show()
                    }
                }
                else -> {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ksuApp, ksuApp.getString(R.string.settings_mount_hide_failed, status),
                            Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    fun setAutoJailbreak(enabled: Boolean) {
        repo.autoJailbreak = enabled
        _uiState.update { it.copy(autoJailbreak = enabled) }
    }

    fun dismissBuiltinZygiskFailure() {
        _uiState.update { it.copy(builtinZygiskProblem = null) }
    }

    fun setBuiltinZygisk(enabled: Boolean) {
        // Flip the switch and let ksud do the handover in the background: waiting on the
        // zygote here only made the settings page hang, and a soft restart is what makes
        // the result take effect anyway.
        _uiState.update {
            it.copy(builtinZygisk = enabled, builtinZygiskProblem = "pending")
        }
        viewModelScope.launch(Dispatchers.IO) {
            repo.builtinZygisk = enabled
            val applied = repo.builtinZygisk
            _uiState.update { it.copy(builtinZygisk = applied) }
        }
    }

    fun setUseSoftReboot(enabled: Boolean) {
        repo.useSoftReboot = enabled
        _uiState.update { it.copy(useSoftReboot = enabled) }
    }

    fun setSulogEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (repo.setSulogEnabled(enabled)) {
                repo.execKsudFeatureSave()
                _uiState.update { it.copy(isSulogEnabled = enabled) }
            }
        }
    }

    fun setShellSuAdbOnlyEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (repo.setShellSuAdbOnlyEnabled(enabled)) {
                repo.execKsudFeatureSave()
                _uiState.update { it.copy(isShellSuAdbOnlyEnabled = enabled) }
            }
        }
    }

    fun setAdbRootEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (repo.setAdbRootEnabled(enabled)) {
                repo.execKsudFeatureSave()
                _uiState.update { it.copy(isAdbRootEnabled = enabled) }
            }
        }
    }

    fun setDefaultUmountModules(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (repo.setDefaultUmountModules(enabled)) {
                _uiState.update { it.copy(isDefaultUmountModules = enabled) }
            }
        }
    }

    fun setAvcSpoofEnabled(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (repo.setAvcSpoofEnabled(enabled)) {
                repo.execKsudFeatureSave()
                _uiState.update { it.copy(isAvcSpoofEnabled = repo.isAvcSpoofEnabled()) }
            } else {
                withContext(Dispatchers.Main) {
                    Toast.makeText(ksuApp, R.string.settings_avc_spoof_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun publishPendingSeed(keyColor: Int) {
        ksuApp.getSharedPreferences(MainActivityViewModel.SETTINGS_PREFS, Context.MODE_PRIVATE)
            .edit { putInt(MainActivityViewModel.KEY_COLOR_PENDING, keyColor) }
    }

    private fun clearPendingSeed() {
        ksuApp.getSharedPreferences(MainActivityViewModel.SETTINGS_PREFS, Context.MODE_PRIVATE)
            .edit { remove(MainActivityViewModel.KEY_COLOR_PENDING) }
    }

    private fun SettingsRepository.derivesKeyColorFromBackground(): Boolean =
        extractColorFromBackground && keyColor == 0

    private fun SettingsRepository.activeBackgroundFile(): File? {
        val path = if (useSystemWallpaper) {
            ImageStorage.systemWallpaperFile(ksuApp).takeIf { it.isFile }?.absolutePath
        } else {
            customBackgroundUri.takeIf { it.isNotEmpty() }
        } ?: return null
        return File(path).takeIf { it.isFile }
    }

    private fun SettingsRepository.hasActiveBackground(): Boolean = activeBackgroundFile() != null

    private fun SettingsUiState.toColorPaletteUiState(): ColorPaletteUiState {
        val colorMode = ColorMode.fromValue(themeMode)
        val resolvedStyle = parsePaletteStyle(colorStyle)
        val resolvedSpec = parseColorSpec(colorSpec)
        return ColorPaletteUiState(
            loading = false,
            keyColor = keyColor,
            miuixMonet = miuixMonet,
            currentColorMode = colorMode,
            currentPaletteStyle = resolvedStyle ?: PaletteStyle.TonalSpot,
            currentColorSpec = resolvedSpec ?: ColorSpec.SpecVersion.SPEC_2025,
            backgroundPath = if (useSystemWallpaper) systemWallpaperPath else customBackgroundUri,
            backgroundUpdatedAt = customBackgroundUpdatedAt,
            useSystemWallpaper = useSystemWallpaper,
            isSystemWallpaperBusy = isSystemWallpaperBusy,
            customBackgroundUri = customBackgroundUri,
            cardBackgroundAlphaPercent = cardBackgroundAlphaPercent,
            customBackgroundBlurPercent = customBackgroundBlurPercent,
            customBackgroundScrimPercent = customBackgroundScrimPercent,
            enableProgressiveBlur = enableProgressiveBlur,
            enableFloatingBottomBar = enableFloatingBottomBar,
            enableFloatingBottomBarBlur = enableFloatingBottomBarBlur,
            enableNavigationBadge = enableNavigationBadge,
            pageScale = pageScale,
            customHomeTitle = customHomeTitle,
            homeCardImagePath = homeCardImagePath,
            hideHomeCardStatusText = hideHomeCardStatusText,
            hideHomeCardDecoration = hideHomeCardDecoration,
            homeCardStickers = homeCardStickers,
            homeLayout = homeLayout,
homeStatusAlignment = homeStatusAlignment,
            homeStatusScale = homeStatusScale,
homePillScale = homePillScale,
            homeStatusWidthFraction = homeStatusWidthFraction,
            homeCardImageStyle = homeCardImageStyle,
            showHomeCardImageWithoutBackground = showHomeCardImageWithoutBackground,
            adaptiveThemeActive = adaptiveThemeActive,
            adaptiveDraftLightCaptured = adaptiveDraftLightCaptured,
            adaptiveDraftDarkCaptured = adaptiveDraftDarkCaptured,
            adaptiveDraftComplete = adaptiveDraftComplete,
            themeMode = themeMode,
            colorStyle = colorStyle,
            colorSpec = colorSpec,
            extractColorFromBackground = extractColorFromBackground,
            backgroundAppearanceExpanded = backgroundAppearanceExpanded,
            backgroundSectionExpanded = backgroundSectionExpanded,
            themePackageSectionExpanded = themePackageSectionExpanded,
            appearanceSectionExpanded = appearanceSectionExpanded,
            homeCardSectionExpanded = homeCardSectionExpanded,
            colorsSectionExpanded = colorsSectionExpanded,
            bottomBarSectionExpanded = bottomBarSectionExpanded,
            interactionSectionExpanded = interactionSectionExpanded,
            detailsSectionExpanded = detailsSectionExpanded,
            showFullStatus = showFullStatus,
            hideHomeWarnings = hideHomeWarnings,
            showAiHomeCard = showAiHomeCard,
            moduleDescriptionMaxLines = moduleDescriptionMaxLines,
            appearance = appearance,
            customAppearanceJson = customAppearanceJson,
            customColorsPresent = customColorsPresent,
            imageEffectsPresent = imageEffectsPresent,
        )
    }

    private fun parsePaletteStyle(value: String): PaletteStyle? =
        runCatching { PaletteStyle.valueOf(value) }.getOrNull()

    private fun parseColorSpec(value: String): ColorSpec.SpecVersion? =
        runCatching { ColorSpec.SpecVersion.valueOf(value) }.getOrNull()
}
