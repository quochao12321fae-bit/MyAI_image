package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DitSamplingRecipeTest {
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
    fun `F23G is rejected on a non Base checkpoint`() {
        val error = runCatching {
            resolveDitSamplingRecipe(
                modelId = "qwen_image_2_1_turbo",
                requestedSteps = 25,
                requestedCfg = 1.0f,
                requestedSampler = "er_sde",
                hasOmniTurbo8 = false,
                hasOmniTurbo4 = false,
                hasOmniBaseLora = false,
                hasF23gLora = true
            )
        }.exceptionOrNull()
        assertEquals(
            "F23G chỉ được công bố cho Qwen Image 2.1 Base; hãy tắt F23G trên model khác.",
            error?.message
        )
    }

    @Test
    fun `F23G is not combined with Omni recipe adapters`() {
        val error = runCatching {
            resolveDitSamplingRecipe(
                modelId = "qwen_image_2_1",
                requestedSteps = 25,
                requestedCfg = 1.0f,
                requestedSampler = "er_sde",
                hasOmniTurbo8 = false,
                hasOmniTurbo4 = false,
                hasOmniBaseLora = true,
                hasF23gLora = true
            )
        }.exceptionOrNull()
        assertEquals(
            "F23G chưa có recipe ghép với Omni. Hãy chạy riêng F23G hoặc tắt F23G khi dùng Omni.",
            error?.message
        )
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
    fun `PornMaster Z-Image Turbo uses published 9 step Euler CFG one recipe`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "z_image_turbo",
            requestedSteps = 8,
            requestedCfg = 1.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false,
            hasPornMasterZImageTransformer = true
        )
        assertEquals(9, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("euler", recipe.sampler)
        assertNull(recipe.noiseScheduler)
    }


    @Test
    fun `stock Z-Image keeps requested recipe when PornMaster is not selected`() {
        val recipe = resolveDitSamplingRecipe(
            modelId = "z_image_turbo",
            requestedSteps = 8,
            requestedCfg = 1.0f,
            requestedSampler = "euler",
            hasOmniTurbo8 = false,
            hasOmniTurbo4 = false,
            hasOmniBaseLora = false
        )
        assertEquals(8, recipe.steps)
        assertEquals(1.0f, recipe.cfg)
        assertEquals("euler", recipe.sampler)
        assertNull(recipe.noiseScheduler)
    }

}
