package com.example.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Extracts QNN and optional DiT DSP runtime from packaged assets to filesDir/runtime_libs.
 * These are not ordinary Android JNI libraries: Hexagon skels are DSP binaries, so keep
 * them in assets until runtime initialization (mirrors upstream Local Dream).
 *
 * Executable core/DiT .so binaries live in nativeLibraryDir and are never copied here.
 */
object LocalDreamRuntimeInstaller {
    suspend fun prepare(context: Context, requiresQnn: Boolean, requiresDit: Boolean): File =
        withContext(Dispatchers.IO) {
            val outputDir = File(context.filesDir, "runtime_libs")
            if (!outputDir.isDirectory && !outputDir.mkdirs()) {
                throw IOException("Không tạo được thư mục QNN runtime: $outputDir")
            }
            // Asset copies are serialized by one monitor within this process.
            synchronized(this@LocalDreamRuntimeInstaller) {
                val qnnFiles = copyAssetDirectory(context, "qnnlibs", outputDir)
                if (requiresQnn && "libQnnHtp.so" !in qnnFiles) {
                    throw IOException("Thiếu QNN runtime trong APK (assets/qnnlibs/libQnnHtp.so). Hãy build native trên MacBook.")
                }
                val ditFiles = copyAssetDirectory(context, "ditlibs", outputDir)
                if (requiresDit) {
                    if (!File(context.applicationInfo.nativeLibraryDir, "libdit_engine.so").isFile) {
                        throw IOException("Model DiT cần libdit_engine.so; phải build Hexagon SDK riêng.")
                    }
                    if (requiresQnn && ditFiles.isEmpty()) throw IOException("Model DiT cần các skel trong assets/ditlibs.")
                }
                outputDir.setReadable(true, true)
                outputDir.setExecutable(true, true)
            }
            outputDir
        }

    private fun copyAssetDirectory(context: Context, assetDir: String, destination: File): List<String> {
        val fileNames = context.assets.list(assetDir)?.filter { it.endsWith(".so") }.orEmpty()
        // Missing asset directory is not an error for CPU-only or pre-native builds.
        for (name in fileNames) {
            if (!name.matches(Regex("[A-Za-z0-9_.-]+"))) throw IOException("Invalid asset file: $name")
            val dest = File(destination, name)
            val temp = File(destination, "$name.tmp")
            val source = "$assetDir/$name"
            val assetSize = context.assets.open(source).use { input -> input.available().toLong() }
            // Android's AssetInputStream available() reports remaining uncompressed bytes.
            if (!dest.isFile || dest.length() != assetSize) {
                try {
                    context.assets.open(source).use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (temp.length() != assetSize || !temp.renameTo(dest)) {
                        throw IOException("Không thể cài QNN asset: $source")
                    }
                } finally { temp.delete() }
            }
            dest.setReadable(true, true)
            dest.setExecutable(true, true)
        }
        return fileNames
    }
}
