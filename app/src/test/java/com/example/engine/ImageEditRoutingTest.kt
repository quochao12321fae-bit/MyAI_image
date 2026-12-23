package com.example.engine

import com.example.modelcatalog.ModelTaskCapability
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageEditRoutingTest {
    @Test
    fun `Qwen and Klein image to image use init latent path`() {
        assertFalse(shouldSendNativeReferenceImages("qwen21", ModelTaskCapability.IMAGE_TO_IMAGE))
        assertFalse(shouldSendNativeReferenceImages("klein", ModelTaskCapability.IMAGE_TO_IMAGE))
    }

    @Test
    fun `Qwen and Klein multi reference use native reference conditioning`() {
        assertTrue(shouldSendNativeReferenceImages("qwen21", ModelTaskCapability.MULTI_REFERENCE))
        assertTrue(shouldSendNativeReferenceImages("klein", ModelTaskCapability.MULTI_REFERENCE))
    }

    @Test
    fun `Krea image to image uses the generic init image path`() {
        assertFalse(shouldSendNativeReferenceImages("krea2turbo", ModelTaskCapability.IMAGE_TO_IMAGE))
    }

    @Test
    fun `Z Image image to image uses the generic init image path`() {
        assertFalse(shouldSendNativeReferenceImages("zimage", ModelTaskCapability.IMAGE_TO_IMAGE))
    }
}
