package com.sukisu.hui.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Security
import com.sukisu.hui.ui.component.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sukisu.hui.design.motion.huiStaggeredEntrance
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.design.style.borderStroke
import com.sukisu.hui.design.style.cornerSize
import com.sukisu.hui.design.style.tokens
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.theme.backgroundAwareColor
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.customText
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun HomeDashboardActions(state: HomeUiState, actions: HomeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
        if (state.ksuVersion != null || state.isPreviewMode || state.superuserCount != null || state.moduleCount != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
                DashboardActionCard(
                    title = customText(CustomTextKey.HOME_STATS_SUPERUSER),
                    value = state.superuserCount?.toString(),
                    icon = Icons.Rounded.Security,
                    onClick = actions.onSuperuserClick,
                    modifier = Modifier.weight(1f).huiStaggeredEntrance(0),
                )
                DashboardActionCard(
                    title = customText(CustomTextKey.HOME_STATS_MODULE),
                    value = state.moduleCount?.toString(),
                    icon = Icons.Rounded.Extension,
                    onClick = actions.onModuleClick,
                    modifier = Modifier.weight(1f).huiStaggeredEntrance(1),
                    alternate = true,
                )
            }
        }
        DashboardActionCard(
            title = customText(CustomTextKey.PAGE_THEME_STORE),
            value = null,
            icon = Icons.Rounded.Storefront,
            onClick = actions.onOpenThemeStore,
            modifier = Modifier.fillMaxWidth(),
            compact = true,
        )
        // Minecraft 启动器：与上面两张卡同一节奏，但对齐的是另一个应用而不是另一个页面。
        GameLauncherCard()
    }
}

@Composable
private fun DashboardActionCard(
    title: String,
    value: String?,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier,
    alternate: Boolean = false,
    compact: Boolean = false,
) {
    val material = MaterialTheme.colorScheme
    val miuix = MiuixTheme.colorScheme
    val isMiuix = LocalUiMode.current == UiMode.Miuix
    val accent = if (isMiuix) miuix.primary else material.primary
    val foreground = if (isMiuix) miuix.onSurface else material.onSurface
    val neutral = if (isMiuix) miuix.onSurfaceVariantSummary else material.outlineVariant
    val base = when {
        isMiuix && alternate -> miuix.secondaryContainer
        isMiuix -> miuix.surfaceContainer
        alternate -> material.secondaryContainer
        else -> material.surfaceContainerHigh
    }
    val style = LocalHuiVisualStyle.current
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(style.tokens().cornerSize(HuiRadius.card)),
        color = backgroundAwareColor(base),
        contentColor = foreground,
        border = style.borderStroke(neutral, accent),
    ) {
        if (compact) {
            Row(
                modifier = Modifier.padding(HuiSpacing.cardPadding),
                horizontalArrangement = Arrangement.spacedBy(HuiSpacing.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DashboardIcon(icon, accent)
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = accent)
            }
        } else {
            Column(
                modifier = Modifier.heightIn(min = 126.dp).padding(HuiSpacing.cardPadding),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DashboardIcon(icon, accent)
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp), tint = accent)
                }
                Text(value ?: "—", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun DashboardIcon(icon: ImageVector, accent: Color) {
    Box(
        modifier = Modifier.size(36.dp).background(accent.copy(alpha = 0.13f), RoundedCornerShape(HuiRadius.small)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = accent)
    }
}
