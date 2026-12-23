package com.example.engine

import com.example.modelcatalog.ModelTaskCapability
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageEditRoutingTest {
    @Test
    fun `Qwen Base and Turbo image to image use Qwen native reference conditioning`() {
        // Both checkpoints share backend type qwen21 and the native preset=qwen contract.
        assertTrue(shouldSendNativeReferenceImages("qwen21", ModelTaskCapability.IMAGE_TO_IMAGE))
    }

    @Test
    fun `Qwen inpaint also uses clean native references plus mask init`() {
        assertTrue(shouldSendNativeReferenceImages("qwen21", ModelTaskCapability.INPAINT_MASK))
    }

    @Test
    fun `Klein image to image keeps init latent path`() {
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
