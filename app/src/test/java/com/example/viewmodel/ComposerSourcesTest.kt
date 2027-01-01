package com.example.viewmodel

import android.graphics.RectF
import com.example.datalocal.ReferenceImageAttachment
import com.example.engine.InpaintMaskStroke
import com.example.modelcatalog.ModelTaskCapability
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposerSourcesTest {
    private val editing = GenerationConfigUiState(
        prompt = "blue sky", editMode = ModelTaskCapability.INPAINT_MASK,
        inpaintMaskRect = RectF(0f, 0f, .1f, .1f),
        inpaintMaskStrokes = listOf(InpaintMaskStroke(emptyList(), .05f))
    )

    @Test fun noImageClearsRestoredMaskAndPreservesText() {
        val text = editing.forCurrentSources()
        assertEquals(GenerationConfigUiState(prompt = "blue sky"), text)
        assertEquals(text, text.forCurrentSources())
    }

    @Test fun attachedSourceRetainsMaskUntilRemoved() {
        val image = ReferenceImageAttachment("a.png", "a.png", 512, 512, 300, "1:1")
        val active = editing.copy(referenceAttachments = listOf(image))
        assertSame(active, active.forCurrentSources())
        val empty = active.copy(referenceAttachments = emptyList()).forCurrentSources()
        assertEquals(ModelTaskCapability.TEXT_TO_IMAGE, empty.editMode)
        assertTrue(empty.inpaintMaskStrokes.isEmpty())
    }
}
