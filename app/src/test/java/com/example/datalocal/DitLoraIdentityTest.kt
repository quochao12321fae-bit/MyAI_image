package com.example.datalocal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DitLoraIdentityTest {
    @Test
    fun `recognizes canonical F23G filename and imported source filename alias`() {
        assertTrue(DitLoraIdentity.isF23g("nsfw_qwen_21.safetensors"))
        assertTrue(DitLoraIdentity.isF23g("NSFW_Qwen_Lora.safetensors"))
        assertTrue(DitLoraIdentity.isF23g("nsfw-qwen-lora.safetensors"))
    }

    @Test
    fun `recognizes duplicate import suffix without matching unrelated files`() {
        assertEquals(
            DitLoraIdentity.F23G_FILE,
            DitLoraIdentity.canonicalF23gFileName("NSFW_Qwen_Lora_2.safetensors")
        )
        assertFalse(DitLoraIdentity.isF23g("other_qwen_lora.safetensors"))
        assertFalse(DitLoraIdentity.isF23g("nsfw_qwen_21.safetensors.bak"))
    }
}
