package com.hui.agent.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp

public enum class HuiGlyphKey {
    Projects, Chat, Terminal, More, Media, Models, Settings, Code, Steps, Details,
    Send, Pause, Resume, Stop, Copy, Check, Chevron, Down, Close, Branch, Plus,
    Wrap, Agent, Clock, Alert, Refresh, Folder, Shield, Diff,
}

/** Decorative glyph. The caller supplies the accessible name on its enclosing control. */
@Composable
public fun HuiGlyph(
    key: HuiGlyphKey,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    val paths = remember(key) { glyphPaths(key) }
    Canvas(modifier.size(24.dp)) {
        val factor = size.minDimension / 24f
        if (factor <= 0f) return@Canvas
        val side = 24f * factor
        translate((size.width - side) / 2f, (size.height - side) / 2f) {
            scale(factor, factor, pivot = Offset.Zero) {
                paths.stroke?.let { drawPath(it, tint, style = GlyphStroke) }
                paths.fill?.let { drawPath(it, tint) }
            }
        }
    }
}

private val GlyphStroke = Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private class GlyphPaths(val stroke: Path? = null, val fill: Path? = null)

private fun glyphPaths(key: HuiGlyphKey): GlyphPaths = when (key) {
    HuiGlyphKey.More -> GlyphPaths(fill = Path().apply {
        disk(5.5f, 12f, 1.45f)
        disk(12f, 12f, 1.45f)
        disk(18.5f, 12f, 1.45f)
    })
    else -> GlyphPaths(stroke = Path().apply {
        when (key) {
            HuiGlyphKey.Projects -> {
                // Folder tab at the left and a folded corner at the right.
                moveTo(5.5f, 4.5f)
                lineTo(9f, 4.5f)
                lineTo(11.5f, 7f)
                lineTo(16.5f, 7f)
                lineTo(21f, 11.5f)
                lineTo(21f, 17.5f)
                cubicTo(21f, 18.6f, 20.1f, 19.5f, 19f, 19.5f)
                lineTo(5.5f, 19.5f)
                cubicTo(4.4f, 19.5f, 3.5f, 18.6f, 3.5f, 17.5f)
                lineTo(3.5f, 6.5f)
                cubicTo(3.5f, 5.4f, 4.4f, 4.5f, 5.5f, 4.5f)
                close()
                pen(16.5f, 7f, 16.5f, 11.5f, 21f, 11.5f)
                pen(7.5f, 12.25f, 13.5f, 12.25f)
                pen(7.5f, 15.75f, 11.5f, 15.75f)
            }
            HuiGlyphKey.Chat -> {
                moveTo(8f, 6f)
                lineTo(5.5f, 6f)
                cubicTo(3.85f, 6f, 2.5f, 7.35f, 2.5f, 9f)
                lineTo(2.5f, 15f)
                cubicTo(2.5f, 16.1f, 3.15f, 17.05f, 4.15f, 17.55f)
                lineTo(4.15f, 20.5f)
                lineTo(8.5f, 18f)
                lineTo(10f, 18f)
                moveTo(20f, 16f)
                lineTo(20f, 19f)
                lineTo(15.25f, 16f)
                lineTo(11f, 16f)
                cubicTo(9.35f, 16f, 8f, 14.65f, 8f, 13f)
                lineTo(8f, 6.5f)
                cubicTo(8f, 4.85f, 9.35f, 3.5f, 11f, 3.5f)
                lineTo(18.5f, 3.5f)
                cubicTo(20.15f, 3.5f, 21.5f, 4.85f, 21.5f, 6.5f)
                lineTo(21.5f, 13f)
                cubicTo(21.5f, 14.2f, 20.95f, 15.35f, 20f, 16f)
                close()
            }
            HuiGlyphKey.Terminal -> {
                box(2.75f, 4.75f, 21.25f, 19.25f, 2.75f)
                pen(7f, 9f, 10.1f, 12f, 7f, 15f)
                pen(12.7f, 15f, 17f, 15f)
            }
            HuiGlyphKey.More -> Unit // Drawn separately as filled dots.
            HuiGlyphKey.Media -> {
                box(3.5f, 4.5f, 20.5f, 19.5f, 2.5f)
                disk(9f, 9.25f, 1.5f)
                pen(3.75f, 17f, 8f, 13f, 11f, 15.5f, 15.5f, 11f, 20.25f, 15.75f)
            }
            HuiGlyphKey.Models -> {
                pen(12f, 3.25f, 20.25f, 7.75f, 12f, 12.25f, 3.75f, 7.75f)
                close()
                pen(3.75f, 12f, 12f, 16.5f, 20.25f, 12f)
                pen(3.75f, 16.25f, 12f, 20.75f, 20.25f, 16.25f)
            }
            HuiGlyphKey.Settings -> {
                // Six teeth; the center ring remains open at the smallest size.
                pen(10.25f, 3.5f, 13.75f, 3.5f, 14.3f, 5.7f, 16.25f, 6.8f,
                    18.45f, 6.25f, 20.2f, 9.3f, 18.55f, 10.95f, 18.55f, 13.05f,
                    20.2f, 14.7f, 18.45f, 17.75f, 16.25f, 17.2f, 14.3f, 18.3f,
                    13.75f, 20.5f, 10.25f, 20.5f, 9.7f, 18.3f, 7.75f, 17.2f,
                    5.55f, 17.75f, 3.8f, 14.7f, 5.45f, 13.05f, 5.45f, 10.95f,
                    3.8f, 9.3f, 5.55f, 6.25f, 7.75f, 6.8f, 9.7f, 5.7f)
                close()
                disk(12f, 12f, 2.8f)
            }
            HuiGlyphKey.Code -> {
                pen(8f, 7f, 3f, 12f, 8f, 17f)
                pen(16f, 7f, 21f, 12f, 16f, 17f)
                pen(14f, 4.75f, 10f, 19.25f)
            }
            HuiGlyphKey.Steps -> {
                disk(6f, 5.5f, 1.5f)
                disk(6f, 12f, 1.5f)
                disk(6f, 18.5f, 1.5f)
                pen(10.5f, 5.5f, 19.5f, 5.5f)
                pen(10.5f, 12f, 16.5f, 12f)
                pen(10.5f, 18.5f, 18f, 18.5f)
            }
            HuiGlyphKey.Details -> {
                disk(12f, 12f, 8.5f)
                disk(12f, 7.75f, 0.25f)
                pen(12f, 11f, 12f, 16.4f)
            }
            HuiGlyphKey.Send -> {
                pen(3.5f, 4.5f, 20.5f, 12f, 3.5f, 19.5f, 6.5f, 12f)
                close()
                pen(6.5f, 12f, 14.25f, 12f)
            }
            HuiGlyphKey.Pause -> {
                pen(9f, 5f, 9f, 19f)
                pen(15f, 5f, 15f, 19f)
            }
            HuiGlyphKey.Resume -> {
                pen(8f, 4.75f, 19f, 12f, 8f, 19.25f)
                close()
            }
            HuiGlyphKey.Stop -> box(6f, 6f, 18f, 18f, 1.6f)
            HuiGlyphKey.Copy -> {
                box(8f, 8f, 20.5f, 20.5f, 2f)
                moveTo(16f, 5.25f)
                cubicTo(15.78f, 4.25f, 15f, 3.5f, 14f, 3.5f)
                lineTo(5.5f, 3.5f)
                cubicTo(4.4f, 3.5f, 3.5f, 4.4f, 3.5f, 5.5f)
                lineTo(3.5f, 14f)
                cubicTo(3.5f, 15f, 4.25f, 15.78f, 5.25f, 16f)
            }
            HuiGlyphKey.Check -> pen(4.5f, 12.25f, 9.5f, 17.25f, 19.5f, 6.75f)
            HuiGlyphKey.Chevron -> pen(9f, 5.5f, 15.5f, 12f, 9f, 18.5f)
            HuiGlyphKey.Down -> pen(5.5f, 9f, 12f, 15.5f, 18.5f, 9f)
            HuiGlyphKey.Close -> {
                pen(6f, 6f, 18f, 18f)
                pen(18f, 6f, 6f, 18f)
            }
            HuiGlyphKey.Branch -> {
                disk(6.5f, 5.5f, 2f)
                disk(6.5f, 18.5f, 2f)
                disk(17.5f, 6.5f, 2f)
                pen(6.5f, 7.5f, 6.5f, 16.5f)
                moveTo(17.5f, 8.5f)
                cubicTo(17.5f, 15.25f, 8.5f, 11f, 6.5f, 16.5f)
            }
            HuiGlyphKey.Plus -> {
                pen(5f, 12f, 19f, 12f)
                pen(12f, 5f, 12f, 19f)
            }
            HuiGlyphKey.Wrap -> {
                pen(3.5f, 5.5f, 20.5f, 5.5f)
                pen(3.5f, 18.5f, 6f, 18.5f)
                moveTo(3.5f, 11f)
                lineTo(17f, 11f)
                cubicTo(22f, 11f, 22f, 18.5f, 17f, 18.5f)
                lineTo(9.5f, 18.5f)
                pen(12.25f, 15.75f, 9.5f, 18.5f, 12.25f, 21.25f)
            }
            HuiGlyphKey.Agent -> {
                // Two open hexagonal tracks with inward elbows that frame the H crossbar.
                pen(9.25f, 4.25f, 4f, 7.25f, 4f, 16.75f, 9.25f, 19.75f,
                    7.25f, 15f, 7.25f, 9f)
                pen(14.75f, 19.75f, 20f, 16.75f, 20f, 7.25f, 14.75f, 4.25f,
                    16.75f, 9f, 16.75f, 15f)
                pen(12f, 9.25f, 14.75f, 12f, 12f, 14.75f, 9.25f, 12f)
                close()
            }
            HuiGlyphKey.Clock -> {
                disk(12f, 12f, 8.5f)
                pen(12f, 7.25f, 12f, 12f, 15.75f, 14f)
            }
            HuiGlyphKey.Alert -> {
                pen(12f, 3.25f, 21f, 19.5f, 3f, 19.5f)
                close()
                pen(12f, 9.25f, 12f, 13f)
                disk(12f, 16.35f, 0.25f)
            }
            HuiGlyphKey.Refresh -> {
                moveTo(20f, 9.75f)
                cubicTo(19f, 6.2f, 15.75f, 3.75f, 12f, 3.75f)
                cubicTo(8.6f, 3.75f, 5.75f, 5.8f, 4.5f, 8.75f)
                pen(20f, 4.75f, 20f, 9.75f, 15f, 9.75f)
                moveTo(4f, 14.25f)
                cubicTo(5f, 17.8f, 8.25f, 20.25f, 12f, 20.25f)
                cubicTo(15.4f, 20.25f, 18.25f, 18.2f, 19.5f, 15.25f)
                pen(4f, 19.25f, 4f, 14.25f, 9f, 14.25f)
            }
            HuiGlyphKey.Folder -> {
                moveTo(3.25f, 7f)
                cubicTo(3.25f, 5.9f, 4.15f, 5f, 5.25f, 5f)
                lineTo(9f, 5f)
                lineTo(11.5f, 7.5f)
                lineTo(18.75f, 7.5f)
                cubicTo(19.85f, 7.5f, 20.75f, 8.4f, 20.75f, 9.5f)
                lineTo(20.75f, 17f)
                cubicTo(20.75f, 18.1f, 19.85f, 19f, 18.75f, 19f)
                lineTo(5.25f, 19f)
                cubicTo(4.15f, 19f, 3.25f, 18.1f, 3.25f, 17f)
                close()
            }
            HuiGlyphKey.Shield -> {
                pen(12f, 3.5f, 19.5f, 6.5f, 19.5f, 11.3f)
                cubicTo(19.5f, 15.25f, 16.6f, 18.65f, 12f, 20.75f)
                cubicTo(7.4f, 18.65f, 4.5f, 15.25f, 4.5f, 11.3f)
                lineTo(4.5f, 6.5f)
                close()
                pen(8.75f, 12f, 11f, 14.25f, 15.25f, 10f)
            }
            HuiGlyphKey.Diff -> {
                box(4f, 3.5f, 20f, 20.5f, 2.25f)
                pen(9f, 8.75f, 15f, 8.75f)
                pen(12f, 5.75f, 12f, 11.75f)
                pen(9f, 15.75f, 15f, 15.75f)
            }
        }
    })
}

private fun Path.pen(x: Float, y: Float, vararg points: Float) {
    moveTo(x, y)
    for (i in points.indices step 2) lineTo(points[i], points[i + 1])
}

private fun Path.box(left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
    addRoundRect(RoundRect(Rect(left, top, right, bottom), CornerRadius(radius)))
}

private fun Path.disk(x: Float, y: Float, radius: Float) {
    addOval(Rect(x - radius, y - radius, x + radius, y + radius))
}
