package com.example.modelcatalog

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceModelScannerTest {

    @Test
    fun qwenImageGgufIsRecognizedAsDiffusionTransformer() {
        assertEquals(
            DeviceModelComponentType.QWEN_IMAGE_TRANSFORMER,
            DeviceModelScanner.classifyModelComponent(
                "qwen-image-2.1-step90000-Q4_K_M.gguf",
                "Downloads/ChatR Labs Qwen Image 2.1/",
                "gguf"
            )
        )
    }

    @Test
    fun qwen3VlEncoderIsNotMistakenForDiffusionTransformer() {
        assertEquals(
            DeviceModelComponentType.TEXT_ENCODER,
            DeviceModelScanner.classifyModelComponent(
                "Qwen_Qwen3-VL-8B-Instruct-Q4_0.gguf",
                "Downloads/Qwen3-VL/",
                "gguf"
            )
        )
    }

    @Test
    fun mmprojHasHigherPriorityThanGenericQwenTextEncoder() {
        assertEquals(
            DeviceModelComponentType.VISION_PROJECTOR,
            DeviceModelScanner.classifyModelComponent(
                "mmproj-Qwen_Qwen3-VL-8B-Instruct-f16.gguf",
                "Downloads/Qwen3-VL/",
                "gguf"
            )
        )
    }

    @Test
    fun vaeTokenizerAndLoraAreClassifiedSeparately() {
        assertEquals(
            DeviceModelComponentType.VAE,
            DeviceModelScanner.classifyModelComponent(
                "qwen_image_2.1_vae_bf16.safetensors",
                "Downloads/Qwen Image 2.1/vae/",
                "safetensors"
            )
        )
        assertEquals(
            DeviceModelComponentType.TOKENIZER,
            DeviceModelScanner.classifyModelComponent(
                "tokenizer.json",
                "Downloads/Qwen3-VL/",
                "json"
            )
        )
        assertEquals(
            DeviceModelComponentType.LORA,
            DeviceModelScanner.classifyModelComponent(
                "female_style_lora.safetensors",
                "Downloads/LoRA/",
                "safetensors"
            )
        )
    }
}
