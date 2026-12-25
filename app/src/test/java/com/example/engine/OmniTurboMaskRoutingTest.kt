package com.example.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OmniTurboMaskRoutingTest {
    @Test
    fun bothOmniTurboReleasesAreExcludedFromMaskRequests() {
        assertTrue(isOmniTurboAdapterUnsupportedForMask("chatrlabs-omni-turbo-8step-fp32.safetensors"))
        assertTrue(isOmniTurboAdapterUnsupportedForMask("chatrlabs-omni-turbo-4step-fp32.safetensors"))
        assertTrue(isOmniTurboAdapterUnsupportedForMask("chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors"))
        assertTrue(isOmniTurboAdapterUnsupportedForMask("chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"))
    }

    @Test
    fun baseAndUnrelatedAdaptersAreRetained() {
        assertFalse(isOmniTurboAdapterUnsupportedForMask("chatrlabs-omni-lora-v0.2-bf16.safetensors"))
        assertFalse(isOmniTurboAdapterUnsupportedForMask("chatrlabs-omni-lora-v0.1-bf16.safetensors"))
        assertFalse(isOmniTurboAdapterUnsupportedForMask("some-other-compatible-lora.safetensors"))
    }
}
