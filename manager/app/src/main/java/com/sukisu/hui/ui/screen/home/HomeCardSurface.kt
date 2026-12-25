package com.sukisu.hui.ui.screen.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.design.style.borderStroke
import com.sukisu.hui.design.style.cornerSize
import com.sukisu.hui.design.style.tokens
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.theme.backgroundAwareColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class HomeCardTone {
    Neutral,
    Secondary,
}

@Composable
internal fun HomeCardSurface(
    modifier: Modifier = Modifier,
    tone: HomeCardTone = HomeCardTone.Neutral,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val isMiuix = LocalUiMode.current == UiMode.Miuix
    val material = MaterialTheme.colorScheme
    val miuix = MiuixTheme.colorScheme
    val accent = if (isMiuix) miuix.primary else material.primary
    val foreground = if (isMiuix) miuix.onSurface else material.onSurface
    val base = when (tone) {
        HomeCardTone.Neutral -> if (isMiuix) miuix.surfaceContainer else material.surfaceContainerHigh
        HomeCardTone.Secondary -> if (isMiuix) miuix.secondaryContainer else material.secondaryContainer
    }
    val neutralOutline = if (isMiuix) miuix.outline else material.outlineVariant
    val style = LocalHuiVisualStyle.current
    val shape = RoundedCornerShape(style.tokens().cornerSize(HuiRadius.card))
    val border: BorderStroke? = style.borderStroke(neutralOutline, accent)
    val semanticsDescription = contentDescription?.takeIf { it.isNotBlank() }
    val resolvedModifier = modifier
        .fillMaxWidth()
        .then(
            semanticsDescription?.let { description ->
                Modifier.semantics { this.contentDescription = description }
            } ?: Modifier,
        )

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = resolvedModifier,
            shape = shape,
            color = backgroundAwareColor(base),
            contentColor = foreground,
            border = border,
        ) {
            Box(content = content)
        }
    } else {
        Surface(
            modifier = resolvedModifier,
            shape = shape,
            color = backgroundAwareColor(base),
            contentColor = foreground,
            border = border,
        ) {
            Box(content = content)
        }
    }
}
