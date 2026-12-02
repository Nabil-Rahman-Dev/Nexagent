package com.nabil.nexagnet.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nabil.nexagnet.ui.theme.CyberCyan
import com.nabil.nexagnet.ui.theme.DeepIndigo
import com.nabil.nexagnet.ui.theme.ElectricBlue
import com.nabil.nexagnet.ui.theme.NeonViolet
import com.nabil.nexagnet.ui.theme.ObsidianBlack

private val AuroraPink = Color(0xFFEC4899)

/** 0 -> 1 -> 0 triangle wave with period 2 (x in "half cycles"). */
private fun triangleWave(x: Double): Float {
    val f = x % 2.0
    return (if (f < 1.0) f else 2.0 - f).toFloat()
}

/**
 * Deep-space backdrop with slowly drifting colour blobs. Everything drawn on top that uses [glass]
 * is translucent, so these colours glow through it - that is what makes the glass effect read.
 * Values are read only in the draw phase, so the animation never triggers recomposition.
 */
@Composable
fun GlassBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    // Slow drift: updating ~15 times a second (instead of every frame) cuts the GPU work of this
    // full-screen backdrop by ~4x and is not visible on movements that take 16-22 seconds per cycle.
    var p1 by remember { mutableFloatStateOf(0f) }
    var p2 by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (now - last >= 66_000_000L) {
                    last = now
                    val t = now / 1_000_000_000.0
                    p1 = triangleWave(t / 16.0)
                    p2 = triangleWave(t / 22.0)
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(ObsidianBlack)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                Brush.verticalGradient(
                    listOf(Color(0xFF070B1A), Color(0xFF0B1230), Color(0xFF060913))
                )
            )
            fun blob(color: Color, cx: Float, cy: Float, r: Float) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color, Color.Transparent),
                        center = Offset(cx, cy),
                        radius = r
                    ),
                    radius = r,
                    center = Offset(cx, cy)
                )
            }
            blob(NeonViolet.copy(alpha = 0.34f), w * (0.10f + 0.55f * p1), h * (0.10f + 0.12f * p2), w * 0.80f)
            blob(CyberCyan.copy(alpha = 0.22f), w * (0.95f - 0.55f * p2), h * (0.38f + 0.14f * p1), w * 0.75f)
            blob(ElectricBlue.copy(alpha = 0.26f), w * (0.20f + 0.40f * p2), h * (0.72f + 0.10f * p1), w * 0.85f)
            blob(AuroraPink.copy(alpha = 0.14f), w * (0.85f - 0.35f * p1), h * (0.92f - 0.10f * p2), w * 0.60f)
        }
        content()
    }
}

/**
 * Frosted-glass surface: translucent gradient fill, a soft specular highlight on the top edge and a
 * bright-to-faint rim light. Optional [accent] tints the rim with the brand colour.
 */
fun Modifier.glass(
    radius: Dp = 20.dp,
    accent: Color? = null,
    fillAlpha: Float = 0.10f
): Modifier {
    val shape = RoundedCornerShape(radius)
    val rim = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = 0.40f),
            Color.White.copy(alpha = 0.07f),
            (accent ?: Color.White).copy(alpha = if (accent != null) 0.45f else 0.14f)
        )
    )
    return this
        .clip(shape)
        .background(
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = fillAlpha + 0.04f),
                    Color.White.copy(alpha = fillAlpha * 0.35f)
                )
            ),
            shape
        )
        .drawBehind {
            // soft light sheen across the upper half
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                    endY = size.height * 0.55f
                ),
                cornerRadius = CornerRadius(radius.toPx(), radius.toPx())
            )
        }
        .border(1.dp, rim, shape)
}

/** Slim glass strip for bars (top bar / navigation). */
fun Modifier.glassBar(edgeOnTop: Boolean): Modifier = this
    .background(Color.White.copy(alpha = 0.06f))
    .drawBehind {
        val y = if (edgeOnTop) 0f else size.height
        drawLine(
            color = Color.White.copy(alpha = 0.16f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1.dp.toPx()
        )
    }

internal val GlassIndicator = DeepIndigo.copy(alpha = 0.55f)
