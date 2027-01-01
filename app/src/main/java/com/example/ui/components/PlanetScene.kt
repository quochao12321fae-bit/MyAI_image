package com.example.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import kotlin.math.*

private fun DrawScope.glow(at: Offset, radius: Float, color: Color, alpha: Float) {
    if (radius < 1f || alpha <= 0f) return
    val light = Brush.radialGradient(listOf(color, color.copy(alpha = .29f), color.copy(alpha = 0f)), at, radius)
    drawCircle(light, radius, at, alpha)
}

internal fun DrawScope.drawSpiral(g: Galaxy, t: Float, top: Float, opacity: Float, dark: Boolean) {
    val depth = size.height - top
    val center = Offset(size.width * .51f, top + depth * .54f)
    val radius = min(size.width * .62f, depth * .84f)
    val time = t * .13f
    val tilt = -.34f + .08f * sin(time)
    val ct = cos(tilt)
    val st = sin(tilt)
    val blue = if (dark) Color(0xFF73BBFF) else Color(0xFF3242BC)
    val purple = if (dark) Color(0xFFD393FF) else Color(0xFF8927AF)
    val gold = if (dark) Color(0xFFFFD7A5) else Color(0xFFED8B32)
    glow(center, radius * .66f, purple, opacity * .28f)
    for ((i, particle) in g.dust.withIndex()) {
        val d = particle.distance
        val angle = particle.angle + time
        val u = radius * d * cos(angle)
        val v = radius * (.41f * d * sin(angle) + particle.scatter)
        val x = center.x + u * ct - v * st
        val y = center.y + u * st + v * ct
        val warp = g.displacement(x, y, t, density)
        val p = Offset(x + .6f * warp, y + warp)
        val color = when {
            d < .2f -> gold
            i % 4 == 0 -> purple
            i % 5 == 0 && dark -> Color.White
            else -> blue
        }
        val a = opacity * (.66f + .23f * sin(i + t * 1.7f)) * (1f - .48f * d)
        if (i % 8 == 0) drawCircle(color, radius * .047f, p, a * .055f)
        drawCircle(color, particle.size * density, p, a)
    }
    glow(center, radius * .23f, gold, opacity * .76f)
    glow(center, radius * .075f, Color.White, opacity)
}

internal fun DrawScope.drawPlanet(p: Galaxy.Planet, disk: Path, t: Float, a: Float) {
    val r = p.radius
    if (a < .01f || r < 1f) return
    val c = Offset(p.x, p.y)
    val base = Color.hsv(p.hue, .74f, .97f)
    val ice = Color.hsv((p.hue + 28f) % 360f, .26f, 1f)
    val shade = Color.hsv((p.hue + 330f) % 360f, .84f, .34f)
    glow(c, r * 1.75f, base, a * .38f)
    rotate(if (p.id % 3 == 0) -24f else 19f, c) {
        fun belt(front: Boolean) {
            if (!p.ring) return
            for (j in 0..4) {
                val rx = r * (1.32f + j * .16f)
                val ry = rx * .27f
                drawArc(if (j == 3) base else ice, if (front) 0f else 180f, 180f, false,
                    c - Offset(rx, ry), Size(2 * rx, 2 * ry),
                    alpha = a * if (j == 2) .14f else .56f, style = Stroke(r * .052f))
            }
            repeat(86) { i ->
                val f = (i * .618034f) % 1f
                val theta = i * 2.01f + t * (.63f - .28f * f)
                val depth = sin(theta)
                if ((depth >= 0f) == front) {
                    val orbit = r * (1.29f + .79f * f)
                    val at = c + Offset(cos(theta), depth * .27f) * orbit
                    drawCircle(if (i % 3 == 0) ice else base, r * (.014f + .011f * (i % 4)), at, a)
                }
            }
        }
        belt(false)
        disk.reset()
        disk.addOval(Rect(c, r))
        clipPath(disk) {
            drawCircle(base, r, c, a)
            repeat(12) { i ->
                val latitude = (i - 5.5f) / 6f
                val bend = r * .09f * sin(i + t * .6f)
                drawArc(if (i % 3 == 0) shade else ice, 39f, 102f, false,
                    c + Offset(-1.55f * r + bend, (latitude - .55f) * r),
                    Size(3.1f * r, r * 1.1f), alpha = a * (.12f + .045f * (i % 4)),
                    style = Stroke(r * (.046f + .033f * (i % 3))))
            }
            val lighting = Brush.radialGradient(
                0f to ice, .29f to ice.copy(alpha = .34f), .5f to shade.copy(alpha = .1f),
                .76f to Color(0xD9090A25), 1f to Color(0xFF040517),
                center = c - Offset(.46f, .53f) * r, radius = 1.68f * r)
            drawCircle(lighting, r, c, a)
        }
        drawCircle(ice, r, c, a * .56f, Stroke(.65f * density))
        belt(true)
    }
}

internal fun DrawScope.drawSupernova(b: Galaxy.Burst, t: Float, span: Float, opacity: Float) {
    val u = b.age(t)
    val center = Offset(b.x, b.y)
    val fade = opacity * (1f - u)
    val front = b.front(t, span)
    val color = Color.hsv((b.hue + 110f * u) % 360f, .62f, 1f)
    val flash = fade * (1f - u * 3.8f).coerceAtLeast(0f)
    glow(center, span * (.28f + u), color, flash * .86f)
    glow(center, span * .18f, Color.White, flash)
    val flare = Offset(span * .42f, 0f)
    drawLine(Color.White, center - flare, center + flare, density * 1.8f, alpha = flash)
    for (i in 0..2) {
        val radius = front * (1f - .12f * i)
        val a = fade * fade / (i + 1)
        drawCircle(color, radius, center, a * .18f, Stroke(density * 12f))
        drawCircle(if (i == 0) Color.White else color, radius, center, a, Stroke(density * 1.6f))
    }
    repeat(56) { i ->
        val angle = i * 2.39996f + b.start
        val dir = Offset(cos(angle), sin(angle))
        val distance = (.09f + (i * .7548777f % 1f) * .64f) * front
        val end = center + dir * distance
        val spark = Color.hsv((b.hue + i * 39f + u * 160f) % 360f, .69f, 1f)
        drawLine(spark, end - dir * (distance * .22f * (1f - u)), end,
            density * (1f + .45f * (i % 3)), StrokeCap.Round, alpha = fade * fade)
        drawCircle(spark, density * (1.2f + i % 4 * .4f), end, fade)
    }
}
