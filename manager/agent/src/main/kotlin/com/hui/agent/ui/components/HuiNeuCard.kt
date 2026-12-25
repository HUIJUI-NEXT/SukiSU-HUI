package com.hui.agent.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CardElevation
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.theme.HuiShapes

/** Signature-compatible with the previous Material card, now on the Orbit elevation system. */
@Composable
private fun panelColors() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)

@Composable
private fun panelBorder() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .62f))

@Composable
private fun HuiPanel(
    modifier: Modifier, colors: CardColors, border: BorderStroke?,
    onClick: (() -> Unit)?, enabled: Boolean, interactionSource: MutableInteractionSource?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val soft = colors.containerColor == MaterialTheme.colorScheme.surfaceContainerLow ||
        colors.containerColor == MaterialTheme.colorScheme.surfaceContainer
    val base = modifier.orbitSurface(if (soft) OrbitSurface.Soft else OrbitSurface.Raised, 20.dp)
    val clickable = if (onClick != null) base.clickable(
        interactionSource = interactionSource ?: androidx.compose.runtime.remember { MutableInteractionSource() },
        indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick,
    ) else base
    Column(clickable) {
        CompositionLocalProvider(LocalContentColor provides colors.contentColor) { Column(content = content) }
    }
}

@Composable
fun HuiNeuCard(
    modifier: Modifier = Modifier, shape: Shape = HuiShapes.card, colors: CardColors = panelColors(),
    elevation: CardElevation = CardDefaults.cardElevation(), border: BorderStroke? = panelBorder(),
    content: @Composable ColumnScope.() -> Unit,
) = HuiPanel(modifier, colors, border, null, true, null, content)

@Composable
fun HuiNeuCard(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, shape: Shape = HuiShapes.card,
    colors: CardColors = panelColors(), elevation: CardElevation = CardDefaults.cardElevation(),
    border: BorderStroke? = panelBorder(), interactionSource: MutableInteractionSource? = null,
    content: @Composable ColumnScope.() -> Unit,
) = HuiPanel(modifier, colors, border, onClick, enabled, interactionSource, content)
