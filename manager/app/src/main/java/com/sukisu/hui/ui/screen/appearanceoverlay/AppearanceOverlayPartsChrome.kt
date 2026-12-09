package com.sukisu.hui.ui.screen.appearanceoverlay

import com.sukisu.hui.design.tokens.HuiSpacing
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.appearance.OverlayColorSwatch
import com.sukisu.hui.ui.component.appearance.titleRes
import com.sukisu.hui.ui.component.material.ExpressiveToggleButton
import com.sukisu.hui.ui.component.material.IconTile
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedItemContainer
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.component.miuix.AppScaffold
import com.sukisu.hui.ui.screen.settings.SettingsUiState
import com.sukisu.hui.ui.theme.backgroundAwareCardColors
import com.sukisu.hui.ui.theme.backgroundAwareColor
import com.sukisu.hui.ui.util.AppearanceColorMode
import com.sukisu.hui.ui.util.AppearanceColorToken
import com.sukisu.hui.ui.util.AppearanceEffectKey
import com.sukisu.hui.ui.util.AppearanceOverlayData
import com.sukisu.hui.ui.util.AppearanceOverlayStore
import com.sukisu.hui.ui.util.BlurredBar
import com.sukisu.hui.ui.util.colorTokenValue
import com.sukisu.hui.ui.util.effectiveColorToken
import com.sukisu.hui.ui.util.withColorToken
import com.sukisu.hui.ui.util.withImageEffect
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider as MiuixDivider
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.TabRowDefaults as MiuixTabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour as MiuixTabRow
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Chrome of the appearance overlay screen: the two top bars, the two scrolling bodies, and the
 * section cards that frame a group of rows.
 *
 * Every widget that carries a commit path lives in AppearanceOverlayPartsControls; this file only
 * places those sections in order. The cut is identical on both skins.
 */

@Composable
internal fun OverlayTopBarMaterial(
    actions: AppearanceOverlayActions,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    LargeFlexibleTopAppBar(
        navigationIcon = { TopBarBackButton(onClick = actions.onBack) },
        title = { MaterialText(stringResource(R.string.appearance_page_title)) },
        colors = expressiveTopAppBarColors(),
        windowInsets = WindowInsets.safeDrawing
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        actions = {
            MaterialIconButton(onClick = actions.onResetAll) {
                MaterialIcon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = stringResource(R.string.appearance_clear_all),
                    tint = Color(0xFFE53935),
                )
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

@Composable
internal fun OverlayScaffoldMiuix(
    title: String,
    onBack: () -> Unit,
    onResetAll: () -> Unit,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    barColor: Color,
    content: @Composable (PaddingValues) -> Unit,
) {
    AppScaffold(
        topBar = {
            BlurredBar(backdrop) {
                MiuixTopAppBar(
                    color = barColor,
                    title = title,
                    navigationIcon = {
                        MiuixIconButton(onClick = onBack) {
                            val layoutDirection = LocalLayoutDirection.current
                            MiuixIcon(
                                modifier = Modifier.graphicsLayer {
                                    if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                },
                                imageVector = MiuixIcons.Back,
                                contentDescription = null,
                                tint = colorScheme.onBackground,
                            )
                        }
                    },
                    actions = {
                        MiuixIconButton(onClick = onResetAll) {
                            MiuixIcon(
                                imageVector = Icons.Rounded.Restore,
                                contentDescription = stringResource(R.string.appearance_clear_all),
                                tint = Color(0xFFE53935),
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        popupHost = { },
        contentWindowInsets = WindowInsets.systemBars
            .add(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal),
        content = content,
    )
}

@Composable
internal fun OverlayBodyMaterial(
    state: SettingsUiState,
    data: AppearanceOverlayData,
    actions: AppearanceOverlayActions,
    paddingValues: PaddingValues,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    var modeIndex by rememberSaveable { mutableIntStateOf(AppearanceColorMode.SHARED.ordinal) }
    val mode = AppearanceColorMode.entries[modeIndex]
    val effects = data.image?.background
    val blurActive = state.customBackgroundBlurPercent > 0
    val sharpenSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val sharpenState = rememberSliderState(
        value = effects?.sharpen ?: 0f,
        trackRange = 0f..100f,
    )
    val saturationState = rememberSliderState(
        value = effects?.saturation ?: 100f,
        trackRange = 20f..200f,
    )
    val contrastState = rememberSliderState(
        value = effects?.contrast ?: 100f,
        trackRange = 20f..200f,
    )
    val brightnessState = rememberSliderState(
        value = effects?.brightness ?: 0f,
        trackRange = -100f..100f,
    )
    LaunchedEffect(effects?.sharpen) {
        val target = effects?.sharpen ?: 0f
        if (sharpenState.value != target) sharpenState.value = target
    }
    LaunchedEffect(effects?.saturation) {
        val target = effects?.saturation ?: 100f
        if (saturationState.value != target) saturationState.value = target
    }
    LaunchedEffect(effects?.contrast) {
        val target = effects?.contrast ?: 100f
        if (contrastState.value != target) contrastState.value = target
    }
    LaunchedEffect(effects?.brightness) {
        val target = effects?.brightness ?: 0f
        if (brightnessState.value != target) brightnessState.value = target
    }

    fun commit(key: AppearanceEffectKey, value: Float, default: Float) {
        actions.onUpdate(data.withImageEffect(key, value.takeUnless { it == default }))
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        item { OverlaySummaryCardMaterial() }

        item {
            OverlayColorModeCardMaterial(
                modeIndex = modeIndex,
                onModeChange = { modeIndex = it },
            )
        }

        item {
            OverlayTokenCardMaterial(
                titleRes = R.string.appearance_section_text_colors,
                summaryRes = R.string.appearance_section_text_colors_summary,
                icon = Icons.Rounded.Colorize,
                tokens = listOf(
                    AppearanceColorToken.TEXT_PRIMARY,
                    AppearanceColorToken.TEXT_SECONDARY,
                    AppearanceColorToken.TEXT_DISABLED,
                    AppearanceColorToken.ON_ACCENT,
                ),
                data = data,
                mode = mode,
                actions = actions,
            )
        }

        item {
            OverlayTokenCardMaterial(
                titleRes = R.string.appearance_section_palette,
                summaryRes = R.string.appearance_section_palette_summary,
                icon = Icons.Rounded.Palette,
                tokens = listOf(
                    AppearanceColorToken.ACCENT,
                    AppearanceColorToken.SURFACE,
                    AppearanceColorToken.CARD,
                    AppearanceColorToken.OUTLINE,
                    AppearanceColorToken.ERROR,
                ),
                data = data,
                mode = mode,
                actions = actions,
            )
        }

        item {
            OverlayEffectsCardMaterial(
                sharpenState = sharpenState,
                saturationState = saturationState,
                contrastState = contrastState,
                brightnessState = brightnessState,
                sharpenSupported = sharpenSupported,
                blurActive = blurActive,
                onCommit = { key, value, default -> commit(key, value, default) },
            )
        }

        item { OverlayPresetsCardMaterial(data = data, actions = actions) }

        item { OverlayAdvancedCardMaterial(actions = actions) }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
internal fun OverlayBodyMiuix(
    state: SettingsUiState,
    data: AppearanceOverlayData,
    actions: AppearanceOverlayActions,
    innerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
) {
    var modeIndex by rememberSaveable { mutableIntStateOf(AppearanceColorMode.SHARED.ordinal) }
    val mode = AppearanceColorMode.entries[modeIndex]
    val backgroundEffects = data.image?.background
    val backgroundBlurred = state.customBackgroundBlurPercent > 0
    val sharpenSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    var sharpenDraft by remember { mutableFloatStateOf(backgroundEffects?.sharpen ?: 0f) }
    var saturationDraft by remember { mutableFloatStateOf(backgroundEffects?.saturation ?: 100f) }
    var contrastDraft by remember { mutableFloatStateOf(backgroundEffects?.contrast ?: 100f) }
    var brightnessDraft by remember { mutableFloatStateOf(backgroundEffects?.brightness ?: 0f) }
    LaunchedEffect(backgroundEffects?.sharpen) { sharpenDraft = backgroundEffects?.sharpen ?: 0f }
    LaunchedEffect(backgroundEffects?.saturation) { saturationDraft = backgroundEffects?.saturation ?: 100f }
    LaunchedEffect(backgroundEffects?.contrast) { contrastDraft = backgroundEffects?.contrast ?: 100f }
    LaunchedEffect(backgroundEffects?.brightness) { brightnessDraft = backgroundEffects?.brightness ?: 0f }

    fun commitEffect(key: AppearanceEffectKey, value: Float, default: Float) {
        actions.onUpdate(
            data.withImageEffect(key, value.takeUnless { it == default })
        )
    }

    Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .padding(horizontal = 12.dp),
            contentPadding = innerPadding,
            overscrollEffect = null,
        ) {
            item {
                Spacer(Modifier.height(16.dp))
                OverlaySummaryCardMiuix()
                Spacer(Modifier.height(12.dp))
                OverlayColorModeCardMiuix(
                    modeIndex = modeIndex,
                    onModeChange = { modeIndex = it },
                )
            }

            item {
                Spacer(Modifier.height(12.dp))
                OverlayTokenCardMiuix(
                    titleRes = R.string.appearance_section_text_colors,
                    summaryRes = R.string.appearance_section_text_colors_summary,
                    icon = Icons.Rounded.Colorize,
                    tokens = listOf(
                        AppearanceColorToken.TEXT_PRIMARY,
                        AppearanceColorToken.TEXT_SECONDARY,
                        AppearanceColorToken.TEXT_DISABLED,
                        AppearanceColorToken.ON_ACCENT,
                    ),
                    data = data,
                    mode = mode,
                    actions = actions,
                )
            }

            item {
                Spacer(Modifier.height(12.dp))
                OverlayTokenCardMiuix(
                    titleRes = R.string.appearance_section_palette,
                    summaryRes = R.string.appearance_section_palette_summary,
                    icon = Icons.Rounded.Palette,
                    tokens = listOf(
                        AppearanceColorToken.ACCENT,
                        AppearanceColorToken.SURFACE,
                        AppearanceColorToken.CARD,
                        AppearanceColorToken.OUTLINE,
                        AppearanceColorToken.ERROR,
                    ),
                    data = data,
                    mode = mode,
                    actions = actions,
                )
            }

            item {
                Spacer(Modifier.height(12.dp))
                OverlayEffectsCardMiuix(
                    sharpenDraft = sharpenDraft,
                    saturationDraft = saturationDraft,
                    contrastDraft = contrastDraft,
                    brightnessDraft = brightnessDraft,
                    onSharpenDraft = { sharpenDraft = it },
                    onSaturationDraft = { saturationDraft = it },
                    onContrastDraft = { contrastDraft = it },
                    onBrightnessDraft = { brightnessDraft = it },
                    sharpenSupported = sharpenSupported,
                    backgroundBlurred = backgroundBlurred,
                    onCommit = { key, value, default -> commitEffect(key, value, default) },
                )
            }

            item {
                Spacer(Modifier.height(12.dp))
                OverlayPresetsCardMiuix(data = data, actions = actions)
            }

            item {
                Spacer(Modifier.height(12.dp))
                OverlayAdvancedCardMiuix(actions = actions)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun OverlaySummaryCardMaterial() {
    SegmentedColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        item {
            SegmentedItemContainer {
                MaterialText(
                    text = stringResource(R.string.appearance_page_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
    }
}

@Composable
private fun OverlayColorModeCardMaterial(
    modeIndex: Int,
    onModeChange: (Int) -> Unit,
) {
    SegmentedColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        item {
            OverlaySectionHeader(
                title = stringResource(R.string.appearance_color_mode),
                summary = stringResource(R.string.appearance_color_mode_summary),
                icon = Icons.Rounded.Colorize,
            )
        }
        item {
            SegmentedItemContainer {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(
                        ButtonGroupDefaults.ConnectedSpaceBetween
                    ),
                ) {
                    AppearanceColorMode.entries.forEachIndexed { index, entry ->
                        ExpressiveToggleButton(
                            checked = modeIndex == index,
                            onCheckedChange = { if (it) onModeChange(index) },
                            modifier = Modifier
                                .weight(1f)
                                .semantics { role = Role.RadioButton },
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                AppearanceColorMode.entries.lastIndex ->
                                    ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                        ) {
                            MaterialText(stringResource(entry.titleRes()))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayTokenCardMaterial(
    titleRes: Int,
    summaryRes: Int,
    icon: ImageVector,
    tokens: List<AppearanceColorToken>,
    data: AppearanceOverlayData,
    mode: AppearanceColorMode,
    actions: AppearanceOverlayActions,
) {
    SegmentedColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        item {
            OverlaySectionHeader(
                title = stringResource(titleRes),
                summary = stringResource(summaryRes),
                icon = icon,
            )
        }
        tokens.forEach { token ->
            item {
                OverlayColorRowMaterial(
                    data = data,
                    mode = mode,
                    token = token,
                    actions = actions,
                )
            }
        }
    }
}

@Composable
private fun OverlaySummaryCardMiuix() {
    AppCard(colors = backgroundAwareCardColors()) {
        MiuixText(
            text = stringResource(R.string.appearance_page_summary),
            fontSize = 13.sp,
            color = colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        )
    }
}

@Composable
private fun OverlayColorModeCardMiuix(
    modeIndex: Int,
    onModeChange: (Int) -> Unit,
) {
    AppCard(colors = backgroundAwareCardColors()) {
        BasicComponent(
            title = stringResource(R.string.appearance_color_mode),
            summary = stringResource(R.string.appearance_color_mode_summary),
            startAction = {
                MiuixIcon(
                    imageVector = Icons.Rounded.Colorize,
                    modifier = Modifier.padding(end = 6.dp),
                    contentDescription = stringResource(R.string.appearance_color_mode),
                    tint = colorScheme.onBackground,
                )
            },
        )
        MiuixTabRow(
            tabs = AppearanceColorMode.entries.map { stringResource(it.titleRes()) },
            selectedTabIndex = modeIndex,
            onTabSelected = { onModeChange(it) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            colors = MiuixTabRowDefaults.tabRowColors(
                backgroundColor = backgroundAwareColor(colorScheme.surfaceContainerHighest),
                selectedBackgroundColor = backgroundAwareColor(colorScheme.surfaceContainer),
            ),
        )
    }
}

@Composable
private fun OverlayTokenCardMiuix(
    titleRes: Int,
    summaryRes: Int,
    icon: ImageVector,
    tokens: List<AppearanceColorToken>,
    data: AppearanceOverlayData,
    mode: AppearanceColorMode,
    actions: AppearanceOverlayActions,
) {
    OverlayCard(
        title = stringResource(titleRes),
        summary = stringResource(summaryRes),
        icon = icon,
    ) {
        tokens.forEachIndexed { index, token ->
            if (index > 0) MiuixDivider()
            OverlayColorRow(
                data = data,
                mode = mode,
                token = token,
                actions = actions,
            )
        }
    }
}

@Composable
internal fun OverlaySectionHeader(
    title: String,
    summary: String,
    icon: ImageVector,
) {
    SegmentedListItem(
        headlineContent = { MaterialText(title) },
        supportingContent = { MaterialText(summary) },
        leadingContent = { IconTile(icon, title) },
    )
}

@Composable
internal fun OverlayCard(
    title: String,
    summary: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppCard(colors = backgroundAwareCardColors()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiuixIcon(
                imageVector = icon,
                contentDescription = null,
                tint = colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Column {
                MiuixText(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface,
                )
                MiuixText(
                    text = summary,
                    fontSize = 13.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        MiuixDivider()
        Column(content = content)
    }
}

@Composable
private fun OverlayColorRowMaterial(
    data: AppearanceOverlayData,
    mode: AppearanceColorMode,
    token: AppearanceColorToken,
    actions: AppearanceOverlayActions,
) {
    val explicit = data.colorTokenValue(mode, token)
    val effective = data.effectiveColorToken(mode, token)
    val summary = when {
        explicit != null -> explicit
        mode != AppearanceColorMode.SHARED && effective != null ->
            stringResource(R.string.appearance_shared_value, effective.second)
        else -> stringResource(R.string.appearance_follow_theme)
    }
    SegmentedListItem(
        onClick = { actions.onPickColor(OverlayColorTarget(mode, token)) },
        headlineContent = { MaterialText(stringResource(token.titleRes())) },
        supportingContent = { MaterialText(summary) },
        leadingContent = {
            OverlayColorSwatch(
                color = effective?.second
                    ?.let(AppearanceOverlayStore::parseColorValue)
                    ?.let(::Color),
                outlineColor = MaterialTheme.colorScheme.outline,
                emptyColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
        },
        trailingContent = if (explicit != null) {
            {
                MaterialIconButton(
                    onClick = { actions.onUpdate(data.withColorToken(mode, token, null)) },
                ) {
                    MaterialIcon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = stringResource(R.string.appearance_override_clear),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun OverlayColorRow(
    data: AppearanceOverlayData,
    mode: AppearanceColorMode,
    token: AppearanceColorToken,
    actions: AppearanceOverlayActions,
) {
    val explicit = data.colorTokenValue(mode, token)
    val effective = data.effectiveColorToken(mode, token)
    val summary = when {
        explicit != null -> explicit
        mode != AppearanceColorMode.SHARED && effective != null ->
            stringResource(R.string.appearance_shared_value, effective.second)
        else -> stringResource(R.string.appearance_follow_theme)
    }
    BasicComponent(
        title = stringResource(token.titleRes()),
        summary = summary,
        startAction = {
            OverlayColorSwatch(
                color = effective?.second
                    ?.let(AppearanceOverlayStore::parseColorValue)
                    ?.let(::Color),
                outlineColor = colorScheme.outline,
                emptyColor = colorScheme.surfaceContainerHigh,
                modifier = Modifier.padding(end = 10.dp),
            )
        },
        endActions = if (explicit != null) {
            {
                MiuixIconButton(
                    onClick = { actions.onUpdate(data.withColorToken(mode, token, null)) },
                ) {
                    MiuixIcon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = stringResource(R.string.appearance_override_clear),
                        tint = colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            null
        },
        onClick = { actions.onPickColor(OverlayColorTarget(mode, token)) },
    )
}
