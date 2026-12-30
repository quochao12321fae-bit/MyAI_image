package com.example.ui.screens

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.SweepGradient
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos

// The clock leaves composition when generation ends. Only drawing reads its value.
@Composable
internal fun generationPhase(active: Boolean): State<Float>? {
    if (!active) return null
    return rememberInfiniteTransition(label = "Generation LEDs").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing)),
        label = "Spectrum"
    )
}

private val spectrum = intArrayOf(
    0xFFFF285C.toInt(), 0xFFFF781D.toInt(), 0xFFFFD22D.toInt(),
    0xFF19D778.toInt(), 0xFF00CFEE.toInt(), 0xFF3077FF.toInt(),
    0xFF8B46FF.toInt(), 0xFFFF31C0.toInt(), 0xFFFF285C.toInt()
)

internal fun Modifier.generationBorder(
    phase: State<Float>?,
    radius: Dp,
    width: Dp = 2.dp
): Modifier {
    if (phase == null) return this
    return drawWithCache {
        val halfW = size.width / 2f
        val halfH = size.height / 2f
        val stroke = width.toPx()
        val inset = stroke / 2f
        val corner = (minOf(radius.toPx(), halfW, halfH) - inset).coerceAtLeast(0f)
        val shader = SweepGradient(0f, 0f, spectrum, null)
        val matrix = Matrix()
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.shader = shader
        }
        val halo = 6.dp.toPx()
        onDrawWithContent {
            drawContent()
            if (halfW <= inset || halfH <= inset) return@onDrawWithContent
            val turn = phase.value
            // Stretch the color wheel to the frame so colors spread across long edges.
            matrix.setRotate(turn * 360f)
            matrix.postScale(halfW / halfH, 1f)
            matrix.postTranslate(halfW, halfH)
            shader.setLocalMatrix(matrix)
            val canvas = drawContext.canvas.nativeCanvas
            pen.strokeWidth = halo
            pen.alpha = (38 + 12 * cos(4 * PI * turn)).toInt()
            canvas.drawRoundRect(inset, inset, size.width - inset, size.height - inset, corner, corner, pen)
            pen.strokeWidth = stroke
            pen.alpha = 255
            canvas.drawRoundRect(inset, inset, size.width - inset, size.height - inset, corner, corner, pen)
        }
    }
}

internal fun Modifier.generationWordmark(phase: State<Float>?, dark: Boolean): Modifier {
    if (phase == null) return this
    // Isolate the text mask so the animated fill never tints the toolbar.
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val period = (size.width * 1.65f).coerceAtLeast(1f)
        val colors = if (dark) spectrum else intArrayOf(
            0xFFE00049.toInt(), 0xFFCE4900.toInt(), 0xFF997000.toInt(),
            0xFF008856.toInt(), 0xFF0084AA.toInt(), 0xFF1655E8.toInt(),
            0xFF7E24E9.toInt(), 0xFFCA008F.toInt(), 0xFFE00049.toInt()
        )
        val stripe = LinearGradient(0f, 0f, period, 0f, colors, null, Shader.TileMode.REPEAT)
        val matrix = Matrix()
        val paint = Paint().apply {
            shader = stripe
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        onDrawWithContent {
            drawContent()
            val turn = phase.value
            matrix.setTranslate(turn * period, 0f)
            stripe.setLocalMatrix(matrix)
            paint.alpha = (243 + 12 * cos(4 * PI * turn)).toInt()
            drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

/** Continuous activity signal. Only the generation card reports sampling progress. */
@Composable
internal fun ModelActivityStrip(phase: State<Float>, description: String) {
    Spacer(
        Modifier.fillMaxWidth().height(3.5.dp)
            .semantics { contentDescription = description }
            .clipToBounds()
            .drawWithCache {
                val width = minOf(size.width * 0.54f, 264.dp.toPx())
                val segment = Size(width, size.height)
                val radius = CornerRadius(size.height / 2f)
                val colors = spectrum.map { Color(it) }
                onDrawBehind {
                    // Three left-to-right passes per 4.2 s color cycle.
                    val turn = phase.value
                    val travel = (turn * 3f) % 1f
                    val left = travel * (size.width + width) - width
                    val position = turn * colors.lastIndex
                    val index = position.toInt().coerceAtMost(colors.lastIndex - 1)
                    drawRoundRect(
                        color = lerp(colors[index], colors[index + 1], position - index),
                        topLeft = Offset(left, 0f),
                        size = segment,
                        cornerRadius = radius
                    )
                }
            }
    )
}
