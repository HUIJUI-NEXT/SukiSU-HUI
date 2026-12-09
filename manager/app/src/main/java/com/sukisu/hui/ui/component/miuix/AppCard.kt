package com.sukisu.hui.ui.component.miuix

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.design.style.borderStroke
import com.sukisu.hui.design.style.cornerSize
import com.sukisu.hui.design.style.tokens
import com.sukisu.hui.ui.theme.backgroundAwareCardColors
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/**
 * A miuix [Card] whose default colors follow the custom background's card opacity.
 *
 * Explicit [colors] are forwarded unchanged.
 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    insideMargin: PaddingValues = CardDefaults.InsideMargin,
    colors: CardColors = backgroundAwareCardColors(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalHuiVisualStyle.current
    val radius = style.tokens().cornerSize(cornerRadius)
    val stroke = style.borderStroke(
        neutral = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f),
        accent = MiuixTheme.colorScheme.primary,
    )
    Card(
        modifier = if (stroke != null) {
            modifier.border(stroke, RoundedCornerShape(radius))
        } else {
            modifier
        },
        cornerRadius = radius,
        insideMargin = insideMargin,
        colors = colors,
        content = content,
    )
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    insideMargin: PaddingValues = CardDefaults.InsideMargin,
    colors: CardColors = backgroundAwareCardColors(),
    pressFeedbackType: PressFeedbackType = PressFeedbackType.None,
    showIndication: Boolean = false,
    holdDownState: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalHuiVisualStyle.current
    val radius = style.tokens().cornerSize(cornerRadius)
    val stroke = style.borderStroke(
        neutral = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f),
        accent = MiuixTheme.colorScheme.primary,
    )
    Card(
        modifier = if (stroke != null) {
            modifier.border(stroke, RoundedCornerShape(radius))
        } else {
            modifier
        },
        cornerRadius = radius,
        insideMargin = insideMargin,
        colors = colors,
        pressFeedbackType = pressFeedbackType,
        showIndication = showIndication,
        holdDownState = holdDownState,
        onClick = onClick,
        onLongPress = onLongPress,
        content = content,
    )
}
