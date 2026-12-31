package com.example.ui.components

/** Predict between sampler events. Only the final successful output can fill the last 4%. */
internal class WaterLevel {
    var value = 0f
        private set
    private var elapsed = 0f
    private var peak = 0f
    private var speed = 0.014f
    private var rate = speed

    fun advance(seconds: Float, fraction: Float) {
        val dt = seconds.coerceIn(0f, 0.05f)
        elapsed += dt
        if (fraction.isFinite() && fraction > peak) {
            peak = fraction.coerceAtMost(1f)
            rate = (peak / elapsed.coerceAtLeast(0.2f)).coerceIn(0.0005f, 0.32f)
        }
        // Bound extrapolation during long pauses, retries and VAE decoding.
        val remaining = (minOf(0.96f, peak + 0.08f) - value).coerceAtLeast(0f)
        val target = (rate + (peak - value).coerceAtLeast(0f) * 0.6f).coerceAtMost(0.36f)
        speed += (target - speed) * dt * 3f
        value += minOf(speed, remaining * 1.8f) * dt
    }
}
