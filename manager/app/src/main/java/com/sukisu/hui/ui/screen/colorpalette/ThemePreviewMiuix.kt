package com.sukisu.hui.ui.screen.colorpalette

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
import coil.compose.rememberAsyncImagePainter
import java.io.File
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Cottage
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider as MaterialDivider
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.sukisu.hui.BuildConfig
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.IconTile
import com.sukisu.hui.ui.component.HomeCardStickerOverlays
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.component.statustag.StatusTagMaterial
import com.sukisu.hui.ui.component.statustag.StatusTagMiuix
import com.sukisu.hui.ui.theme.ColorMode
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.theme.LocalCardBackgroundAlpha
import com.sukisu.hui.ui.theme.LocalColorMode
import com.sukisu.hui.ui.theme.Shapes
import com.sukisu.hui.ui.theme.Typography
import com.sukisu.hui.ui.theme.appearanceImageEffects
import com.sukisu.hui.ui.theme.backgroundAwareCardColors
import com.sukisu.hui.ui.theme.backgroundAwareColor
import com.sukisu.hui.ui.theme.effectiveFor
import com.sukisu.hui.ui.theme.rememberKernelSUColorScheme
import com.sukisu.hui.ui.theme.withAppearance
import com.sukisu.hui.ui.util.ImageStorage
import com.sukisu.hui.ui.util.HomeCardSticker
import com.sukisu.hui.ui.util.HomeCardImageStyle
import com.sukisu.hui.ui.util.HomeLayout
import com.sukisu.hui.ui.util.HomeStatusAlignment
import com.sukisu.hui.ui.util.HomeStatusStyle
import com.sukisu.hui.ui.util.shouldShowHomeCardImage
import com.sukisu.hui.ui.util.ResolvedAppearance
import com.sukisu.hui.ui.util.drawPainterCover
import top.yukonga.miuix.kmp.basic.Badge as MiuixBadge
import top.yukonga.miuix.kmp.basic.BadgedBox as MiuixBadgedBox
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.Surface as MiuixSurface
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

@Composable
internal fun MiuixPreviewScreen(spec: ThemePreviewSpec, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        MiuixPreviewTopBar(spec)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .padding(top = 4.dp, start = 10.dp, end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            if (spec.homeLayout == HomeLayout.IMMERSIVE) {
                MiuixPreviewImmersiveStatus(spec)
            } else {
                MiuixPreviewHeroCard(spec)
            }
            MiuixPreviewStatsRow()
            MiuixPreviewNoticeCard()
            MiuixPreviewLinksCard()
            MiuixPreviewSpecCard()
            Spacer(Modifier.weight(1f))
        }
        MiuixPreviewBottomBar(spec)
    }
}

@Composable
private fun MiuixPreviewTopBar(spec: ThemePreviewSpec) {
    val colors = MiuixTheme.colorScheme
    TopAppBar(
        title = spec.customHomeTitle.ifBlank { stringResource(R.string.app_name) },
        color = Color.Transparent,
        titleColor = colors.onSurface,
        largeTitleColor = colors.onBackground,
        defaultWindowInsetsPadding = false,
        actions = {
            MiuixIcon(
                imageVector = Icons.Rounded.RestartAlt,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = colors.onBackground,
            )
        },
    )
}

@Composable
private fun MiuixPreviewHeroCard(spec: ThemePreviewSpec) {
    val colors = MiuixTheme.colorScheme
    val heroColor = when {
        spec.miuixMonet -> colors.secondaryContainer
        spec.isDark -> Color(0xFF1A3825)
        else -> Color(0xFFDFFAE4)
    }
    val accentColor = if (spec.miuixMonet) colors.primary else Color(0xFF36D167)
    val accentContentColor = if (spec.miuixMonet) colors.onPrimary else Color.White
    val tagBackground = when {
        spec.miuixMonet -> colors.tertiaryContainer
        spec.isDark -> Color(0xFF315D3E)
        else -> Color(0xFFB8E8C5)
    }
    val tagContent = when {
        spec.miuixMonet -> colors.onTertiaryContainer
        spec.isDark -> Color(0xFFB8E8C5)
        else -> Color(0xFF164A29)
    }

    val cardImagePainter = spec.homeCardImagePath.takeIf { it.isNotEmpty() }?.let { path ->
        rememberAsyncImagePainter(
            model = ImageRequest.Builder(LocalContext.current)
                .data(File(path))
                .crossfade(true)
                .build(),
            contentScale = ContentScale.Crop,
        )
    }

    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .height(168.dp)
            .clip(RoundedCornerShape(CardDefaults.CornerRadius))
            .then(
                if (cardImagePainter != null) {
                    Modifier.drawPainterCover(cardImagePainter)
                } else {
                    Modifier
                }
            ),
        colors = CardDefaults.defaultColors(
            color = if (cardImagePainter != null) Color.Transparent else backgroundAwareColor(heroColor),
            contentColor = colors.onSurface,
        ),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            if (!(spec.homeCardImagePath.isNotEmpty() && spec.hideHomeCardDecoration)) {
                MiuixIcon(
                    imageVector = Icons.Rounded.CheckCircleOutline,
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 20.dp, y = 22.dp)
                        .size(112.dp),
                    tint = accentColor.copy(alpha = if (spec.miuixMonet) 0.8f else 1f),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    StatusTagMiuix(
                        label = "LKM",
                        backgroundColor = accentColor,
                        contentColor = accentContentColor,
                    )
                    StatusTagMiuix(
                        label = stringResource(R.string.home_lkm_custom),
                        backgroundColor = tagBackground,
                        contentColor = tagContent,
                    )
                }
                Column {
                    if (!(spec.homeCardImagePath.isNotEmpty() && spec.hideHomeCardText)) {
                        MiuixText(
                            text = stringResource(R.string.home_working),
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                        )
                        MiuixText(
                            text = BuildConfig.VERSION_NAME,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            HomeCardStickerOverlays(
                stickers = spec.homeCardStickers,
                cardWidth = maxWidth,
            )
        }
    }
}

@Composable
private fun MiuixPreviewImmersiveStatus(spec: ThemePreviewSpec) {
    val colors = MiuixTheme.colorScheme
    val scale = HomeStatusStyle.coerceScale(spec.homeStatusScale)
    val widthFraction = HomeStatusStyle.coerceWidth(spec.homeStatusWidthFraction)
    val pillScale = HomeStatusStyle.coercePillScale(spec.homePillScale)
    val showImage = shouldShowHomeCardImage(
        path = spec.homeCardImagePath,
        hasCustomBackground = spec.backgroundPath.isNotEmpty(),
        showWithoutBackground = spec.showHomeCardImageWithoutBackground,
    )
    val accent = if (spec.miuixMonet) colors.primary else Color(0xFF36D167)
    val bannerShape = RoundedCornerShape(HomeStatusStyle.BannerCorner)
    val banner = spec.homeCardImageStyle == HomeCardImageStyle.BANNER && showImage

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (spec.homeStatusAlignment == HomeStatusAlignment.END) {
            Alignment.End
        } else {
            Alignment.Start
        },
        verticalArrangement = Arrangement.spacedBy(HomeStatusStyle.ClusterGap),
    ) {
        AppCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = HomeStatusStyle.PillTouchTarget)
                    .border(
                        1.dp,
                        colors.onSurface.copy(alpha = 0.12f),
                        RoundedCornerShape(50),
                    ),
                cornerRadius = HomeStatusStyle.PillTouchTarget,
                insideMargin = PaddingValues(0.dp),
                colors = CardDefaults.defaultColors(
                    color = backgroundAwareColor(colors.surfaceContainer, backgroundAlpha = 0.9f),
                    contentColor = colors.onSurface,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(
                            min = maxOf(
                                HomeStatusStyle.PillTouchTarget,
                                HomeStatusStyle.pillDp(HomeStatusStyle.PillMinHeight, pillScale),
                            )
                        )
                        .padding(
                            horizontal = HomeStatusStyle.pillDp(
                                HomeStatusStyle.PillHorizontalPadding,
                                pillScale,
                            )
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(
                        HomeStatusStyle.pillDp(HomeStatusStyle.PillContentGap, pillScale)
                    ),
                ) {
                    Box(
                        modifier = Modifier
                            .size(HomeStatusStyle.pillDp(HomeStatusStyle.DotSize, pillScale))
                            .clip(CircleShape)
                            .background(accent)
                    )
                    MiuixText(
                        text = stringResource(R.string.home_working),
                        fontSize = HomeStatusStyle.pillSp(HomeStatusStyle.LABEL_SIZE_SP, pillScale),
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Box(
                        modifier = Modifier
                            .width(HomeStatusStyle.pillDp(HomeStatusStyle.DividerWidth, pillScale))
                            .height(HomeStatusStyle.pillDp(HomeStatusStyle.DividerHeight, pillScale))
                            .background(colors.onSurface.copy(alpha = 0.18f))
                    )
                    MiuixText(
                        text = "LKM · ${BuildConfig.VERSION_NAME}",
                        fontSize = HomeStatusStyle.pillSp(HomeStatusStyle.META_SIZE_SP, pillScale),
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        if (banner) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth(widthFraction)
                    .height(HomeStatusStyle.scaledDp(HomeStatusStyle.BannerHeight, scale))
                    .clip(bannerShape)
                    .background(colors.surfaceContainer)
                    .border(1.dp, colors.onSurface.copy(alpha = 0.2f), bannerShape)
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(File(spec.homeCardImagePath))
                        .crossfade(true)
                        .precision(Precision.EXACT)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize(),
                )
                HomeCardStickerOverlays(
                    stickers = spec.homeCardStickers,
                    cardWidth = maxWidth,
                    cardHeight = maxHeight,
                    heightNormalized = true,
                )
            }
        }
    }
}

@Composable
private fun MiuixPreviewNoticeCard() {
    val colors = MiuixTheme.colorScheme
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = backgroundAwareColor(colors.tertiaryContainer),
            contentColor = colors.onTertiaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiuixText(
                text = stringResource(R.string.home_lkm_update_available),
                fontSize = 11.sp,
                color = colors.onTertiaryContainer,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun MiuixPreviewSpecCard() {
    val colors = MiuixTheme.colorScheme
    val rows = listOf(
        stringResource(R.string.home_manager_version) to BuildConfig.VERSION_NAME,
        stringResource(R.string.home_kernel) to PreviewKernelVersion,
        stringResource(R.string.home_selinux_status) to stringResource(R.string.selinux_status_enforcing),
        stringResource(R.string.home_seccomp_status) to stringResource(R.string.seccomp_status_filter),
    )
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        colors = backgroundAwareCardColors(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)) {
            rows.forEachIndexed { index, (label, value) ->
                if (index > 0) {
                    HorizontalDivider()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiuixText(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    MiuixText(
                        text = value,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiuixPreviewStatsRow() {
    val colors = MiuixTheme.colorScheme
    val tiles = listOf(
        3 to R.string.superuser,
        2 to R.string.module,
        1 to R.string.kpm_title,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        tiles.forEach { (count, label) ->
            AppCard(
                modifier = Modifier.weight(1f),
                colors = backgroundAwareCardColors(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .padding(11.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    MiuixText(
                        text = count.toString(),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    MiuixText(
                        text = stringResource(label),
                        fontSize = 9.sp,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiuixPreviewLinksCard() {
    val colors = MiuixTheme.colorScheme
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        colors = backgroundAwareCardColors(),
    ) {
        ArrowPreference(
            title = stringResource(R.string.home_support_title),
            startAction = {
                MiuixIcon(
                    imageVector = Icons.Filled.VolunteerActivism,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 6.dp),
                    tint = colors.onBackground,
                )
            },
        )
        HorizontalDivider()
        ArrowPreference(
            title = stringResource(R.string.home_learn_kernelsu),
            startAction = {
                MiuixIcon(
                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 6.dp),
                    tint = colors.onBackground,
                )
            },
        )
    }
}

@Composable
private fun MiuixPreviewBottomBar(spec: ThemePreviewSpec) {
    val colors = MiuixTheme.colorScheme
    if (spec.floatingBottomBar) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            MiuixSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                color = if (spec.floatingBottomBarBlur) {
                    colors.surfaceContainer.copy(alpha = 0.45f)
                } else {
                    colors.surfaceContainer
                },
                contentColor = colors.onSurface,
                border = BorderStroke(0.5.dp, colors.onSurface.copy(alpha = 0.08f)),
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiuixPreviewDestinations.forEachIndexed { index, destination ->
                        val selected = index == 0
                        Row(
                            modifier = Modifier
                                .then(
                                    if (selected) {
                                        Modifier
                                            .clip(CircleShape)
                                            .background(colors.primary)
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MiuixPreviewNavIcon(
                                icon = destination.icon,
                                selected = selected,
                                showBadge = spec.navigationBadge && index == 1,
                            )
                            MiuixText(
                                text = stringResource(destination.label),
                                fontSize = 9.sp,
                                color = if (selected) colors.onPrimary else colors.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    } else {
        NavigationBar(
            color = backgroundAwareColor(colors.surface),
            showDivider = true,
            defaultWindowInsetsPadding = false,
        ) {
            MiuixPreviewDestinations.forEachIndexed { index, destination ->
                NavigationBarItem(
                    selected = index == 0,
                    onClick = {},
                    icon = destination.icon,
                    label = stringResource(destination.label),
                    badge = if (spec.navigationBadge && index == 1) {
                        { MiuixBadge { MiuixText(text = PreviewBadgeCount) } }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun MiuixPreviewNavIcon(
    icon: ImageVector,
    selected: Boolean,
    showBadge: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    val tint = if (selected) colors.onPrimary else colors.onSurface
    if (showBadge) {
        MiuixBadgedBox(
            badge = { MiuixBadge { MiuixText(text = PreviewBadgeCount) } },
        ) {
            MiuixIcon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = tint,
            )
        }
    } else {
        MiuixIcon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = tint,
        )
    }
}

