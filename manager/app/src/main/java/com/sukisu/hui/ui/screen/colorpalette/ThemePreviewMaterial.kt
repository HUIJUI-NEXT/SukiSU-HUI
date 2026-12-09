package com.sukisu.hui.ui.screen.colorpalette

import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.design.tokens.HuiRadius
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
internal fun MaterialPreviewScreen(spec: ThemePreviewSpec, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        MaterialPreviewTopBar(spec)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .padding(top = 4.dp, start = 14.dp, end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (spec.homeLayout == HomeLayout.IMMERSIVE) {
                MaterialPreviewImmersiveStatus(spec)
            } else {
                MaterialPreviewHeroCard(spec)
            }
            MaterialPreviewStatsRow()
            MaterialPreviewNoticeCard()
            MaterialPreviewLinksCard()
            MaterialPreviewSpecCard()
            Spacer(Modifier.weight(1f))
        }
        MaterialPreviewBottomBar(spec)
    }
}

@Composable
private fun MaterialPreviewTopBar(spec: ThemePreviewSpec) {
    val colors = MaterialTheme.colorScheme
    LargeFlexibleTopAppBar(
        title = { MaterialText(spec.customHomeTitle.ifBlank { stringResource(R.string.app_name) }) },
        expandedHeight = 104.dp,
        collapsedHeight = 56.dp,
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = expressiveTopAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
        ),
        actions = {
            MaterialIcon(
                imageVector = Icons.Rounded.RestartAlt,
                contentDescription = null,
                modifier = Modifier
                    .padding(end = 16.dp)
                    .size(22.dp),
                tint = colors.onSurface,
            )
        },
    )
}

@Composable
private fun MaterialPreviewHeroCard(spec: ThemePreviewSpec) {
    val colors = MaterialTheme.colorScheme
    val cardImagePainter = spec.homeCardImagePath.takeIf { it.isNotEmpty() }?.let { path ->
        rememberAsyncImagePainter(
            model = ImageRequest.Builder(LocalContext.current)
                .data(File(path))
                .crossfade(true)
                .build(),
            contentScale = ContentScale.Crop,
        )
    }

    val heroShape = RoundedCornerShape(26.dp)
    MaterialSurface(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(heroShape)
            .then(
                if (cardImagePainter != null) {
                    Modifier.drawPainterCover(cardImagePainter)
                } else {
                    Modifier
                }
            ),
        shape = heroShape,
        color = if (cardImagePainter != null) Color.Transparent else backgroundAwareColor(colors.primary),
    ) {
        BoxWithConstraints(
            modifier = if (spec.homeCardImagePath.isNotEmpty() && spec.hideHomeCardDecoration) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawHeroRings(colors.onPrimary.copy(alpha = 0.16f)) }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusTagMaterial(
                        label = "LKM",
                        backgroundColor = colors.onPrimary,
                        contentColor = colors.primary,
                    )
                    StatusTagMaterial(
                        label = stringResource(R.string.home_lkm_custom),
                        backgroundColor = colors.tertiaryContainer,
                        contentColor = colors.onTertiaryContainer,
                    )
                }
                Column {
                    if (!(spec.homeCardImagePath.isNotEmpty() && spec.hideHomeCardText)) {
                        MaterialText(
                            text = stringResource(R.string.home_working),
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Black,
                        )
                        MaterialText(
                            text = BuildConfig.VERSION_NAME,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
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
private fun MaterialPreviewImmersiveStatus(spec: ThemePreviewSpec) {
    val colors = MaterialTheme.colorScheme
    val scale = HomeStatusStyle.coerceScale(spec.homeStatusScale)
    val widthFraction = HomeStatusStyle.coerceWidth(spec.homeStatusWidthFraction)
    val pillScale = HomeStatusStyle.coercePillScale(spec.homePillScale)
    val showImage = shouldShowHomeCardImage(
        path = spec.homeCardImagePath,
        hasCustomBackground = spec.backgroundPath.isNotEmpty(),
        showWithoutBackground = spec.showHomeCardImageWithoutBackground,
    )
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
        MaterialSurface(
                modifier = Modifier
                    .heightIn(min = HomeStatusStyle.PillTouchTarget),
                shape = CircleShape,
                color = backgroundAwareColor(colors.surfaceContainer, backgroundAlpha = 0.9f),
                contentColor = colors.onSurface,
                border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.18f)),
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
                            .background(colors.primary)
                    )
                    MaterialText(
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
                    MaterialText(
                        text = "LKM · ${BuildConfig.VERSION_NAME}",
                        fontSize = HomeStatusStyle.pillSp(HomeStatusStyle.META_SIZE_SP, pillScale),
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariant,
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
                    .border(1.dp, colors.outline.copy(alpha = 0.24f), bannerShape)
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

private fun DrawScope.drawHeroRings(color: Color) {
    val center = Offset(size.width - 26.dp.toPx(), 26.dp.toPx())
    val stroke = 1.5.dp.toPx()
    drawCircle(color = color, radius = 84.dp.toPx(), center = center, style = Stroke(stroke))
    drawCircle(
        color = color,
        radius = 60.dp.toPx(),
        center = center,
        style = Stroke(
            stroke,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx())),
        ),
    )
    drawCircle(color = color, radius = 36.dp.toPx(), center = center, style = Stroke(stroke))
    drawCircle(color = color, radius = 10.dp.toPx(), center = center)
}

@Composable
private fun MaterialPreviewStatsRow() {
    val colors = MaterialTheme.colorScheme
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
            MaterialSurface(
                modifier = Modifier
                    .weight(1f)
                    .height(72.dp),
                shape = RoundedCornerShape(HuiRadius.button),
                color = backgroundAwareColor(colors.surfaceBright),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(11.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    MaterialText(
                        text = count.toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    MaterialText(
                        text = stringResource(label),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun MaterialPreviewNoticeCard() {
    val colors = MaterialTheme.colorScheme
    MaterialSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HuiRadius.card),
        color = backgroundAwareColor(colors.tertiaryContainer),
        contentColor = colors.onTertiaryContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MaterialText(
                text = stringResource(R.string.home_lkm_update_available),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun MaterialPreviewSpecCard() {
    val colors = MaterialTheme.colorScheme
    val rows = listOf(
        stringResource(R.string.home_manager_version) to BuildConfig.VERSION_NAME,
        stringResource(R.string.home_kernel) to PreviewKernelVersion,
        stringResource(R.string.home_selinux_status) to stringResource(R.string.selinux_status_enforcing),
        stringResource(R.string.home_seccomp_status) to stringResource(R.string.seccomp_status_filter),
    )
    MaterialSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HuiRadius.card),
        color = backgroundAwareColor(colors.surfaceBright),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
            rows.forEachIndexed { index, (label, value) ->
                if (index > 0) {
                    MaterialDivider()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MaterialText(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.weight(1f))
                    MaterialText(
                        text = value,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun MaterialPreviewLinksCard() {
    SegmentedColumn(modifier = Modifier.fillMaxWidth()) {
        item {
            SegmentedListItem(
                headlineContent = { MaterialText(stringResource(R.string.home_support_title)) },
                leadingContent = {
                    IconTile(Icons.Filled.VolunteerActivism, null)
                },
                trailingContent = {
                    MaterialIcon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                    )
                },
            )
        }
        item {
            SegmentedListItem(
                headlineContent = { MaterialText(stringResource(R.string.home_learn_kernelsu)) },
                leadingContent = {
                    IconTile(Icons.AutoMirrored.Filled.MenuBook, null)
                },
                trailingContent = {
                    MaterialIcon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                    )
                },
            )
        }
    }
}

@Composable
private fun MaterialPreviewBottomBar(spec: ThemePreviewSpec) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        MaterialSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = backgroundAwareColor(colors.surfaceContainerHighest),
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MaterialPreviewDestinations.forEachIndexed { index, destination ->
                    val selected = index == 0
                    Row(
                        modifier = Modifier
                            .then(
                                if (selected) {
                                    Modifier
                                        .clip(CircleShape)
                                        .background(colors.primary)
                                        .padding(horizontal = 12.dp)
                                } else {
                                    Modifier.padding(horizontal = 10.dp)
                                }
                            )
                            .height(38.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MaterialPreviewNavIcon(
                            icon = if (selected) destination.selectedIcon else destination.unselectedIcon,
                            selected = selected,
                            showBadge = spec.navigationBadge && index == 1,
                        )
                        if (selected) {
                            MaterialText(
                                text = stringResource(destination.label),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = colors.onPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialPreviewNavIcon(
    icon: ImageVector,
    selected: Boolean,
    showBadge: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (selected) colors.onPrimary else colors.onSurfaceVariant
    val iconContent: @Composable () -> Unit = {
        MaterialIcon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = tint,
        )
    }
    if (showBadge) {
        BadgedBox(
            badge = { Badge { MaterialText(text = PreviewBadgeCount) } },
        ) {
            iconContent()
        }
    } else {
        iconContent()
    }
}
