package com.sukisu.hui.design.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sukisu.hui.design.tokens.HuiAlpha
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSize
import com.sukisu.hui.design.tokens.HuiState

enum class HuiStatusTone { Granted, Denied, Pending, Inactive, Info }

private fun HuiStatusTone.color(): Color = when (this) {
    HuiStatusTone.Granted -> HuiState.granted
    HuiStatusTone.Denied -> HuiState.denied
    HuiStatusTone.Pending -> HuiState.pending
    HuiStatusTone.Inactive -> HuiState.inactive
    HuiStatusTone.Info -> HuiState.info
}

private fun HuiStatusTone.container(): Color = when (this) {
    HuiStatusTone.Granted -> HuiState.grantedContainer
    HuiStatusTone.Denied -> HuiState.deniedContainer
    HuiStatusTone.Pending -> HuiState.pendingContainer
    HuiStatusTone.Inactive -> HuiState.inactiveContainer
    HuiStatusTone.Info -> Color(0x263D5AFE)
}

/**
 * Status is never encoded by color alone: a dot carries the shape, the label carries the meaning.
 */
@Composable
fun HuiStatusPill(
    text: String,
    tone: HuiStatusTone,
    modifier: Modifier = Modifier,
    showDot: Boolean = true,
) {
    Box(
        modifier = modifier
            .background(tone.container(), RoundedCornerShape(HuiRadius.small))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showDot) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(tone.color(), CircleShape),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = tone.color(),
            )
        }
    }
}

/** Live status dot with optional breathing; static when motion is off. */
@Composable
fun HuiPulseDot(
    color: Color,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = HuiSize.dot,
    contentDescription: String? = null,
) {
    val alpha = huiPulseAlpha(active = active)
    Box(
        modifier = modifier
            .size(size)
            .alpha(if (active) alpha else HuiAlpha.secondary)
            .background(color, CircleShape)
            .let { m ->
                if (contentDescription != null) {
                    m.semantics { this.contentDescription = contentDescription }
                } else {
                    m
                }
            },
    )
}
