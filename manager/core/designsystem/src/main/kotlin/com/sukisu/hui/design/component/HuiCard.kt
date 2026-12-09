package com.sukisu.hui.design.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sukisu.hui.design.motion.HuiTransitions
import com.sukisu.hui.design.motion.huiPressFeedback
import com.sukisu.hui.design.motion.huiShineSweep
import com.sukisu.hui.design.motion.huiStaggeredEntrance
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.design.style.borderStroke
import com.sukisu.hui.design.style.cornerSize
import com.sukisu.hui.design.style.surfaceColor
import com.sukisu.hui.design.style.titleWeight
import com.sukisu.hui.design.style.tokens
import com.sukisu.hui.design.tokens.HuiAlpha
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSize
import com.sukisu.hui.design.tokens.HuiSpacing

/** How a card separates itself from the surface behind it. */
enum class HuiCardVariant {
    /** Tonal container, no border. The default; reads as "a thing", not "a box". */
    Tinted,

    /** Hairline outline over the page background. Cheapest, for dense lists. */
    Outlined,

    /** Elevated container. Use for the one primary card on a screen, never for lists. */
    Raised,
}

/**
 * The card every screen is built from.
 *
 * Three things changed versus the first-generation card:
 *  - a leading icon badge with its own tint, so a card can be identified by colour and shape
 *    before the text is read;
 *  - an optional status chip in the header, so the header alone carries the answer;
 *  - expand/collapse on the whole header, with the body animating height instead of popping.
 *
 * The card never animates its own size on entrance: only alpha and a 4% scale, both draw-phase,
 * so a list of cards does not re-measure while it settles.
 */
@Composable
fun HuiCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    status: (@Composable () -> Unit)? = null,
    variant: HuiCardVariant = HuiCardVariant.Tinted,
    expanded: Boolean? = null,
    onClick: (() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    var localExpanded by remember { mutableStateOf(true) }
    var sweepTick by remember { mutableStateOf<Int?>(null) }
    val isExpanded = expanded ?: localExpanded
    val canToggle = expanded == null && onClick == null
    val interaction = remember { MutableInteractionSource() }

    // The skin decides how far the card departs from a plain material surface: corner radius,
    // surface opacity and an optional hairline. Every term is neutral under CLASSIC, so the card
    // renders exactly what it rendered before the skins existed.
    val style = LocalHuiVisualStyle.current
    val tokens = style.tokens()
    val shape = RoundedCornerShape(tokens.cornerSize(HuiRadius.card))
    val baseContainer = when (variant) {
        HuiCardVariant.Tinted -> MaterialTheme.colorScheme.surfaceContainerLow
        HuiCardVariant.Outlined -> MaterialTheme.colorScheme.surface
        HuiCardVariant.Raised -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val container = tokens.surfaceColor(baseContainer)
    val styledBorder = style.borderStroke(
        neutral = MaterialTheme.colorScheme.outlineVariant,
        accent = MaterialTheme.colorScheme.primary,
    )
    val border = styledBorder
        ?: if (variant == HuiCardVariant.Outlined) {
            BorderStroke(HuiSize.hairline, MaterialTheme.colorScheme.outlineVariant)
        } else {
            null
        }

    val pressable = onClick != null || canToggle
    val onHeaderClick: () -> Unit = when {
        onClick != null -> ({
            sweepTick = (sweepTick ?: 0) + 1
            onClick()
        })
        canToggle -> ({
            localExpanded = !localExpanded
            sweepTick = (sweepTick ?: 0) + 1
        })
        else -> ({})
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (pressable) Modifier.huiPressFeedback(interaction) else Modifier),
        shape = shape,
        color = container,
        border = border,
    ) {
        Column(
            modifier = Modifier.huiShineSweep(trigger = sweepTick),
        ) {
            HuiCardHeader(
                title = title,
                subtitle = subtitle,
                icon = icon,
                iconTint = iconTint,
                status = status,
                pressable = pressable,
                interaction = interaction,
                onClick = onHeaderClick,
            )

            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn(HuiTransitions.fast()) +
                    expandVertically(HuiTransitions.emphasized()),
                exit = fadeOut(HuiTransitions.fast()) +
                    shrinkVertically(HuiTransitions.fast()),
            ) {
                Column(
                    modifier = Modifier.padding(
                        start = HuiSpacing.l,
                        end = HuiSpacing.l,
                        bottom = HuiSpacing.l,
                    ),
                    content = body,
                )
            }
        }
    }
}

/**
 * Header row. Split out so the card body stays the only thing that grows with content: a card
 * whose header and body share one composable creeps past the length budget as soon as it gains
 * a badge or a second line of subtitle.
 */
@Composable
private fun HuiCardHeader(
    title: String,
    subtitle: String?,
    icon: ImageVector?,
    iconTint: Color,
    status: (@Composable () -> Unit)?,
    pressable: Boolean,
    interaction: MutableInteractionSource,
    onClick: () -> Unit,
) {
    val tokens = LocalHuiVisualStyle.current.tokens()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (pressable) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .defaultMinSize(minHeight = HuiSize.rowHeight)
            .padding(horizontal = HuiSpacing.l, vertical = HuiSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(HuiSize.avatar)
                    .clip(RoundedCornerShape(HuiRadius.inner))
                    .background(iconTint.copy(alpha = HuiAlpha.pressed + 0.02f))
                    .border(
                        HuiSize.hairline,
                        iconTint.copy(alpha = 0.22f),
                        RoundedCornerShape(HuiRadius.inner),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(HuiSize.icon),
                )
            }
            Spacer(Modifier.width(HuiSpacing.m))
        }

        Column(Modifier.weight(1f)) {
            val titleStyle = MaterialTheme.typography.titleSmall
            Text(
                text = title,
                style = tokens.titleWeight(titleStyle.fontWeight)?.let { weight ->
                    titleStyle.copy(fontWeight = weight)
                } ?: titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(HuiSpacing.xs))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (status != null) {
            Spacer(Modifier.width(HuiSpacing.s))
            status()
        }
    }
}

/**
 * A card whose whole point is one number.
 *
 * The value sits on the baseline of the label rather than above it, so a row of tiles lines up
 * like a stat strip instead of a stack of unrelated boxes.
 */
@Composable
fun HuiStatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    footnote: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.huiPressFeedback(interaction) else Modifier,
            ),
        shape = RoundedCornerShape(
            LocalHuiVisualStyle.current.tokens().cornerSize(HuiRadius.card),
        ),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(HuiSpacing.l),
        ) {
            // A 3dp accent bar is enough to tell tiles apart without a coloured background.
            Box(
                modifier = Modifier
                    .width(24.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(HuiRadius.tag))
                    .background(accent),
            )
            Spacer(Modifier.height(HuiSpacing.m))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (footnote != null) {
                Spacer(Modifier.height(HuiSpacing.xs))
                Text(
                    text = footnote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Horizontal capacity bar used for anything that has a ceiling: lease seconds, disk, module count.
 *
 * The fill animates on change and never jumps, so a value that moves while the user is looking
 * at it reads as progress rather than as a glitch.
 */
@Composable
fun HuiMeter(
    fraction: Float,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    track: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    height: androidx.compose.ui.unit.Dp = 6.dp,
) {
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = HuiTransitions.emphasized(),
        label = "huiMeter",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(HuiRadius.tag))
            .background(track),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated)
                .height(height)
                .clip(RoundedCornerShape(HuiRadius.tag))
                .background(accent),
        )
    }
}

/** Grid helper: keeps the stagger index in one place instead of at every call site. */
@Composable
fun Modifier.huiGridEntrance(index: Int): Modifier = this.huiStaggeredEntrance(index)

/** Row of stat tiles with consistent spacing; avoids repeating Arrangement.spacedBy. */
@Composable
fun HuiStatRow(
    modifier: Modifier = Modifier,
    startIndex: Int = 0,
    content: @Composable (Int) -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        var i = startIndex
        repeat(2) {
            Box(Modifier.weight(1f)) { content(i++) }
        }
    }
}
