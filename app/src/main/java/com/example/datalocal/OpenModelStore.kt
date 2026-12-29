package com.example.datalocal

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.modelcatalog.*
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** SAF display names are labels only. The runtime never receives a user-controlled path. */
class OpenModelStore(private val context: Context, private val manager: ModelDownloadManager) {
    private val profiles = File(context.filesDir, "custom_model_profiles").apply { mkdirs() }

    private fun copy(uri: Uri, dest: File): String {
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "model"
        val input = resolver.openInputStream(uri) ?: error("Không mở được $name")
        input.use { src -> dest.outputStream().use { src.copyTo(it, 256 * 1024) } }
        require(dest.length() > 0) { "Tệp $name trống." }
        return name
    }

    private fun save(profile: OpenModelProfile) {
        val file = File(profiles, "${profile.id}.json")
        val temp = File(profiles, "${profile.id}.tmp")
        temp.writeText(profile.encode())
        check(temp.renameTo(file)) { "Không lưu được cấu hình Custom." }
    }

    fun install(uris: List<Uri>, full: Boolean = false): Pair<OpenModelProfile, List<String>> = staged { stage ->
        require(!full || uris.size == 1)
        val inputs = mutableListOf<Pair<String, File>>()
        uris.forEachIndexed { index, uri ->
            val part = File(stage, "part_$index")
            val name = copy(uri, part)
            if (!full && name.endsWith(".zip", true)) {
                val dir = File(stage, "archive_$index").apply { mkdirs() }
                manager.unzipPackageArchive(part, dir, dir.usableSpace, flatten = false)
                part.delete()
                dir.walkTopDown().filter { it.isFile && it.length() > 0 }.forEach {
                    inputs.add(it.relativeTo(dir).path to it)
                }
            } else inputs.add(name to part)
        }
        val selected = linkedMapOf<OpenSlot, Pair<String, File>>()
        val pending = mutableListOf<Pair<String, File>>()
        for (input in inputs) {
            val slot = if (full) OpenSlot.FULL else OpenSlot.detect(input.first, OpenSlot.inspect(input.second))
            if (slot != null && slot !in selected) selected[slot] = input else pending.add(input)
        }
        // Unlabelled weights are still tried by the engine's own architecture detector.
        if (OpenSlot.FULL !in selected && OpenSlot.DIT !in selected && pending.isNotEmpty()) {
            val primary = pending.maxBy { it.second.length() }
            selected[OpenSlot.FULL] = primary
            pending.remove(primary)
        }
        require(selected.isNotEmpty()) { "Gói không có tệp dữ liệu." }
        val main = selected[OpenSlot.FULL] ?: selected[OpenSlot.DIT] ?: selected.values.first()
        val profile = OpenModelProfile(name = main.first.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Custom" },
            parts = selected.mapValues { (_, input) -> OpenPart(input.first, input.second.length()) })
        val ready = File(stage, "ready").apply { mkdirs() }
        selected.forEach { (slot, input) -> check(input.second.renameTo(File(ready, slot.path))) }
        val dest = manager.getModelDir(profile.id)
        check(!dest.exists() && ready.renameTo(dest))
        try {
            save(profile)
        } catch (e: Exception) {
            dest.renameTo(ready)
            throw e
        }
        profile to pending.map { it.first }
    }

    // A null URI removes an override. A null slot only changes the compute backend.
    fun change(id: String, slot: OpenSlot?, uri: Uri?, htp: Boolean?): OpenModelProfile = staged { stage ->
        require(OpenModelProfile.validId(id))
        val old = OpenModelProfile.read(JSONObject(File(profiles, "$id.json").readText()))
        require(old.id == id)
        if (slot == null) return@staged old.copy(htp = requireNotNull(htp)).also(::save)
        val parts = old.parts.toMutableMap()
        val incoming = File(stage, "incoming")
        if (uri == null) {
            require(parts.size > 1) { "Cần giữ ít nhất một tệp." }
            parts.remove(slot)
        } else {
            parts[slot] = OpenPart(copy(uri, incoming), incoming.length())
        }
        val updated = old.copy(parts = parts)
        val dest = File(manager.getModelDir(id), slot.path)
        val backup = File(stage, "previous")
        if (dest.exists()) check(dest.renameTo(backup))
        try {
            if (uri != null) check(incoming.renameTo(dest))
            save(updated)
        } catch (e: Exception) {
            if (backup.exists()) check(backup.renameTo(dest)) else dest.delete()
            throw e
        }
        backup.delete()
        updated
    }

    private fun <T> staged(block: (File) -> T): T {
        val dir = File(manager.modelsRootDir, ".custom_${UUID.randomUUID()}")
        check(dir.mkdir())
        try {
            return block(dir)
        } finally {
            // Preserve a backup if recovery itself failed.
            if (!File(dir, "previous").exists()) dir.deleteRecursively()
        }
    }
}
