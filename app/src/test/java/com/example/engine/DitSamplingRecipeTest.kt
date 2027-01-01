package com.example.engine

import com.example.datalocal.DitLoraIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DitSamplingRecipeTest {
    @Test fun miraOmniUsesCheckpointSchedule() {
        for (file in listOf("Mira-Portrait-v01-Omni-v02-Qwen21.safetensors", DitLoraIdentity.OMNI_V02_BASE)) {
            val files = listOf(file)
            assertEquals(DitSamplingRecipe(8, 1f, "euler", null),
                samplingForAdapters("qwen_image_2_1_turbo", 30, 5f, "dpm", files))
            assertEquals(DitSamplingRecipe(35, 5f, "er_sde", "simple"),
                samplingForAdapters("qwen_image_2_1", 8, 1f, "euler", files))
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                samplingForAdapters("qwen_image_2_1_omni", 8, 1f, "euler", files)
            }
        }
    }

    @Test fun kleinBaseKeepsUserScheduleWithUnlockedAdapter() {
        val files = listOf("flux2_klein_unlocked_v2.safetensors")
        val base = samplingForAdapters("cp_pm_klein_base", 20, 3.5f, "euler", files)
        assertEquals(20, base.steps)
        assertEquals(3.5f, base.cfg, 0f)
        assertEquals(4, samplingForAdapters("cp_pm_klein", 20, 3.5f, "euler", files).steps)
    }

    @Test fun customBaseAcceptsMatchingOmniPairsButNotOnDistilledTurbo() {
        with(DitLoraIdentity) {
            for ((base, turbos) in listOf(OMNI_V01_BASE to omniV01TurboFiles, OMNI_V02_BASE to omniV02TurboFiles)) {
                for (turbo in turbos) {
                    val pair = listOf(base, turbo)
                    val stock = samplingForAdapters("qwen_image_2_1", 20, 5f, "euler", pair)
                    for (id in listOf("cp_noct_v4", "cp_noct_v3", "cp_aisha_base", "cp_aisha_v52_base")) {
                        assertEquals(stock, samplingForAdapters(id, 20, 5f, "euler", pair))
                        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                            samplingForAdapters(id, 20, 5f, "euler", listOf(turbo))
                        }
                    }
                    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                        samplingForAdapters("cp_aisha_turbo", 20, 5f, "euler", pair)
                    }
                }
            }
        }
    }

    @Test fun customQwenAdaptersKeepTheOriginalSamplingSchedule() {
        for (id in listOf("cp_noct_v4", "cp_noct_v3", "cp_aisha_base", "cp_aisha_v52_base", "cp_aisha_turbo", "cp_aisha_turbo_int4")) {
            val source = if (id in setOf("cp_aisha_turbo", "cp_aisha_turbo_int4")) "qwen_image_2_1_turbo" else "qwen_image_2_1"
            for (files in listOf(emptyList(), listOf("Q2.1_Quality_lora.safetensors"))) {
                assertEquals(samplingForAdapters(source, 17, 4f, "dpm", files),
                    samplingForAdapters(id, 17, 4f, "dpm", files))
            }
        }
    }

    @Test
    fun zImageStyleAdaptersKeepTheSelectedDenoisingSteps() {
        assertEquals(DitSamplingRecipe(8, 1f, "euler", null),
            samplingForAdapters("z_image_turbo", 8, 1f, "dpm", listOf("zimage-turbo-realism.safetensors"), listOf(4)))
    }

    @Test
    fun flux3UsesFlowMapWithAndWithoutStyleAdapters() {
        for (files in listOf(emptyList(), listOf("RadianceChromeVoluptuous_Flux3Klein_v1.0.safetensors"))) {
            assertEquals(DitSamplingRecipe(16, 1f, "euler", "discrete"),
                samplingForAdapters("flux3_image_klein", 16, 7f, "dpm", files))
        }
    }

    @Test
    fun `FLUX2 Klein Unlocked adapter uses distilled four step Euler recipe`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "flux2_klein_9b",
            requestedSteps = 16,
            requestedCfg = 3.5f,
            requestedSampler = "dpm",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false,
            hasFlux2UnlockedLora = true
        )
        assertEquals(4, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("euler", recipe.sampler)
        assertNull(recipe.noiseScheduler)
    }

    @Test
    fun `Base plus Omni version 0_2 and 8 step Turbo uses ER-SDE Simple CFG one`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 20,
            requestedCfg = 5.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = true,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = true
        )
        assertEquals(8, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("simple", recipe.noiseScheduler)
    }

    @Test
    fun `Base plus Omni version 0_2 and 4 step Turbo uses fixed four step recipe`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 25,
            requestedCfg = 4.5f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = true,
            hasOmniBaseLora = true
        )
        assertEquals(4, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("simple", recipe.noiseScheduler)
    }

    @Test
    fun `merged Omni checkpoint uses 35 step ER-SDE Simple recipe without Turbo`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1_omni",
            requestedSteps = 20,
            requestedCfg = 1.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false
        )
        assertEquals(35, recipe.steps)
        assertEquals(5.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("simple", recipe.noiseScheduler)
    }

    @Test
    fun `stock Qwen Turbo keeps its own Euler eight step schedule`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1_turbo",
            requestedSteps = 20,
            requestedCfg = 5.0f,
            requestedSampler = "er_sde",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false
        )
        assertEquals(8, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("euler", recipe.sampler)
        assertNull(recipe.noiseScheduler)
    }

    @Test
    fun `both Turbo adapters are rejected`() {
        val error = runCatching {
            resolveDitSamplingRecipe(
                modelId = "qwen_image_2_1",
                requestedSteps = 20,
                requestedCfg = 5.0f,
                requestedSampler = "euler",
                hasOmniTurbo8 = true,
                hasOmniTurbo4 = true,
                hasOmniBaseLora = true
            )
        }.exceptionOrNull()
        assertEquals("Chỉ chọn một Turbo LoRA: 8 bước hoặc 4 bước.", error?.message)
    }
    @Test
    fun `raw Base with standalone Omni adapter uses 35 step ER-SDE Simple recipe`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 20,
            requestedCfg = 1.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = true
        )
        assertEquals(35, recipe.steps)
        assertEquals(5.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("simple", recipe.noiseScheduler)
    }

    @Test
    fun `F23G raises short Base requests to 25 steps and uses ER-SDE Beta CFG one`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 21,
            requestedCfg = 5.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false,
            hasF23gLora = true
        )
        assertEquals(25, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("beta", recipe.noiseScheduler)
    }

    @Test
    fun `F23G preserves a requested step count above its minimum`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 32,
            requestedCfg = 7.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false,
            hasF23gLora = true
        )
        assertEquals(32, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("beta", recipe.noiseScheduler)
    }

    @Test
    fun `F23G trial keeps native Turbo schedule and rejects other architectures`() {
        fun recipe(id: String) = resolveDitSamplingRecipe(
            modelId = id,
            requestedSteps = 25,
            requestedCfg = 5.0f,
            requestedSampler = "er_sde",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false,
            hasF23gLora = true
        )
        val turbo = recipe("qwen_image_2_1_turbo")
        assertEquals(8, turbo.steps)
        assertEquals(1f, turbo.cfg, 0f)
        assertEquals("euler", turbo.sampler)
        for (id in listOf("flux3_image_klein", "qwen_image_2_1_omni", "qwen_image_2_1_uncensored_gguf")) {
            val error = runCatching { recipe(id) }.exceptionOrNull()
            org.junit.Assert.assertTrue(id, error is IllegalArgumentException && error.message.orEmpty().contains("F23G"))
        }
    }

    @Test
    fun `Omni controls sampling while F23G and independent styles stay selected`() {
        for ((release, sampler) in listOf("" to "euler", "-v0.2" to "er_sde")) {
            val base = "chatrlabs-omni-lora-v0." + (if (release.isEmpty()) "1" else "2") + "-bf16.safetensors"
            val files = listOf("NSFW_20Qwen_20Lora.safetensors", base, "style.safetensors")
            assertEquals(35, samplingForAdapters("qwen_image_2_1", 25, 3f, "dpm", files).steps)
            for (steps in listOf(4, 8)) {
                val all = files + "chatrlabs-omni-turbo$release-${steps}step-fp32_2.safetensors"
                val r = samplingForAdapters("qwen_image_2_1", 25, 3f, "dpm", all)
                assertEquals(steps, r.steps)
                assertEquals(1f, r.cfg, 0f)
                assertEquals(sampler, r.sampler)
                assertEquals(if (release.isEmpty()) null else "simple", r.noiseScheduler)
            }
        }
    }

    @Test
    fun `explicit Turbo step tokens apply without guessing style ranks`() {
        fun steps(name: String) = samplingForAdapters("flux3_image_klein", 16, 1f, "euler", listOf(name)).steps
        assertEquals(4, steps("Klein-Turbo_4-steps.safetensors"))
        assertEquals(8, steps("Turbo_8step.safetensors"))
        assertEquals(6, steps("Klein-Turbo6steps.safetensors"))
        assertEquals(16, steps("Turbo-e8-r128.safetensors"))
        assertEquals(16, steps("other-4step.safetensors"))
    }

    @Test
    fun `Base default recipe is unchanged when F23G is disabled`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 21,
            requestedCfg = 5.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false
        )
        assertEquals(21, recipe.steps)
        assertEquals(5.0f, recipe.cfg)
        assertEquals("euler", recipe.sampler)
        assertNull(recipe.noiseScheduler)
    }


    @Test
    fun `merged Omni checkpoint plus 8 step Turbo does not require the base adapter`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1_omni",
            requestedSteps = 30,
            requestedCfg = 5.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = true,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false
        )
        assertEquals(8, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("simple", recipe.noiseScheduler)
    }

    @Test
    fun `merged Omni checkpoint plus 4 step Turbo does not require the base adapter`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1_omni",
            requestedSteps = 30,
            requestedCfg = 5.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = true,
            hasOmniBaseLora = false
        )
        assertEquals(4, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("simple", recipe.noiseScheduler)
    }

    @Test
    fun `raw Uncensored GGUF requires Omni Base and selects 8 step recipe`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1_uncensored_gguf",
            requestedSteps = 28,
            requestedCfg = 5.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = true,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = true
        )
        assertEquals(8, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("er_sde", recipe.sampler)
        assertEquals("simple", recipe.noiseScheduler)
    }

    @Test
    fun `raw Uncensored GGUF requires Omni Base before Turbo recipe`() {
        val error = runCatching {
            resolveDitSamplingRecipe(
                modelId = "qwen_image_2_1_uncensored_gguf",
                requestedSteps = 28,
                requestedCfg = 5.0f,
                requestedSampler = "euler",
                hasOmniTurbo8 = true,
                hasOmniTurbo4 = false,
                hasOmniBaseLora = false
            )
        }.exceptionOrNull()
        assertEquals(
            "Qwen Image 2.1 Base/Uncensored GGUF cần Omni v0.2 Base trước Turbo 8/4-step.",
            error?.message
        )
    }

    @Test
    fun `merged Omni checkpoint rejects a duplicate Omni base adapter`() {
        val error = runCatching {
            resolveDitSamplingRecipe(
                modelId = "qwen_image_2_1_omni",
                requestedSteps = 35,
                requestedCfg = 5.0f,
                requestedSampler = "er_sde",
                hasOmniTurbo8 = false,
                hasOmniTurbo4 = false,
                hasOmniBaseLora = true
            )
        }.exceptionOrNull()
        assertEquals(
            "Omni v0.2 Base chỉ áp dụng lên Qwen Image 2.1 Base, Turbo hoặc Uncensored GGUF chưa merge.",
            error?.message
        )
    }

    @Test
    fun `Omni v0_1 Base keeps the 35 step FlowMatch Euler default`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 20,
            requestedCfg = 2.0f,
            requestedSampler = "dpm",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false,
            hasOmniV01BaseLora = true
        )
        assertEquals(35, recipe.steps)
        assertEquals(5.0f, recipe.cfg)
        assertEquals("euler", recipe.sampler)
        assertNull(recipe.noiseScheduler)
    }

    @Test
    fun `Omni v0_1 Turbo 8 step overrides stale UI step CFG and sampler values`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 20,
            requestedCfg = 5.0f,
            requestedSampler = "er_sde",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false,
            hasOmniV01BaseLora = true,
            hasOmniV01Turbo8 = true
        )
        assertEquals(8, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("euler", recipe.sampler)
        assertNull(recipe.noiseScheduler)
    }

    @Test
    fun `Omni v0_1 Turbo 4 step uses matching FlowMatch default without v0_2 Simple`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "qwen_image_2_1",
            requestedSteps = 35,
            requestedCfg = 5.0f,
            requestedSampler = "er_sde",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false,
            hasOmniV01BaseLora = true,
            hasOmniV01Turbo4 = true
        )
        assertEquals(4, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("euler", recipe.sampler)
        assertNull(recipe.noiseScheduler)
    }

    @Test
    fun `Omni v0_1 Turbo cannot run without its matching Base adapter`() {
        val error = runCatching {
            resolveDitSamplingRecipe(
                modelId = "qwen_image_2_1",
                requestedSteps = 20,
                requestedCfg = 5.0f,
                requestedSampler = "euler",
                hasOmniTurbo8 = false,
                hasOmniTurbo4 = false,
                hasOmniBaseLora = false,
                hasOmniV01Turbo8 = true
            )
        }.exceptionOrNull()
        assertEquals(
            "Turbo v0.1 cần bật Omni v0.1 Base strength 1.0; không thể ghép với Omni v0.2.",
            error?.message
        )
    }

    @Test
    fun `Omni v0_1 rejects a merged Omni checkpoint because its base is not v0_1`() {
        val error = runCatching {
            resolveDitSamplingRecipe(
                modelId = "qwen_image_2_1_omni",
                requestedSteps = 20,
                requestedCfg = 5.0f,
                requestedSampler = "euler",
                hasOmniTurbo8 = false,
                hasOmniTurbo4 = false,
                hasOmniBaseLora = false,
                hasOmniV01BaseLora = true
            )
        }.exceptionOrNull()
        assertEquals(
            "Omni v0.1 và Turbo v0.1 chỉ được công bố cho Qwen Image 2.1 Base gốc.",
            error?.message
        )
    }

    @Test
    fun `Omni versions cannot be cross-composed`() {
        val error = runCatching {
            resolveDitSamplingRecipe(
                modelId = "qwen_image_2_1",
                requestedSteps = 20,
                requestedCfg = 5.0f,
                requestedSampler = "euler",
                hasOmniTurbo8 = false,
                hasOmniTurbo4 = false,
                hasOmniBaseLora = true,
                hasOmniV01BaseLora = true
            )
        }.exceptionOrNull()
        assertEquals(
            "Không được trộn Omni v0.1 với Omni v0.2; hãy chọn các adapter cùng một phiên bản.",
            error?.message
        )
    }

}
