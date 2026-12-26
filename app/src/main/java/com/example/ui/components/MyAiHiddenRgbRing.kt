package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

@Composable
fun MyAiHiddenRgbRing(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition()
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_250, easing = LinearEasing)
        )
    )
    val spectrum = listOf(
        Color(0xFFFF1744),
        Color(0xFFFF9100),
        Color(0xFFFFEA00),
        Color(0xFF00E676),
        Color(0xFF00E5FF),
        Color(0xFF2979FF),
        Color(0xFF651FFF),
        Color(0xFFD500F9),
        Color(0xFFFF1744)
    )
    Canvas(modifier = modifier) {
        val strokeWidth = size.minDimension * 0.105f
        val inset = strokeWidth / 2f
        val diameter = size.minDimension - strokeWidth
        drawArc(
            brush = Brush.sweepGradient(spectrum),
            startAngle = rotation,
            sweepAngle = 315f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(diameter, diameter),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
    }
}
