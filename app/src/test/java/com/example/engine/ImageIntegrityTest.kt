package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ImageIntegrityTest {
    @Test fun preservedPixelsOutsideMaskAreByteExact() {
        val bounds = StrictMaskPolicy.bounds(4, 4, .25f, .25f, .75f, .75f)
        val source = IntArray(16) { index -> 0xFF123400.toInt() + index }
        val generated = IntArray(16) { 0xFF998877.toInt() }
        val merged = StrictMaskPolicy.composeArgb(source, generated, 4, 4, bounds)
        for (i in merged.indices) {
            val x = i % 4
            val y = i / 4
            assertEquals(if (bounds.permitsEdit(x,y)) generated[i] else source[i], merged[i])
        }
    }

    @Test fun invalidMaskCannotBeSilentlyAccepted() {
        assertTrue(runCatching { StrictMaskPolicy.bounds(1, 1, -.1f, 0f, 1f, 1f) }.isFailure)
        assertTrue(runCatching { StrictMaskPolicy.bounds(64, 64, .7f, 0f, .1f, 1f) }.isFailure)
        assertTrue(runCatching { StrictMaskPolicy.bounds(64, 64, Float.NaN, 0f, 1f, 1f) }.isFailure)
    }

    @Test fun reviewedReferenceCannotBeChangedSilently() {
        val image = File.createTempFile("myai-reference", ".png")
        try {
            image.writeBytes(byteArrayOf(1,2,3,4))
            val snapshot = ReferenceSourceGuard.snapshot(listOf(image.path))
            assertTrue(ReferenceSourceGuard.unchanged(snapshot, listOf(image.path)))
            image.writeBytes(byteArrayOf(1,2,3,5))
            assertFalse(ReferenceSourceGuard.unchanged(snapshot, listOf(image.path)))
        } finally { image.delete() }
    }
}
