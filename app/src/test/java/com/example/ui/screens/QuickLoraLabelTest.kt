package com.example.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickLoraLabelTest {
    @Test fun publishedTitlesAndCopies() {
        val model = "z_image_turbo"
        val file = "zimage-zit-2855359"
        val expected = QuickLoraLabel("[ZIT] Mystic XXX", "v7.0")
        assertEquals(expected, quickLoraLabel(model, "$file.safetensors"))
        assertEquals(expected.copy(title = expected.title + " #1"), quickLoraLabel(model, "${file}_1.safetensors"))
        assertEquals("NSFW MASTER", quickLoraLabel(model, "NSFW_master_ZIT_000017532.safetensors").title)
        assertEquals(file, quickLoraLabel("krea_2_turbo", "$file.safetensors").title)
        assertEquals("My.Style_v1", quickLoraLabel(model, "My.Style_v1.safetensors").title)
    }

    @Test fun distinctLabelsWithinEachModel() {
        val seen = mutableSetOf<Pair<String, QuickLoraLabel>>()
        for (entry in DIT_LORA_CATALOG) {
            if (entry.fileName.isBlank()) continue // Source link only, no installable file.
            for (model in entry.modelIds) {
                val label = quickLoraLabel(model, entry.fileName)
                assertTrue(label.title.isNotBlank() && !label.title.endsWith(".safetensors"))
                assertTrue("$model $label", seen.add(model to label))
            }
        }
    }
}
