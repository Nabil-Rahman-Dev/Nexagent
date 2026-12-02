package com.nabil.nexagnet.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nabil.nexagnet.ui.theme.CyberCyan
import com.nabil.nexagnet.ui.theme.DeepIndigo
import com.nabil.nexagnet.ui.theme.ElectricBlue
import com.nabil.nexagnet.ui.theme.NeonViolet
import com.nabil.nexagnet.ui.theme.ObsidianBlack

private val AuroraPink = Color(0xFFEC4899)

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
    val transition = rememberInfiniteTransition(label = "aurora")
    val p1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(30_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "p1"
    )
    val p2 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(41_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "p2"
    )

    Box(modifier = modifier.fillMaxSize().background(ObsidianBlack)) {
        // The gradients are drawn ONCE. Only the layer's translation changes over time (done by the GPU in the
        // graphics layer), so the animation costs almost nothing and never redraws the canvas.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.35f
                    scaleY = 1.35f
                    translationX = (p1 - 0.5f) * size.width * 0.16f
                    translationY = (p2 - 0.5f) * size.height * 0.10f
                }
        ) {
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
            blob(NeonViolet.copy(alpha = 0.34f), w * 0.25f, h * 0.14f, w * 0.80f)
            blob(CyberCyan.copy(alpha = 0.22f), w * 0.80f, h * 0.42f, w * 0.75f)
            blob(ElectricBlue.copy(alpha = 0.26f), w * 0.35f, h * 0.76f, w * 0.85f)
            blob(AuroraPink.copy(alpha = 0.14f), w * 0.78f, h * 0.92f, w * 0.60f)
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
