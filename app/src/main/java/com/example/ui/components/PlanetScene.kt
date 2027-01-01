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

internal fun DrawScope.drawSpiral(g: Galaxy, t: Float, opacity: Float) {
    val u = g.collapse
    val focus = Offset(size.width * .5f, g.midY)
    val center = Offset(size.width * .44f, size.height * .34f)
    val radius = max(size.width * .96f, size.height * .62f)
    val ct = cos(-.64f)
    val st = sin(-.64f)
    val cobalt = Color(0xFF799FE7)
    val pearl = Color(0xFFFFDEB6)
    val nebula = Color(0xFF967ACA)
    val arm = Color(0xFFBBD8FF)
    val corePull = smoothPhase(u, .16f, .63f)
    val core = center + (focus - center) * corePull
    val coreRadius = radius * (1f - corePull)
    glow(core, coreRadius * .86f, cobalt, opacity * .20f)
    glow(core, coreRadius * .39f, nebula, opacity * .22f)
    // Fixed samples form a loose outer star field and two logarithmic arms.
    for ((i, particle) in g.dust.withIndex()) {
        val d = particle.distance
        val distant = i % 5 == 0
        val angle = particle.angle + t * (.027f + .024f * (1f - d))
        val major = radius * d * cos(angle)
        val minor = radius * (.42f * d * sin(angle) + particle.scatter)
        val x = if (distant) size.width * (.5f + particle.scatterX) else center.x + major * ct - minor * st
        val y = if (distant) size.height * (.5f + particle.scatterY) else center.y + major * st + minor * ct
        val warp = if (g.bursts.isEmpty()) 0f else g.displacement(x, y, t, density)
        var pos = Offset(x + .55f * warp, y + warp)
        val pull = smoothPhase(u, .12f + d * .19f, .54f + d * .32f)
        var trail = Offset.Zero
        if (pull > 0f) {
            if (pull >= 1f) continue
            val v = pos - focus
            val turn = pull * pull * (6.4f + d * 3f)
            val c = cos(turn)
            val s = sin(turn)
            val vec = Offset(v.x * c - v.y * s, v.x * s + v.y * c) * (1f - pull)
            pos = focus + vec
            trail = Offset(-vec.y, vec.x) * (.13f * pull)
        }
        val tint = when {
            !distant && d < .21f -> pearl
            i % 7 == 0 -> nebula
            i % 4 == 0 -> Color.White
            i % 3 == 0 -> cobalt
            else -> arm
        }
        val a = opacity * (.68f + .19f * sin(i + t * .83f)) * (1f - .38f * d)
        if (!distant && i % 6 == 0) {
            val cloud = radius * (.013f + particle.size * .026f) * (1f - pull)
            drawCircle(tint, cloud, pos, a * .042f)
            drawCircle(tint, cloud * .47f, pos, a * .069f)
        }
        if (pull > .05f) drawLine(tint, pos - trail, pos, density * .57f, alpha = a * .52f)
        if (i % 83 == 0) glow(pos, density * 5f, tint, a * .65f)
        drawCircle(tint, particle.size * density, pos, a)
    }
    glow(core, coreRadius * .19f, pearl, opacity * .56f)
    glow(core, coreRadius * .058f, Color.White, opacity * .87f)
}

internal fun DrawScope.drawEventHorizon(g: Galaxy, t: Float, opacity: Float) {
    val u = g.collapse
    val c = Offset(size.width * .5f, g.midY)
    val flash = 1f - smoothPhase(u, .035f, .19f)
    glow(c, g.axis * .72f, Color(0xFFFFC37C), flash * .87f)
    glow(c, g.axis * .27f, Color.White, flash)
    val r = g.axis * .245f * smoothPhase(u, .045f, .28f) * (1f - smoothPhase(u, .79f, .98f))
    if (r < 1f) return
    val amber = Color(0xFFFF9D47)
    val whiteHot = Color(0xFFFFF1C6)
    glow(c, r * 3.6f, amber, opacity * .36f)
    rotate(-14f, c) {
        fun disk(front: Boolean) {
            repeat(19) { i ->
                val a = r * (1.16f + .107f * i)
                val b = a * .17f
                val tint = lerp(whiteHot, Color(0xFFE46125), i / 19f)
                val k = opacity * (.50f + .17f * sin(i * 12f + t * 4f)) * (1f - i / 20f)
                drawArc(tint, if (front) 0f else 180f, 180f, false,
                    c - Offset(a,b), Size(a * 2, b * 2), alpha = k, style = Stroke(.079f * r))
                if (!front) {
                    val lens = r * (1.04f + .026f * i)
                    drawArc(tint, 183f, 174f, false, c - Offset(lens, lens),
                        Size(lens * 2, lens * 2), alpha = k * .83f, style = Stroke(.033f * r))
                }
            }
        }
        disk(false)
        drawCircle(Color.Black, r, c, opacity)
        drawCircle(whiteHot, r, c, opacity, Stroke(.035f * r))
        disk(true)
        glow(c - Offset(r * 1.15f, 0f), r * .82f, whiteHot, opacity * .55f)
    }
}

private fun DrawScope.drawDebris(g: Galaxy, t: Float, opacity: Float) {
    val focus = Offset(size.width * .5f, g.midY)
    for (i in 0 until 56) {
        val seed = g.dust[i]
        val comet = i % 17 == 0
        val heading = seed.angle + t * (.018f + seed.size * .026f)
        val orbit = g.axis * (1.04f + seed.distance * .95f)
        val offset = Offset(cos(heading), sin(heading) * .79f)
        val pos = focus + offset * orbit
        var push = Offset.Zero
        var impact = 0f
        for (wave in g.bursts) {
            val ray = pos - Offset(wave.x, wave.y)
            val distance = ray.getDistance().coerceAtLeast(1f)
            val behind = (wave.front(t, g.span) - distance) / max(g.span, 1f)
            if (behind > 0f) {
                val force = smoothPhase(behind, 0f, .15f) * (1f - smoothPhase(wave.age(t), .7f, 1f))
                push += ray * (force * g.axis * .18f / distance)
                impact = max(impact, force)
            }
        }
        val pull = smoothPhase(g.collapse, .12f, .66f + .14f * seed.distance)
        if (pull >= 1f) continue
        val v = pos + push - focus
        val turn = 7f * pull * pull
        val at = focus + Offset(v.x * cos(turn) - v.y * sin(turn),
            v.x * sin(turn) + v.y * cos(turn)) * (1f - pull)
        val r = density * (.66f + seed.size * 1.9f) * (1f - pull)
        val tint = if (comet) Color(0xFFC3EAFF) else Color(0xFF9D8D80)
        if (comet || impact > 0f) {
            val tail = Offset(-sin(heading), cos(heading)) * (r * 13f) + push * .51f
            drawLine(tint, at - tail, at, r * .92f, alpha = opacity * .24f)
            glow(at, r * 4f, tint, opacity * .78f)
            if (impact > 0f) repeat(5) { j ->
                val chip = at + Offset(cos(j * 3.8f), sin(j * 3.8f)) * (r * impact * (2f + j))
                drawCircle(Color(0xFFFFCE90), r * .26f, chip, opacity * impact)
            }
        }
        drawCircle(tint, r, at, opacity * .77f)
        if (!comet) drawCircle(Color(0xFF14131B), r * .94f, at + offset * (r * .42f), opacity)
    }
}
private val palette = listOf(
    Color(0xFFFFA336), Color(0xFFA59890), Color(0xFFE5B563),
    Color(0xFF287FC7), Color(0xFFC46242), Color(0xFFDBAC87),
    Color(0xFFECD2A0), Color(0xFF80DCE4), Color(0xFF4469DA)
)

internal fun DrawScope.drawSystem(g: Galaxy, disk: Path, t: Float, alpha: Float) {
    val sun = Offset(size.width / 2f, g.midY)
    val recovery = g.recovery(t)
    drawDebris(g, t, alpha)
    for (p in g.planets) {
        if (p.lastBurst >= 0f) {
            val elapsed = t - p.lastBurst
            val spread = (1f - exp(-elapsed * .87f)) * (1f - recovery * recovery)
            val start = Offset(p.originX, p.originY)
            val center = start + (Offset(p.x, p.y) - start) * recovery
            repeat(94) { i ->
                val angle = i * 2.39996f + p.id + elapsed * .13f + recovery * recovery * 6f
                val radius = spread * g.axis * (.08f + .46f * (i * .618f % 1f))
                val pos = center + Offset(cos(angle), sin(angle) * (.92f - .5f * recovery)) * radius
                val tint = if (i % 4 == 0) Color(0xFFFFECC6) else palette[p.id]
                drawCircle(tint, density * (.28f + .14f * (i % 4)), pos, alpha * (1f - smoothPhase(recovery, .72f, 1f)))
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
        repeat(128) { i ->
            val angle = i * 2.39996f + t * .04f
            val d = r * sqrt((i + .5f) / 128f) * .93f
            val spot = c + Offset(cos(angle), sin(angle)) * d
            drawCircle(if (i % 4 == 0) Color.White else Color(0xFFDC5411),
                r * (.027f + (i % 5) * .012f), spot, a * (.15f + .09f * sin(t + i)))
        }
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
    glow(c, r * 1.75f, base, a * .19f)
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
            if (p.id in 1..4) repeat(46) { i ->
                val at = c + Offset(sin(i * 3.76f + t * .18f), sin(i * 1.79f)) * (.85f * r)
                val patch = if (p.id == 3) {
                    if (i % 3 == 0) Color.White else Color(0xFF79A864)
                } else shade
                drawCircle(patch, r * (.05f + .035f * (i % 5)), at, a * .65f)
            }
            if (p.id == 3) {
                repeat(7) { i ->
                    drawArc(Color.White, 30f + i * 17f, 50f, false,
                        c - Offset(1.1f, .8f - i * .17f) * r, Size(2.2f * r, .68f * r),
                        alpha = a * .55f, style = Stroke(.045f * r))
                }
            }
            val lighting = Brush.radialGradient(
                0f to ice, .29f to ice.copy(alpha = .34f), .5f to shade.copy(alpha = .1f),
                .76f to Color(0xD9090A25), 1f to Color(0xFF040517),
                center = c + light * (.7f * r), radius = 1.68f * r)
            drawCircle(lighting, r, c, a)
        }
        drawCircle(ice, r, c, a * .24f, Stroke(.48f * density))
        belt(true)
    }
}

internal fun DrawScope.drawSupernova(b: Galaxy.Burst, t: Float, span: Float, opacity: Float) {
    val u = b.age(t)
    val center = Offset(b.x, b.y)
    val fade = opacity * (1f - u)
    val front = b.front(t, span)
    val color = Color(0xFFFFC691)
    val flash = fade * (1f - u * 2.7f).coerceAtLeast(0f)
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
        drawCircle(color, radius, center, a * .18f, Stroke(density * 5f))
        drawCircle(if (i == 0) Color.White else color, radius, center, a, Stroke(density * .75f))
    }
    repeat(26) { i ->
        val angle = i * 2.39996f + b.start
        val dir = Offset(cos(angle), sin(angle))
        val distance = (.09f + (i * .7548777f % 1f) * .32f) * front
        val end = center + dir * distance
        val spark = if (i % 3 == 0) Color(0xFFFFCB78) else Color(0xFFE0F6FF)
        drawLine(spark, end - dir * (distance * .22f * (1f - u)), end,
            density * (1f + .45f * (i % 3)), StrokeCap.Round, alpha = fade * fade)
        drawCircle(spark, density * (.42f + i % 4 * .2f), end, fade)
    }
}
