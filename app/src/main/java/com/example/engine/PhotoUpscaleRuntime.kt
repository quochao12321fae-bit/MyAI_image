package com.example.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal object PhotoUpscaleRuntime {
    // The graph has no trained weights. ExternalData offsets refer to the
    // exact SHA-256 pinned DRCT-L safetensors file in the same directory.
    private fun graph(context: Context, weights: File): File {
        if (weights.name != "drct.safetensors") return weights
        val graph = File(weights.parentFile, "drct.onnx")
        val tmp = File.createTempFile("drct", ".part", weights.parentFile)
        try {
            context.assets.open("upscale/drct.onnx").use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            }
            check(tmp.renameTo(graph)) { "Không thể cài sơ đồ DRCT-L." }
        } finally { tmp.delete() }
        return graph
    }

    private fun floats(count: Int): FloatBuffer =
        ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    internal fun mirror(i: Int, length: Int): Int {
        if (length == 1) return 0
        val period = 2 * (length - 1)
        val j = Math.floorMod(i, period)
        return minOf(j, period - j)
    }

    private fun channel(value: Float): Int {
        check(value.isFinite()) { "Đầu ra upscale không hợp lệ." }
        return (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    }

    suspend fun run(
        context: Context, source: Bitmap, weights: File, spec: PhotoUpscaler,
        directory: File, progress: (Int) -> Unit
    ): LocalDreamUpscaleResult {
        val start = SystemClock.elapsedRealtime()
        val width = source.width
        val height = source.height
        require(width.toLong() * height <= Int.MAX_VALUE / 64) { "Ảnh quá lớn để xuất bitmap 4×." }
        val dest = Bitmap.createBitmap(width * 4, height * 4, Bitmap.Config.ARGB_8888)
        val file = File(directory, "upscaled_${System.nanoTime()}.png")
        try {
            val env = OrtEnvironment.getEnvironment()
            OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
                options.addConfigEntry("session.intra_op.allow_spinning", "0")
                env.createSession(graph(context, weights).absolutePath, options).use { session ->
                    val tile = spec.tile
                    val edge = tile * 4
                    val input = floats(3 * tile * tile)
                    val output = floats(3 * edge * edge)
                    fun shape(n: Int) = longArrayOf(1, 3, n.toLong(), n.toLong())
                    OnnxTensor.createTensor(env, input, shape(tile)).use { x ->
                        OnnxTensor.createTensor(env, output, shape(edge)).use { y ->
                            val inputs = mapOf(session.inputNames.single() to x)
                            val outputs = mapOf(session.outputNames.single() to y)
                            // Discard each tile's unreliable boundary. Mirror only
                            // outside the source; never resize or stretch a final tile.
                            val step = tile - 2 * spec.halo
                            val count = ((width + step - 1) / step) * ((height + step - 1) / step)
                            var done = 0
                            val row = IntArray(width)
                            val pixels = IntArray(edge * edge)
                            for (top in 0 until height step step) for (left in 0 until width step step) {
                                currentCoroutineContext().ensureActive()
                                for (r in 0 until tile) {
                                    val sy = mirror(top + r - spec.halo, height)
                                    source.getPixels(row, 0, width, 0, sy, width, 1)
                                    for (c in 0 until tile) {
                                        val rgb = row[mirror(left + c - spec.halo, width)]
                                        val i = r * tile + c
                                        input.put(i, ((rgb shr 16) and 255) / 255f)
                                        input.put(i + tile * tile, ((rgb shr 8) and 255) / 255f)
                                        input.put(i + 2 * tile * tile, (rgb and 255) / 255f)
                                    }
                                }
                                session.run(inputs, outputs).close()
                                val w = minOf(step, width - left) * 4
                                val h = minOf(step, height - top) * 4
                                for (r in 0 until h) for (c in 0 until w) {
                                    val i = (r + spec.halo * 4) * edge + c + spec.halo * 4
                                    pixels[r * w + c] = (255 shl 24) or (channel(output[i]) shl 16) or
                                        (channel(output[i + edge * edge]) shl 8) or channel(output[i + 2 * edge * edge])
                                }
                                dest.setPixels(pixels, 0, w, left * 4, top * 4, w, h)
                                progress(++done * 99 / count)
                            }
                        }
                    }
                }
            }
            file.outputStream().buffered().use {
                check(dest.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Không thể ghi ảnh upscale." }
            }
            progress(100)
            return LocalDreamUpscaleResult(file, dest.width, dest.height,
                SystemClock.elapsedRealtime() - start, "ONNX Runtime CPU · ${spec.name}")
        } catch (e: Throwable) {
            file.delete()
            throw e
        } finally { dest.recycle() }
    }
}
