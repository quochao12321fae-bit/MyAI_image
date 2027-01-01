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

private val palette = listOf(
    Color(0xFFFFA336), Color(0xFFA59890), Color(0xFFE5B563),
    Color(0xFF287FC7), Color(0xFFC46242), Color(0xFFDBAC87),
    Color(0xFFECD2A0), Color(0xFF80DCE4), Color(0xFF4469DA)
)

internal fun DrawScope.drawSystem(g: Galaxy, disk: Path, t: Float, alpha: Float) {
    val sun = Offset(size.width / 2f, g.midY)
    val recovery = g.recovery(t)
    for (p in g.planets) {
        if (p.id == 0) continue
        val extent = Offset(g.axis, g.minor) * p.orbit
        drawOval(Color(0xFFB6D6FF), sun - extent, Size(extent.x * 2, extent.y * 2),
            alpha * .17f * p.brightness, Stroke(density * .55f))
    }
    for (p in g.planets) {
        if (p.lastBurst >= 0f) {
            val elapsed = t - p.lastBurst
            val spread = (1f - exp(-elapsed * 4f)) * (1f - recovery * recovery)
            val start = Offset(p.originX, p.originY)
            val center = start + (Offset(p.x, p.y) - start) * recovery
            repeat(42) { i ->
                val angle = i * 2.39996f + p.id + elapsed * .42f + recovery * recovery * 5f
                val radius = spread * g.axis * (.08f + .46f * (i * .618f % 1f))
                val pos = center + Offset(cos(angle), sin(angle) * (.92f - .5f * recovery)) * radius
                val tint = if (i % 4 == 0) Color(0xFFFFECC6) else palette[p.id]
                drawCircle(tint, density * (.42f + .26f * (i % 4)), pos, alpha * (1f - recovery))
            }
            glow(Offset(p.x,p.y), p.radius * 3f, palette[p.id], alpha * sin(recovery * 3.14f) * .5f)
        }
        drawPlanet(p, disk, t, alpha * p.brightness, sun)
    }
}

private fun DrawScope.drawPlanet(p: Galaxy.Planet, disk: Path, t: Float, a: Float, sun: Offset) {
    val r = p.radius
    if (a < .01f || r < 1f) return
    val c = Offset(p.x, p.y)
    val base = palette[p.id]
    if (p.id == 0) {
        glow(c, r * (3.9f + .16f * sin(t * 2f)), Color(0xFFFF7829), .56f * a)
        glow(c, r * 1.85f, base, a)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFFFEE), Color(0xFFFFE796), base,
            Color(0xFFFF7022)), c, r), r, c, a)
        repeat(36) { i ->
            val angle = i * 2.4f + t * .12f
            val dir = Offset(cos(angle), sin(angle))
            drawLine(base, c + dir * r, c + dir * (r * (1.17f + .14f * sin(i * 7f + t * 2f))),
                r * .08f, alpha = a * .24f)
        }
        drawCircle(Color(0xFFFFEEB7), r, c, a * .83f, Stroke(.85f * density))
        return
    }
    val ice = lerp(base, Color.White, .73f)
    val shade = lerp(base, Color(0xFF180D20), .68f)
    val tilt = if (p.id == 6) -24f else if (p.id == 7) 67f else -9f
    val thetaSun = atan2(sun.y - c.y, sun.x - c.x) - tilt * PI.toFloat() / 180f
    val light = Offset(cos(thetaSun), sin(thetaSun))
    glow(c, r * 1.75f, base, a * .38f)
    rotate(tilt, c) {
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
            if (p.id == 5) {
                drawOval(Color(0xFFAF4928), c + Offset(-.48f, .16f) * r, Size(r * .51f, r * .24f), a)
            }
            if (p.id in 5..8 || p.id == 2) repeat(12) { i ->
                val latitude = (i - 5.5f) / 6f
                val bend = r * .09f * sin(i + t * .6f)
                drawArc(if (i % 3 == 0) shade else ice, 39f, 102f, false,
                    c + Offset(-1.55f * r + bend, (latitude - .55f) * r),
                    Size(3.1f * r, r * 1.1f), alpha = a * (.12f + .045f * (i % 4)),
                    style = Stroke(r * (.046f + .033f * (i % 3))))
            }
            if (p.id in 1..4) repeat(27) { i ->
                val at = c + Offset(sin(i * 3.76f + t * .18f), sin(i * 1.79f)) * (.85f * r)
                val patch = if (p.id == 3) {
                    if (i % 3 == 0) Color.White else Color(0xFF79A864)
                } else shade
                drawCircle(patch, r * (.05f + .035f * (i % 5)), at, a * .65f)
            }
            val lighting = Brush.radialGradient(
                0f to ice, .29f to ice.copy(alpha = .34f), .5f to shade.copy(alpha = .1f),
                .76f to Color(0xD9090A25), 1f to Color(0xFF040517),
                center = c + light * (.7f * r), radius = 1.68f * r)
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
    val color = lerp(palette[b.id], Color(0xFF95DBFF), u)
    val flash = fade * (1f - u * 3.8f).coerceAtLeast(0f)
    glow(center, span * (.17f + u * .5f), color, flash * .86f)
    glow(center, span * .095f, Color.White, flash)
    val flare = Offset(span * .23f, 0f)
    drawLine(Color.White, center - flare, center + flare, density * 1.8f, alpha = flash)
    if (front > 1f) {
        val shell = front * .37f
        drawCircle(Brush.radialGradient(0f to Color.White, .24f to Color(0xFFFFEDAC),
            .64f to Color(0xA6FF843A), 1f to Color.Transparent, center = center, radius = shell),
            shell, center, flash)
    }
    for (i in 0..1) {
        val radius = front * (1f - .12f * i)
        val a = fade * fade * .68f / (i + 1)
        drawCircle(color, radius, center, a * .18f, Stroke(density * 12f))
        drawCircle(if (i == 0) Color.White else color, radius, center, a, Stroke(density * 1.6f))
    }
    repeat(26) { i ->
        val angle = i * 2.39996f + b.start
        val dir = Offset(cos(angle), sin(angle))
        val distance = (.09f + (i * .7548777f % 1f) * .32f) * front
        val end = center + dir * distance
        val spark = if (i % 3 == 0) Color(0xFFFFCB78) else Color(0xFFE0F6FF)
        drawLine(spark, end - dir * (distance * .22f * (1f - u)), end,
            density * (1f + .45f * (i % 3)), StrokeCap.Round, alpha = fade * fade)
        drawCircle(spark, density * (1.2f + i % 4 * .4f), end, fade)
    }
}
