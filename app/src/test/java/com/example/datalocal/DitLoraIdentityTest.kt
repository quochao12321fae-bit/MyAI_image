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
        assertTrue(DitLoraIdentity.isF23g("NSFW Qwen Lora.safetensors"))
        assertTrue(DitLoraIdentity.isF23g("nsfw-qwen-lora.safetensors"))
        assertTrue(DitLoraIdentity.isF23g("NSFW_20Qwen_20Lora.safetensors"))
        assertTrue(DitLoraIdentity.isF23g("NSFW%20Qwen%20Lora.safetensors"))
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

    @Test
    fun `canonicalizes duplicate curated Qwen names used by recipes and dependencies`() {
        assertEquals(
            "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
            DitLoraIdentity.canonicalFileName("chatrlabs-omni-turbo-v0.2-8step-fp32_2.safetensors")
        )
        assertEquals(
            "q2.1_id_lora.safetensors",
            DitLoraIdentity.canonicalFileName("Q2.1_id_lora_1.safetensors")
        )
        assertEquals(
            "fusal-qwen-image-2.1-v3-exact-r80.safetensors",
            DitLoraIdentity.canonicalFileName("fusal-qwen-image-2.1-v3-exact-r80_3.safetensors")
        )
        assertEquals(
            "unlisted_qwen_adapter_1.safetensors",
            DitLoraIdentity.canonicalFileName("unlisted_qwen_adapter_1.safetensors")
        )
        assertEquals(
            "remove_clothing_censor.safetensors",
            DitLoraIdentity.canonicalFileName("Remove_Clothing_Censor_1.safetensors")
        )
    }

    @Test
    fun `catalog installed lookup is case insensitive and handles duplicate suffixes`() {
        assertTrue(
            DitLoraIdentity.isInstalled(
                "Q2.1_Quality_lora.safetensors",
                listOf("q2.1_quality_lora.safetensors")
            )
        )
        assertTrue(
            DitLoraIdentity.isInstalled(
                "FemaleNudityHelper_-_Qwen_2.1.safetensors",
                listOf("femalenudityhelper_-_qwen_2.1_1.safetensors")
            )
        )
        assertFalse(
            DitLoraIdentity.isInstalled(
                "Q2.1_id_lora.safetensors",
                listOf("Q2.1_Quality_lora.safetensors")
            )
        )
    }

    @Test
    fun `known file identities are case insensitive but preserve unknown names only as leaves`() {
        assertEquals(
            "chatrlabs-omni-lora-v0.2-bf16.safetensors",
            DitLoraIdentity.canonicalFileName("CHATRLABS-OMNI-LORA-V0.2-BF16.SAFETENSORS")
        )
        assertEquals(
            "my_unknown_adapter.safetensors",
            DitLoraIdentity.canonicalFileName("folder\\\\my_unknown_adapter.safetensors")
        )
    }
    @Test
    fun `canonicalizes Klein 9B realism catalog filenames and duplicate imports`() {
        assertEquals(
            DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE,
            DitLoraIdentity.canonicalFileName(
                "Flux2_Klein_9B_Realistic_Detail_LoRA_000001000.safetensors"
            )
        )
        assertEquals(
            DitLoraIdentity.FLUX2_KLEIN_9B_SRX_DETAIL_FILE,
            DitLoraIdentity.canonicalFileName(
                "flux2_klein_9b_realistic_detail_lora_000001000_2.safetensors"
            )
        )
        assertEquals(
            DitLoraIdentity.FLUX2_KLEIN_9B_REALISTIC_ENHANCED_FILE,
            DitLoraIdentity.canonicalFileName(
                "Realistic_Enhanced_Details_LoRA-Flux-2-Klein-9B-Realis-TxUBt7PL.safetensors"
            )
        )
    }

    @Test
    fun `maps actual HerbstPhoto author filenames to separate variants`() {
        assertEquals(
            DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE,
            DitLoraIdentity.canonicalFileName(
                "Flux2-klein-9B-base_HerbstPhoto_v4_Fidelity.safetensors"
            )
        )
        assertEquals(
            DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE,
            DitLoraIdentity.canonicalFileName(
                "Flux2-klein-9b-base_HerbstPhoto_v4_Texture.safetensors"
            )
        )
        assertEquals(
            DitLoraIdentity.HERBSTPHOTO_V4_TEXTURE_FILE,
            DitLoraIdentity.canonicalFileName(
                "Flux2-klein-9b-base_HerbstPhoto_v4_Texture_1.safetensors"
            )
        )
        assertTrue(
            DitLoraIdentity.isInstalled(
                DitLoraIdentity.HERBSTPHOTO_V4_FIDELITY_FILE,
                listOf("Flux2-klein-9B-base_HerbstPhoto_v4_Fidelity.safetensors")
            )
        )
    }

    @Test
    fun `canonicalizes all curated FLUX3 Klein LoRA filenames and duplicate imports`() {
        assertEquals(
            DitLoraIdentity.FLUX3_RADIANCE_CHROME_FILE,
            DitLoraIdentity.canonicalFileName("RadianceChromeVoluptuous_Flux3Klein_v1.0.safetensors")
        )
        assertEquals(
            DitLoraIdentity.FLUX3_MORE_REAL_F3K_FILE,
            DitLoraIdentity.canonicalFileName("MoreReal.safetensors")
        )
        assertEquals(
            DitLoraIdentity.FLUX3_BIG_BODY_FILE,
            DitLoraIdentity.canonicalFileName("flux3klein_lora_b!gb0dyV2.safetensors")
        )
        assertEquals(
            DitLoraIdentity.FLUX3_NATURAL_FACIAL_SKIN_FILE,
            DitLoraIdentity.canonicalFileName(
                "Flux3 image klein Natural facial skin texture_000005000.safetensors"
            )
        )
        assertEquals(
            DitLoraIdentity.FLUX3_HIRES_SKIN_FILE,
            DitLoraIdentity.canonicalFileName("restoreskin_v1.safetensors")
        )
        assertEquals(
            DitLoraIdentity.FLUX3_MODEL_MOMMY_FILE,
            DitLoraIdentity.canonicalFileName("flux3ByModelMommy_v1.safetensors")
        )
        assertEquals(
            DitLoraIdentity.FLUX3_ASIAN_MIX_FILE,
            DitLoraIdentity.canonicalFileName("hina_FluxKlein_asianMix_v1.0-lora.safetensors")
        )
        assertEquals(
            DitLoraIdentity.FLUX3_ASIAN_MIX_FILE,
            DitLoraIdentity.canonicalFileName(
                "hina_FluxKlein_asianMix_v1.0-lora_2.safetensors"
            )
        )
    }

    @Test
    fun `canonicalizes and identifies original Omni v0_1 files`() {
        assertEquals(
            DitLoraIdentity.OMNI_V01_BASE,
            DitLoraIdentity.canonicalFileName("CHATRLABS-OMNI-LORA-V0.1-BF16.SAFETENSORS")
        )
        assertEquals(
            DitLoraIdentity.OMNI_V01_TURBO_8,
            DitLoraIdentity.canonicalFileName("chatrlabs-omni-turbo-8step-fp32_2.safetensors")
        )
        assertEquals(
            DitLoraIdentity.OMNI_V01_TURBO_4,
            DitLoraIdentity.canonicalFileName("chatrlabs-omni-turbo-4step-fp32.safetensors")
        )
        assertTrue(DitLoraIdentity.isOmniV01(DitLoraIdentity.OMNI_V01_BASE))
        assertTrue(DitLoraIdentity.isOmniV01(DitLoraIdentity.OMNI_V01_TURBO_8))
        assertFalse(DitLoraIdentity.isOmniV02(DitLoraIdentity.OMNI_V01_BASE))
    }

    @Test
    fun `resolves Turbo dependency to its own Omni version only`() {
        assertEquals(
            DitLoraIdentity.OMNI_V01_BASE,
            DitLoraIdentity.omniBaseForTurbo(DitLoraIdentity.OMNI_V01_TURBO_8)
        )
        assertEquals(
            DitLoraIdentity.OMNI_V01_BASE,
            DitLoraIdentity.omniBaseForTurbo(DitLoraIdentity.OMNI_V01_TURBO_4)
        )
        assertEquals(
            DitLoraIdentity.OMNI_V02_BASE,
            DitLoraIdentity.omniBaseForTurbo(DitLoraIdentity.OMNI_V02_TURBO_8)
        )
        assertEquals(
            DitLoraIdentity.OMNI_V02_BASE,
            DitLoraIdentity.omniBaseForTurbo(DitLoraIdentity.OMNI_V02_TURBO_4)
        )
        assertEquals(null, DitLoraIdentity.omniBaseForTurbo("unrelated.safetensors"))
    }

}
