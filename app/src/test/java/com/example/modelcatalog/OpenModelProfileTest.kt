package com.example.modelcatalog

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.datalocal.ModelDownloadManager
import com.example.datalocal.MyAiDatabase
import com.example.datalocal.OpenModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OpenModelProfileTest {
    @Test fun archiveAndSwapKeepUnrelatedWeightsAndRejectEmptyReplacement() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = ModelDownloadManager(context, MyAiDatabase.getInstance(context).myAiDao(),
            CoroutineScope(Dispatchers.Unconfined))
        val store = OpenModelStore(context, manager)
        val archive = File(context.cacheDir, "components.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            for (name in listOf("dit.safetensors", "vae.safetensors", "llm.gguf")) {
                zip.putNextEntry(ZipEntry("weights/$name"))
                zip.write(name.toByteArray())
                zip.closeEntry()
            }
        }
        val (model, skipped) = store.install(listOf(Uri.fromFile(archive)))
        assertTrue(skipped.isEmpty())
        assertTrue(manager.verifyModelInstallationOnDisk(model.spec()).isValid)
        val replacement = File(context.cacheDir, "external.bin").apply { writeText("new VAE") }
        val uri = Uri.fromFile(replacement)
        val changed = store.change(model.id, OpenSlot.VAE, uri, null)
        assertTrue(manager.verifyModelInstallationOnDisk(changed.spec()).isValid)
        replacement.writeText("")
        assertTrue(runCatching { store.change(model.id, OpenSlot.VAE, uri, null) }.isFailure)
        val root = manager.getModelDir(model.id)
        assertEquals("new VAE", File(root, OpenSlot.VAE.path).readText())
        assertEquals("dit.safetensors", File(root, OpenSlot.DIT.path).readText())
        val removed = store.change(model.id, OpenSlot.VAE, null, null)
        assertFalse(File(root, OpenSlot.VAE.path).exists())
        assertTrue(manager.verifyModelInstallationOnDisk(removed.spec()).isValid)
    }

    @Test fun arbitraryCheckpointSurvivesRestartWithoutCatalogMarker() {
        val profile = OpenModelProfile(name = "New model", parts = mapOf(
            OpenSlot.FULL to OpenPart("../../weights.bin", 9000000000L),
            OpenSlot.VAE to OpenPart("my vae", 222L)))
        val restored = CustomDitModelImporter.restore(profile.encode()).getOrThrow()
        assertEquals(profile.id, restored.id)
        assertEquals("customcpu", restored.localDreamBackendType)
        assertNull(restored.ditMarkerFileName)
        assertEquals(9000000222L, restored.downloadSizeBytes)
        assertEquals(setOf("checkpoint.safetensors","vae.safetensors"), restored.requiredWeightFiles.map { it.fileName }.toSet())
        assertEquals("custom", profile.copy(htp = true).spec().localDreamBackendType)
        assertTrue(CustomDitModelImporter.restore(profile.encode().replace(profile.id, "../bad")).isFailure)
    }

    @Test fun recognizeComponentsWithoutExactPackageNames() {
        assertEquals(OpenSlot.FULL, OpenSlot.detect("dit.bin", "first_stage_model.encoder.conv_in.weight"))
        assertEquals(OpenSlot.VAE, OpenSlot.detect("model", "decoder.conv_in.weight"))
        assertEquals(OpenSlot.DIT, OpenSlot.detect("model", "double_blocks.0.img_attn"))
        assertEquals(OpenSlot.LLM, OpenSlot.detect("encoder", "GGUF token_embd.weight"))
        assertEquals(OpenSlot.T5, OpenSlot.detect("encoder", "encoder.block.0.layer.0"))
        assertEquals(OpenSlot.CLIP_G, OpenSlot.detect("clip_g.gguf", "text_model.encoder.layers."))
        assertNull(OpenSlot.detect("unknown.bin", ""))
    }
}
