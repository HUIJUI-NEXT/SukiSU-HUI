package com.hui.agent.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.components.HuiMonogram
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.LocalReduceMotion

@Immutable
private data class Destination(val route: String, val label: String, val icon: ImageVector, val active: ImageVector)

private val mainTabs = listOf(
    Destination("dashboard", "项目", Icons.Outlined.FolderOpen, Icons.Rounded.Folder),
    Destination("chat", "对话", Icons.Outlined.ChatBubbleOutline, Icons.Rounded.ChatBubble),
    Destination("terminal", "终端", Icons.Outlined.Terminal, Icons.Rounded.Terminal),
    Destination("more", "工具", Icons.Outlined.GridView, Icons.Rounded.GridView),
)
internal val topLevelRoutes = mainTabs.map { it.route }.toSet() + moreGroupRoutes
private fun activeRoute(current: String) = if (current in moreGroupRoutes) "more" else current

/** Reserve inset space exactly once; non-root pages keep the entire screen. */
@Composable
internal fun HuiNavigationBar(current: String, onSelect: (String) -> Unit) {
    if (current !in topLevelRoutes) return
    val c = MaterialTheme.colorScheme
    val index = mainTabs.indexOfFirst { it.route == activeRoute(current) }.coerceAtLeast(0)
    val reduced = LocalReduceMotion.current
    val position = animateFloatAsState(index.toFloat(), tween(if (reduced) 0 else HuiMotion.ItemMoveMs,
        easing = HuiMotion.Standard), label = "huiNavIndicator")
    Surface(color = c.surface, contentColor = c.onSurface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalDivider(color = c.outlineVariant.copy(alpha = .55f))
            Box(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                Canvas(Modifier.matchParentSize()) {
                    val step = size.width / mainTabs.size
                    val x = if (layoutDirection == LayoutDirection.Rtl) mainTabs.lastIndex - position.value else position.value
                    val width = minOf(72.dp.toPx(), (step - 6.dp.toPx()).coerceAtLeast(0f))
                    drawRoundRect(c.primaryContainer, Offset((x + .5f) * step - width / 2, 0f), Size(width, size.height), CornerRadius(18.dp.toPx()))
                }
                Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    mainTabs.forEachIndexed { i, tab -> NavTab(tab, i == index, { onSelect(tab.route) }, Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Compact rail for landscape phones and tablets. A short window can scroll the rail. */
@Composable
internal fun HuiNavigationRail(current: String, onSelect: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxHeight().width(88.dp).background(c.surface).verticalScroll(rememberScrollState())
        .padding(horizontal = 8.dp, vertical = 18.dp).selectableGroup(),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HuiMonogram(); Spacer(Modifier.height(4.dp))
        for (item in mainTabs) {
            val selected = activeRoute(current) == item.route
            val target = if (selected) c.primaryContainer else c.surface
            val bg by animateColorAsState(target, tween(if (LocalReduceMotion.current) 0 else HuiMotion.FadeMs), label = "railTint")
            NavTab(item, selected, { onSelect(item.route) }, Modifier.fillMaxWidth().background(bg, HuiShapes.card))
        }
    }
}

@Composable
private fun NavTab(tab: Destination, selected: Boolean, click: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val ms = if (LocalReduceMotion.current) 0 else HuiMotion.ExpandMs
    val ink by animateColorAsState(if (selected) c.onPrimaryContainer else c.onSurfaceVariant, tween(ms), label = "tabColor")
    val scale = animateFloatAsState(if (selected) 1.04f else .95f, tween(ms, easing = HuiMotion.Standard), label = "tabScale")
    Column(modifier.heightIn(min = 58.dp).clip(RoundedCornerShape(18.dp)).selectable(selected, role = Role.Tab, onClick = click)
        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        Icon(if (selected) tab.active else tab.icon, null, Modifier.size(22.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }, tint = ink)
        Text(tab.label, style = MaterialTheme.typography.labelMedium, color = ink)
    }
}
