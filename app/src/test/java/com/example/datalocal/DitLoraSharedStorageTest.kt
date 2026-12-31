package com.example.datalocal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DitLoraSharedStorageTest {
    @Test fun animeDownloadsStayScopedAndShareTheSdxlLibrary() {
        val root = java.nio.file.Files.createTempDirectory("anime-xl").toFile()
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val common = CyberXlLoras.entries.first().file
            writeMinimalPeftAdapter(File(shared, common))
            AnimeXlLoras.entries.forEach { entry ->
                assertTrue(entry.sha256.matches(Regex("[0-9a-f]{64}")))
                assertTrue(entry.url.contains(Regex("/resolve/[0-9a-f]{40}/")))
                writeMinimalPeftAdapter(File(shared, entry.file))
            }
            fun names(id: String) = DitLoraRepository(File(root, id).apply { mkdirs() })
                .downloadedCheckpointFiles().toSet()
            for (id in listOf("cp_hassaku31", "cp_wai14", "cp_wai15")) {
                assertEquals(AnimeXlLoras.byFile.keys + common, names(id))
            }
            assertEquals(setOf(common, AnimeXlLoras.entries.first().file), names("cp_mala7"))
            assertEquals(setOf(common), names("cp_anime_xl"))
            assertEquals(setOf(common), names(CyberXlLoras.MODEL))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun allCustomCheckpointsShareFamilyFilesButKeepTheirOwnSwitch() {
        val root = java.nio.file.Files.createTempDirectory("custom-shared").toFile()
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val examples = listOf(AbsoluteLoras.entries.first().file, CyberXlLoras.entries.first().file,
                ZImageAdapters.entries.first().file, KreaLoras.entries.first().file,
                Klein9Adapters.entries.first().file, "Q2.1_Quality_lora.safetensors")
            examples.forEach { writeMinimalPeftAdapter(File(shared, it)) }
            fun repo(id: String) = DitLoraRepository(File(root, id).apply { mkdirs() })
            val variants = com.example.modelcatalog.ModelCatalogRegistry.allModels.filter {
                com.example.modelcatalog.CustomCheckpoints.contains(it.id)
            }
            assertEquals(22, variants.size)
            for (variant in variants) {
                val base = repo(com.example.modelcatalog.CustomCheckpoints.family(variant.id))
                val custom = repo(variant.id)
                val names = base.list().map { it.fileName }.toSet()
                assertTrue(variant.id, names.isNotEmpty())
                assertEquals(variant.id, names, custom.list().map { it.fileName }.toSet())
                assertFalse(custom.isUseLoraEnabled())
                custom.setUseLoraEnabled(true)
                assertTrue(repo(variant.id).isUseLoraEnabled())
                assertFalse(base.isUseLoraEnabled())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun qwenCustomSelectionsStayIndependentOfTheOriginals() {
        val root = java.nio.file.Files.createTempDirectory("qwen-shared").toFile()
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val file = File(shared, "Q2.1_Quality_lora.safetensors")
            writeMinimalPeftAdapter(file)
            // Old files without architecture metadata must not appear on Qwen.
            writeMinimalPeftAdapter(File(shared, "cyber-sdxl-900117.safetensors"))
            writeMinimalPeftAdapter(File(shared, "absolute-sd15-999999.safetensors"))
            fun repo(id: String) = DitLoraRepository(File(root, id).apply { mkdirs() })
            for (id in listOf("cp_noct_v4", "cp_noct_v3", "cp_aisha_base", "cp_aisha_v52_base", "cp_aisha_turbo", "cp_aisha_turbo_int4")) {
                val custom = repo(id)
                val original = repo(if (id in setOf("cp_aisha_turbo", "cp_aisha_turbo_int4")) "qwen_image_2_1_turbo" else "qwen_image_2_1")
                assertEquals(original.list().single().fileName, custom.list().single().fileName)
                assertFalse(custom.isUseLoraEnabled())
                custom.setUseLoraEnabled(true)
                assertTrue(repo(id).isUseLoraEnabled())
                assertFalse(original.isUseLoraEnabled())
            }
            assertTrue(file.isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Remove Clothing Censors is Klein9B-only experimental and opt in until explicit install`() {
        val root = createTempDir(prefix = "myai-remove-clothing-censor-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "Remove_Clothing_Censor.safetensors"))

            val klein = DitLoraRepository(
                File(root, "flux2_klein_9b").apply { mkdirs() },
                shared
            )
            val qwen = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )

            val item = klein.list().single()
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, item.compatibilityStatus)
            assertFalse(item.enabled)
            assertFalse(klein.isUseLoraEnabled())
            assertTrue(klein.shouldActivateAfterExplicitInstall(item.fileName))
            assertFalse(klein.shouldActivateAfterExplicitInstall("flux_klein_nsfw_v2.safetensors"))
            assertFalse(qwen.shouldActivateAfterExplicitInstall(item.fileName))
            assertTrue(qwen.list().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Base and Turbo share adapter files and keep independent settings`() {
        val root = createTempDir(prefix = "myai-shared-lora-")
        try {
            val shared = File(root, "shared_dit_loras/adapters")
            val baseDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val turboDir = File(root, "qwen_image_2_1_turbo").apply { mkdirs() }
            val privateDir = File(baseDir, "loras").apply { mkdirs() }
            writeMinimalPeftAdapter(File(privateDir, "sample-qwen.safetensors"))
            val base = DitLoraRepository(baseDir, shared)
            val turbo = DitLoraRepository(turboDir, shared)

            assertEquals(listOf("sample-qwen.safetensors"), base.list().map { it.fileName })
            assertEquals(listOf("sample-qwen.safetensors"), turbo.list().map { it.fileName })
            assertTrue(File(shared, "sample-qwen.safetensors").isFile)
            assertFalse(File(privateDir, "sample-qwen.safetensors").exists())

            base.setUseLoraEnabled(true)
            turbo.setUseLoraEnabled(false)

            assertTrue(base.isUseLoraEnabled())
            assertFalse(turbo.isUseLoraEnabled())
            assertTrue(File(baseDir, "myai_lora_selection.json").isFile)
            assertTrue(File(turboDir, "myai_lora_selection.json").isFile)
            assertFalse(File(shared, "myai_lora_selection.json").exists())
            assertEquals(1, shared.listFiles().orEmpty().count { it.extension == "safetensors" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Removing a shared LoRA from Base keeps the file and Turbo selection`() {
        val root = createTempDir(prefix = "myai-lora-model-removal-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val fileName = "shared-cleanup-test.safetensors"
            writeMinimalPeftAdapter(File(shared, fileName))
            val baseDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val turboDir = File(root, "qwen_image_2_1_turbo").apply { mkdirs() }
            val base = DitLoraRepository(baseDir, shared)
            val turbo = DitLoraRepository(turboDir, shared)

            base.save(base.list().map { it.copy(enabled = true) })
            turbo.save(turbo.list().map { it.copy(enabled = true) })
            base.setUseLoraEnabled(true)
            turbo.setUseLoraEnabled(true)

            base.removeFromModel(fileName)
            assertTrue(File(shared, fileName).isFile)
            assertFalse(base.list().single().enabled)
            assertTrue(turbo.list().single().enabled)
            assertTrue(base.loadActive().isEmpty())
            assertEquals(1, turbo.loadActive().size)
            assertFalse(JSONObject(File(baseDir, "myai_lora_selection.json").readText()).has(fileName))
            assertTrue(JSONObject(File(turboDir, "myai_lora_selection.json").readText()).has(fileName))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Quality adapter is Base verified and Turbo experimental with isolated selections`() {
        val root = createTempDir(prefix = "myai-quality-target-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "Q2.1_Quality_lora.safetensors"))
            val base = DitLoraRepository(File(root, "qwen_image_2_1").apply { mkdirs() }, shared)
            val turbo = DitLoraRepository(File(root, "qwen_image_2_1_turbo").apply { mkdirs() }, shared)

            val baseItem = base.list().single()
            val turboItem = turbo.list().single()
            assertEquals(DitLoraCompatibilityStatus.SOURCE_MATCH, baseItem.compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, turboItem.compatibilityStatus)

            base.save(listOf(baseItem.copy(enabled = true, strength = 0.8f)))
            assertTrue(base.list().single().enabled)
            assertFalse(turbo.list().single().enabled)
            assertEquals(0.8f, base.list().single().strength, 0.0001f)
            assertEquals(1.0f, turbo.list().single().strength, 0.0001f)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Mayradai Turbo ID requires Quality companion at strength one`() {
        val root = createTempDir(prefix = "myai-mayradai-pair-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "Q2.1_Quality_lora.safetensors"))
            writeMinimalPeftAdapter(File(shared, "Q2.1_id_lora.safetensors"))
            val repository = DitLoraRepository(File(root, "qwen_image_2_1_turbo").apply { mkdirs() }, shared)
            repository.save(repository.list().map { item ->
                item.copy(enabled = true, strength = if (item.fileName == "Q2.1_Quality_lora.safetensors") 0.8f else 0.6f)
            })
            repository.setUseLoraEnabled(true)
            val wrongStrength = runCatching { repository.loadActive() }.exceptionOrNull()
            assertTrue(wrongStrength is java.io.IOException)
            assertTrue(wrongStrength?.message.orEmpty().contains("strength 1.00"))
            repository.save(repository.list().map { item ->
                item.copy(enabled = true, strength = if (item.fileName == "Q2.1_Quality_lora.safetensors") 1.0f else 0.6f)
            })
            assertEquals(2, repository.loadActive().size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `source verified adapter is still opt in and legacy migration never activates it`() {
        val root = createTempDir(prefix = "myai-lora-explicit-opt-in-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "Q2.1_Quality_lora.safetensors"))
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )

            assertEquals(DitLoraCompatibilityStatus.SOURCE_MATCH,
                repository.list().single().compatibilityStatus)
            assertFalse(repository.list().single().enabled)
            assertFalse(repository.isUseLoraEnabled())
            assertTrue(repository.activatePreviouslyInstalledAnatomyAdapters().isEmpty())
            assertFalse(repository.list().single().enabled)
            assertFalse(repository.isUseLoraEnabled())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `abenzerps default PEFT adapter is Base verified and Turbo experimental`() {
        val root = createTempDir(prefix = "myai-abenzerps-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val file = File(shared, "qwen-image-2.1-uncensored-lora.safetensors")
            writeMinimalPeftDefaultAdapter(file)

            val base = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val turbo = DitLoraRepository(
                File(root, "qwen_image_2_1_turbo").apply { mkdirs() },
                shared
            )

            assertEquals(
                DitLoraCompatibilityStatus.SOURCE_MATCH,
                base.list().single().compatibilityStatus
            )
            assertEquals(
                DitLoraCompatibilityStatus.EXPERIMENTAL,
                turbo.list().single().compatibilityStatus
            )
            assertFalse(base.list().single().enabled)
            assertFalse(turbo.list().single().enabled)

            base.save(base.list().map { it.copy(enabled = true, strength = 1.0f) })
            base.setUseLoraEnabled(true)
            assertEquals(1, base.loadActive().size)

            val keys = readSafetensorsKeys(file)
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_up"
            ))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `PEFT module stems already ending in weight do not gain a second weight suffix`() {
        val root = createTempDir(prefix = "myai-peft-weight-suffix-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val file = File(shared, "peft-weight-suffix.safetensors")
            writeMinimalPeftAdapter(
                file,
                prefix = "base_model.model.transformer.transformer_blocks.0.attn.to_k.weight"
            )
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true, strength = 1.0f) })
            repository.setUseLoraEnabled(true)
            assertEquals(1, repository.loadActive().size)
            val keys = readSafetensorsKeys(file)
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_k.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_k.weight.lora_up"
            ))
            assertFalse(keys.any { it.contains(".weight.weight.") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `ChatR Labs native alpha keys do not gain a duplicate weight suffix`() {
        val root = createTempDir(prefix = "myai-omni-alpha-suffix-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val file = File(shared, "omni-v02-native-alpha-regression.safetensors")
            writeSyntheticChatRlabsNativeAlphaAdapter(file)
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true, strength = 1.0f) })
            repository.setUseLoraEnabled(true)
            assertEquals(1, repository.loadActive().size)

            val keys = readSafetensorsKeys(file)
            assertEquals(1, keys.count { it.endsWith(".alpha") })
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.img_mlp.out.weight.alpha"
            ))
            assertFalse(keys.any { it.contains(".weight.weight.alpha") })
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.img_mlp.out.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.img_mlp.out.weight.lora_up"
            ))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `hybrid PEFT and native factors are both normalized and retained`() {
        val root = createTempDir(prefix = "myai-hybrid-lora-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val file = File(shared, "hybrid-qwen.safetensors")
            writeMinimalHybridPeftNativeAdapter(file)
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true, strength = 1.0f) })
            repository.setUseLoraEnabled(true)

            assertEquals(1, repository.loadActive().size)
            val keys = readSafetensorsKeys(file)
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_up"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_k.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_k.weight.lora_up"
            ))
            assertEquals(4, keys.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `f23gg stays experimental and opt in on Base and Turbo`() {
        val root = createTempDir(prefix = "myai-f23gg-nsfw-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val file = File(shared, "nsfw_qwen_21.safetensors")
            writeMinimalPeftDefaultAdapter(file)

            val base = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val turbo = DitLoraRepository(
                File(root, "qwen_image_2_1_turbo").apply { mkdirs() },
                shared
            )

            val baseItem = base.list().single()
            val turboItem = turbo.list().single()
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, baseItem.compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, turboItem.compatibilityStatus)
            assertFalse(baseItem.enabled)
            assertFalse(turboItem.enabled)
            assertFalse(base.isUseLoraEnabled())
            assertFalse(turbo.isUseLoraEnabled())

            base.save(listOf(baseItem.copy(enabled = true, strength = 0.8f)))
            base.setUseLoraEnabled(true)
            assertEquals(1, base.loadActive().size)

            turbo.save(listOf(turboItem.copy(enabled = true, strength = 0.8f)))
            turbo.setUseLoraEnabled(true)
            assertEquals(turboItem.fileName, turbo.loadActive().single().fileName)

            val keys = readSafetensorsKeys(file)
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_up"
            ))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `duplicate imported f23gg filename keeps the meaningful model version suffix`() {
        val root = createTempDir(prefix = "myai-f23gg-duplicate-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftDefaultAdapter(File(shared, "nsfw_qwen_21_1.safetensors"))
            val repository = DitLoraRepository(File(root, "qwen_image_2_1").apply { mkdirs() }, shared)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, repository.list().single().compatibilityStatus)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Pussy Concepts stays experimental and disabled on Base and Turbo until native verification`() {
        val root = createTempDir(prefix = "myai-pussy-concepts-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "pussy_concepts_qwen_image_2.1.safetensors"))

            val base = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val turbo = DitLoraRepository(
                File(root, "qwen_image_2_1_turbo").apply { mkdirs() },
                shared
            )

            val baseAdapter = base.list().single()
            val turboAdapter = turbo.list().single()
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, baseAdapter.compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, turboAdapter.compatibilityStatus)
            assertFalse(baseAdapter.enabled)
            assertFalse(turboAdapter.enabled)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `FemaleNudityHelper is Base source verified, Turbo experimental, and remains disabled by default`() {
        val root = createTempDir(prefix = "myai-female-nudity-helper-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "FemaleNudityHelper_-_Qwen_2.1.safetensors"))

            val base = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val turbo = DitLoraRepository(
                File(root, "qwen_image_2_1_turbo").apply { mkdirs() },
                shared
            )

            assertEquals(
                DitLoraCompatibilityStatus.SOURCE_MATCH,
                base.list().single().compatibilityStatus
            )
            val turboAdapter = turbo.list().single()
            assertEquals(
                DitLoraCompatibilityStatus.EXPERIMENTAL,
                turboAdapter.compatibilityStatus
            )
            assertFalse(turboAdapter.enabled)
            assertFalse(turbo.isUseLoraEnabled())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Genitalia Anatomy and Full Body are Base source verified but Turbo experimental and opt in`() {
        val root = createTempDir(prefix = "myai-anatomy-adapters-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "Genitalia-Anatomy-2.1-v1.safetensors"))
            writeMinimalPeftAdapter(File(shared, "qwen21_fullbody_pass2_fp16.safetensors"))

            val base = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val turbo = DitLoraRepository(
                File(root, "qwen_image_2_1_turbo").apply { mkdirs() },
                shared
            )

            val baseItems = base.list().associateBy { it.fileName }
            val turboItems = turbo.list().associateBy { it.fileName }

            assertEquals(
                DitLoraCompatibilityStatus.SOURCE_MATCH,
                baseItems.getValue("Genitalia-Anatomy-2.1-v1.safetensors").compatibilityStatus
            )
            assertEquals(
                DitLoraCompatibilityStatus.SOURCE_MATCH,
                baseItems.getValue("qwen21_fullbody_pass2_fp16.safetensors").compatibilityStatus
            )
            for (name in listOf(
                "Genitalia-Anatomy-2.1-v1.safetensors",
                "qwen21_fullbody_pass2_fp16.safetensors"
            )) {
                assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                    turboItems.getValue(name).compatibilityStatus)
                assertFalse(baseItems.getValue(name).enabled)
                assertFalse(turboItems.getValue(name).enabled)
            }
            assertFalse(base.isUseLoraEnabled())
            assertFalse(turbo.isUseLoraEnabled())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `loadActive allows multiple anatomy adapters when user enables them`() {
        val root = createTempDir(prefix = "myai-anatomy-multi-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(
                File(shared, "FemaleNudityHelper_-_Qwen_2.1.safetensors")
            )
            writeMinimalPeftAdapter(
                File(shared, "Genitalia-Anatomy-2.1-v1.safetensors")
            )
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1_turbo").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true) })
            repository.setUseLoraEnabled(true)

            val active = repository.loadActive()
            assertEquals(2, active.size)
            assertEquals(
                setOf(
                    "FemaleNudityHelper_-_Qwen_2.1.safetensors",
                    "Genitalia-Anatomy-2.1-v1.safetensors"
                ),
                active.map { it.fileName }.toSet()
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `F23G can be tested on Base and Turbo while Tumblr remains experimental`() {
        val root = createTempDir(prefix = "myai-nsfw-qwen21-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "nsfw_qwen_21.safetensors"))
            writeMinimalPeftAdapter(File(shared, "tumblr_2.1_v3.safetensors"))

            val base = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() }, shared
            )
            val turbo = DitLoraRepository(
                File(root, "qwen_image_2_1_turbo").apply { mkdirs() }, shared
            )

            val baseItems = base.list().associateBy { it.fileName }
            val turboItems = turbo.list().associateBy { it.fileName }

            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                baseItems.getValue("nsfw_qwen_21.safetensors").compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                turboItems.getValue("nsfw_qwen_21.safetensors").compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                baseItems.getValue("tumblr_2.1_v3.safetensors").compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                turboItems.getValue("tumblr_2.1_v3.safetensors").compatibilityStatus)

            turbo.save(listOf(turboItems.getValue("nsfw_qwen_21.safetensors").copy(enabled = true)))
            turbo.setUseLoraEnabled(true)
            assertEquals("F23G Base adapter can be explicitly tested on Turbo",
                1, turbo.loadActive().size)
            assertTrue(baseItems.values.all { !it.enabled })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `legacy private adapters migrate into the shared library`() {
        val root = createTempDir(prefix = "myai-lora-migration-")
        try {
            val modelDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val legacy = File(modelDir, "loras").apply { mkdirs() }
            val legacyAdapter = File(legacy, "legacy.safetensors")
            writeMinimalPeftAdapter(legacyAdapter)
            val shared = File(root, "shared_dit_loras/adapters")

            assertEquals(legacyAdapter.name, DitLoraRepository(modelDir, shared).quickList().single().fileName)
            assertTrue(File(shared, "legacy.safetensors").isFile)
            assertFalse(legacyAdapter.exists())
        } finally {
            root.deleteRecursively()
        }
    }
    @Test
    fun `normalized PEFT adapter is not rewritten on every inference`() {
        val root = createTempDir(prefix = "myai-lora-idempotent-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val adapter = File(shared, "sample-qwen.safetensors")
            writeMinimalPeftAdapter(adapter)

            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true) })
            repository.setUseLoraEnabled(true)

            assertEquals(1, repository.loadActive().size)
            val normalizedBytes = adapter.readBytes()
            assertEquals(1, repository.loadActive().size)
            assertTrue(
                "Already normalized adapter bytes must remain unchanged between generations",
                normalizedBytes.contentEquals(adapter.readBytes())
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `loadActive rejects more than eight enabled adapters before native generation`() {
        val root = createTempDir(prefix = "myai-lora-limit-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            repeat(9) { index ->
                writeMinimalPeftAdapter(File(shared, "adapter-$index.safetensors"))
            }
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val newSelection = repository.list().map { it.copy(enabled = true) }
            assertTrue(runCatching { repository.save(newSelection) }.exceptionOrNull() is IllegalArgumentException)
            // The handoff must also guard pre-existing configs written before the limit.
            val old = JSONObject().put("__manager", JSONObject().put("enabled", true))
            for (item in newSelection) old.put(item.fileName, JSONObject().put("enabled", true))
            File(root, "qwen_image_2_1/myai_lora_selection.json").writeText(old.toString())

            val error = runCatching { repository.loadActive() }.exceptionOrNull()
            assertTrue(error is java.io.IOException)
            assertTrue(error?.message.orEmpty().contains("tối đa 8 LoRA"))
        } finally {
            root.deleteRecursively()
        }
    }


    @Test
    fun `Kohya Qwen alpha scalar pairs with the exact down up module stem`() {
        val root = createTempDir(prefix = "myai-kohya-alpha-pair-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val file = File(shared, "kohya-native-alpha.safetensors")
            writeMinimalKohyaNativeAlphaAdapter(file)
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true, strength = 1.0f) })
            repository.setUseLoraEnabled(true)

            assertEquals(1, repository.loadActive().size)
            val keys = readSafetensorsKeys(file)
            // ChatR Labs documents seven target modules per transformer block:
            // four attention projections and three image-MLP projections.
            // Every one must be rewritten into the exact native Qwen namespace.
            val expectedModules = listOf(
                "attn.to_q",
                "attn.to_k",
                "attn.to_v",
                "attn.to_out.0",
                "img_mlp.proj",
                "img_mlp.gate_layer",
                "img_mlp.out"
            )
            expectedModules.forEach { target ->
                val module = "model.diffusion_model.transformer_blocks.0.$target.weight"
                assertTrue("Missing native down key for $target", keys.contains("lora.$module.lora_down"))
                assertTrue("Missing native up key for $target", keys.contains("lora.$module.lora_up"))
                assertTrue("Missing native alpha key for $target", keys.contains("lora.$module.alpha"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fusedQwenMlpPeftAdapterIsNormalizedWithoutChangingItsTargetName() {
        val root = createTempDir(prefix = "myai-qwen-fused-mlp-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val file = File(shared, "fused-mlp.safetensors")
            writeMinimalPeftAdapter(
                file,
                "base_model.model.transformer_blocks.0.img_mlp.gate_up"
            )
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1_turbo").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true) })
            repository.setUseLoraEnabled(true)

            assertEquals(1, repository.loadActive().size)
            val keys = readSafetensorsKeys(file)
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.img_mlp.gate_up.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.img_mlp.gate_up.weight.lora_up"
            ))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Omni Turbo adapters use distinct safe recipes on merged and original Qwen checkpoints`() {
        val root = createTempDir(prefix = "myai-omni-turbo-recipes-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val omniBase = "chatrlabs-omni-lora-v0.2-bf16.safetensors"
            val turbo8 = "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors"
            val turbo4 = "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors"
            writeSyntheticChatRlabsPeftAdapter(File(shared, turbo8), rank = 64, dtype = "F32")
            writeSyntheticChatRlabsPeftAdapter(File(shared, turbo4), rank = 64, dtype = "F32")

            // The regular Qwen Image 2.1 Base checkpoint uses the same raw
            // transformer recipe: Turbo remains locked until Omni v0.2 is present.
            val qwenBase = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val baseItemsBeforeOmni = qwenBase.list().associateBy { it.fileName }
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                baseItemsBeforeOmni.getValue(turbo8).compatibilityStatus)
            assertFalse(baseItemsBeforeOmni.getValue(turbo8).enabled)
            assertTrue(baseItemsBeforeOmni.getValue(turbo8).compatibilityMessage.contains("thiếu adapter bắt buộc"))
            qwenBase.save(qwenBase.list().map { item -> item.copy(enabled = item.fileName == turbo8) })
            qwenBase.setUseLoraEnabled(true)
            assertTrue(qwenBase.loadActive().isEmpty())

            // The RaymondJ checkpoint is the unmodified Qwen base. Turbo needs
            // Omni v0.2 alongside it; the 8-step and 4-step adapters are exclusive.
            val rawQwen = DitLoraRepository(
                File(root, "qwen_image_2_1_uncensored_gguf").apply { mkdirs() },
                shared
            )
            val rawItems = rawQwen.list().associateBy { it.fileName }
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, rawItems.getValue(turbo8).compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, rawItems.getValue(turbo4).compatibilityStatus)

            // A Turbo adapter is visibly locked until its required Omni companion is installed.
            assertFalse(rawItems.getValue(turbo8).enabled)
            assertTrue(rawItems.getValue(turbo8).compatibilityMessage.contains("thiếu adapter bắt buộc"))
            rawQwen.save(rawQwen.list().map { item -> item.copy(enabled = item.fileName == turbo8) })
            rawQwen.setUseLoraEnabled(true)
            assertTrue(rawQwen.loadActive().isEmpty())

            writeSyntheticChatRlabsPeftAdapter(File(shared, omniBase), rank = 128, dtype = "BF16")
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                rawQwen.list().first { it.fileName == omniBase }.compatibilityStatus)
            rawQwen.save(rawQwen.list().map { item ->
                item.copy(enabled = item.fileName == omniBase || item.fileName == turbo8)
            })
            rawQwen.setUseLoraEnabled(true)
            assertEquals(setOf(omniBase, turbo8), rawQwen.loadActive().map { it.fileName }.toSet())

            // On the regular FP8 Base, the same Omni + Turbo pair becomes eligible
            // after the companion is installed. This checks repository policy only;
            // native tensor loading still needs a real device test.
            qwenBase.save(qwenBase.list().map { item ->
                item.copy(enabled = item.fileName == omniBase || item.fileName == turbo8)
            })
            qwenBase.setUseLoraEnabled(true)
            assertEquals(setOf(omniBase, turbo8), qwenBase.loadActive().map { it.fileName }.toSet())

            rawQwen.save(rawQwen.list().map { item ->
                item.copy(enabled = item.fileName in setOf(omniBase, turbo8, turbo4))
            })
            val bothTurbo = runCatching { rawQwen.loadActive() }.exceptionOrNull()
            assertTrue(bothTurbo is java.io.IOException)
            assertTrue(bothTurbo?.message.orEmpty().contains("8 bước hoặc 4 bước"))

            // The ChatR Labs Omni checkpoint has Omni already merged, so the
            // base adapter is rejected and one Turbo companion works by itself.
            val mergedOmni = DitLoraRepository(
                File(root, "qwen_image_2_1_omni").apply { mkdirs() },
                shared
            )
            val mergedItems = mergedOmni.list().associateBy { it.fileName }
            assertEquals(DitLoraCompatibilityStatus.INCOMPATIBLE, mergedItems.getValue(omniBase).compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL, mergedItems.getValue(turbo8).compatibilityStatus)
            mergedOmni.save(mergedOmni.list().map { item ->
                item.copy(enabled = item.fileName == turbo8)
            })
            mergedOmni.setUseLoraEnabled(true)
            assertEquals(listOf(turbo8), mergedOmni.loadActive().map { it.fileName })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Omni v0_1 Turbo requires only matching v0_1 Base and keeps 8 or 4 step exclusive`() {
        val root = createTempDir(prefix = "myai-omni-v01-pair-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val omniBase = DitLoraIdentity.OMNI_V01_BASE
            val turbo8 = DitLoraIdentity.OMNI_V01_TURBO_8
            val turbo4 = DitLoraIdentity.OMNI_V01_TURBO_4
            writeMinimalPeftDefaultAdapter(File(shared, turbo8))
            writeMinimalPeftDefaultAdapter(File(shared, turbo4))

            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val beforeBase = repository.list().associateBy { it.fileName }
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                beforeBase.getValue(turbo8).compatibilityStatus)
            assertTrue(beforeBase.getValue(turbo8).compatibilityMessage.contains("thiếu adapter bắt buộc"))
            repository.save(repository.list().map { item ->
                item.copy(enabled = item.fileName == turbo8, strength = 1.0f)
            })
            repository.setUseLoraEnabled(true)
            assertTrue("Turbo v0.1 must remain locked without its v0.1 Base", repository.loadActive().isEmpty())

            // Installing v0.1 Base unlocks only the matching v0.1 Turbo family.
            writeSyntheticChatRlabsPeftAdapter(File(shared, omniBase), rank = 128, dtype = "BF16")
            val all = repository.list()
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                all.first { it.fileName == omniBase }.compatibilityStatus)
            repository.save(all.map { item ->
                item.copy(enabled = item.fileName == omniBase || item.fileName == turbo8, strength = 1.0f)
            })
            val active8 = repository.loadActive()
            assertEquals(
                setOf(omniBase, turbo8),
                active8.map { DitLoraIdentity.canonicalFileName(it.fileName) }.toSet()
            )

            repository.save(repository.list().map { item ->
                item.copy(enabled = item.fileName == omniBase || item.fileName == turbo4, strength = 1.0f)
            })
            val active4 = repository.loadActive()
            assertEquals(
                setOf(omniBase, turbo4),
                active4.map { DitLoraIdentity.canonicalFileName(it.fileName) }.toSet()
            )

            repository.save(repository.list().map { item ->
                item.copy(enabled = item.fileName in setOf(omniBase, turbo8, turbo4), strength = 1.0f)
            })
            val bothTurbo = runCatching { repository.loadActive() }.exceptionOrNull()
            assertTrue(bothTurbo is java.io.IOException)
            assertTrue(bothTurbo?.message.orEmpty().contains("8 bước hoặc 4 bước"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `duplicate Omni Turbo filename keeps dependency lock and native recipe identity`() {
        val root = createTempDir(prefix = "myai-duplicate-omni-identity-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val baseDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val omniBase = "chatrlabs-omni-lora-v0.2-bf16_1.safetensors"
            val turbo8 = "chatrlabs-omni-turbo-v0.2-8step-fp32_1.safetensors"
            writeSyntheticChatRlabsPeftAdapter(File(shared, turbo8), rank = 64, dtype = "F32")

            val repository = DitLoraRepository(baseDir, shared)
            val turboBeforeCompanion = repository.list().single()
            assertTrue(turboBeforeCompanion.compatibilityMessage.contains("thiếu adapter bắt buộc"))
            repository.save(listOf(turboBeforeCompanion.copy(enabled = true)))
            repository.setUseLoraEnabled(true)
            assertTrue("Turbo duplicate must remain locked without Omni base", repository.loadActive().isEmpty())

            writeSyntheticChatRlabsPeftAdapter(File(shared, omniBase), rank = 128, dtype = "BF16")
            val all = repository.list()
            repository.save(all.map { it.copy(enabled = true, strength = 1.0f) })
            val active = repository.loadActive()
            assertEquals(2, active.size)
            assertEquals(
                setOf(
                    "chatrlabs-omni-lora-v0.2-bf16.safetensors",
                    "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors"
                ),
                active.map { DitLoraIdentity.canonicalFileName(it.fileName) }.toSet()
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `ChatR Labs v0_1 Base and Turbo PEFT files normalize and reach native handoff together`() {
        val root = createTempDir(prefix = "myai-chatrlabs-v01-pair-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val main = File(shared, DitLoraIdentity.OMNI_V01_BASE)
            val turbo8 = File(shared, DitLoraIdentity.OMNI_V01_TURBO_8)
            writeSyntheticChatRlabsPeftAdapter(main)
            writeSyntheticChatRlabsPeftAdapter(turbo8)

            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val items = repository.list()
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                items.first { it.fileName == main.name }.compatibilityStatus)
            assertEquals(DitLoraCompatibilityStatus.EXPERIMENTAL,
                items.first { it.fileName == turbo8.name }.compatibilityStatus)
            repository.save(items.map {
                it.copy(enabled = it.fileName == main.name || it.fileName == turbo8.name, strength = 1.0f)
            })
            repository.setUseLoraEnabled(true)

            val active = repository.loadActive()
            assertEquals(
                setOf(DitLoraIdentity.OMNI_V01_BASE, DitLoraIdentity.OMNI_V01_TURBO_8),
                active.map { DitLoraIdentity.canonicalFileName(it.fileName) }.toSet()
            )
            for (file in listOf(main, turbo8)) {
                val keys = readSafetensorsKeys(file)
                assertEquals(224, keys.count { it.endsWith(".lora_down") })
                assertEquals(224, keys.count { it.endsWith(".lora_up") })
                assertEquals(672, keys.size)
                assertEquals(224, keys.count { it.endsWith(".alpha") })
                assertTrue(keys.contains(
                    "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_down"
                ))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `F23G source filename aliases keep independent physical selection without duplicate native activation`() {
        val root = createTempDir(prefix = "myai-f23g-alias-selection-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val importedName = "NSFW_20Qwen_20Lora.safetensors"
            val canonicalName = "nsfw_qwen_21.safetensors"
            writeMinimalPeftAdapter(File(shared, importedName))
            writeMinimalPeftAdapter(File(shared, canonicalName))

            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            val installed = repository.list()
            assertEquals(2, installed.size)

            // Simulate the old config where both alias rows were enabled.
            repository.save(installed.map { it.copy(enabled = true, strength = 1.0f) })
            repository.setUseLoraEnabled(true)

            val normalized = repository.list()
            assertEquals(1, normalized.count { it.enabled })
            assertEquals(1, repository.loadActive().size)

            // Choosing the other physical filename must switch the selected copy,
            // not turn both aliases on/off as a single UI control.
            repository.save(normalized.map {
                it.copy(enabled = it.fileName == canonicalName, strength = 1.0f)
            })
            assertEquals(canonicalName, repository.loadActive().single().fileName)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `two active physical copies of one curated adapter are rejected before native handoff`() {
        val root = createTempDir(prefix = "myai-duplicate-active-lora-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            writeMinimalPeftAdapter(File(shared, "Q2.1_Quality_lora.safetensors"))
            writeMinimalPeftAdapter(File(shared, "Q2.1_Quality_lora_1.safetensors"))
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true, strength = 1.0f) })
            repository.setUseLoraEnabled(true)

            val error = runCatching { repository.loadActive() }.exceptionOrNull()
            assertTrue(error is java.io.IOException)
            assertTrue(error?.message.orEmpty().contains("nhiều bản sao"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `removing model selection never deletes shared files or touches a broken sibling config`() {
        val root = createTempDir(prefix = "myai-corrupt-sibling-config-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val fileName = "shared-delete-protection.safetensors"
            val sharedFile = File(shared, fileName)
            writeMinimalPeftAdapter(sharedFile)
            val baseDir = File(root, "qwen_image_2_1").apply { mkdirs() }
            val turboDir = File(root, "qwen_image_2_1_turbo").apply { mkdirs() }
            File(turboDir, "myai_lora_selection.json").writeText("{broken-json")

            val base = DitLoraRepository(baseDir, shared)
            base.save(base.list().map { it.copy(enabled = true) })
            base.removeFromModel(fileName)

            assertTrue(sharedFile.isFile)
            assertTrue(base.list().single().fileName == fileName)
            assertFalse(base.list().single().enabled)
            assertEquals("{broken-json", File(turboDir, "myai_lora_selection.json").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `ChatR Labs style PEFT adapter normalizes A B alpha tensors across 32 Qwen blocks`() {
        val root = createTempDir(prefix = "myai-chatrlabs-672-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val adapter = File(shared, "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors")
            writeSyntheticChatRlabsPeftAdapter(adapter, rank = 64, dtype = "F32")

            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1_omni").apply { mkdirs() },
                shared
            )
            repository.save(repository.list().map { it.copy(enabled = true, strength = 1.0f) })
            repository.setUseLoraEnabled(true)

            assertEquals(1, repository.loadActive().size)
            val keys = readSafetensorsKeys(adapter)
            assertEquals(224, keys.count { it.endsWith(".lora_down") })
            assertEquals(224, keys.count { it.endsWith(".lora_up") })
            assertEquals(672, keys.size)
            assertEquals(224, keys.count { it.endsWith(".alpha") })
            assertTrue(keys.none { it.contains(".lora_A") || it.contains(".lora_B") })
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.31.img_mlp.gate_layer.weight.lora_down"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.31.img_mlp.proj.weight.lora_up"
            ))
            assertTrue(keys.contains(
                "lora.model.diffusion_model.transformer_blocks.31.img_mlp.out.weight.lora_up"
            ))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `Omni v0_2 Main and both Turbo files require exact A B alpha targets rank and dtype`() {
        val root = createTempDir(prefix = "myai-omni-v02-layout-")
        try {
            val shared = File(root, "shared_dit_loras/adapters").apply { mkdirs() }
            val cases = listOf(
                Triple(DitLoraIdentity.OMNI_V02_BASE, 128 to "BF16", true),
                // Both published Turbo adapters use 224 down/up pairs. The
                // 8-step device file reports 448 tensors and no alpha keys,
                // matching the already-working 4-step export.
                Triple(DitLoraIdentity.OMNI_V02_TURBO_8, 64 to "F32", false),
                Triple(DitLoraIdentity.OMNI_V02_TURBO_4, 64 to "F32", false)
            )
            val repository = DitLoraRepository(
                File(root, "qwen_image_2_1").apply { mkdirs() },
                shared
            )

            cases.forEach { (fileName, format, hasAlpha) ->
                val file = File(shared, fileName)
                writeSyntheticChatRlabsPeftAdapter(
                    file,
                    rank = format.first,
                    dtype = format.second,
                    includeAlpha = hasAlpha
                )
                repository.validateSafetensorsLoraHeader(file)
                val keys = readSafetensorsKeys(file)
                assertEquals("$fileName source tensor count", if (hasAlpha) 672 else 448, keys.size)
                assertEquals(224, keys.count { it.endsWith(".lora_down") })
                assertEquals(224, keys.count { it.endsWith(".lora_up") })
                assertEquals(if (hasAlpha) 224 else 0, keys.count { it.endsWith(".alpha") })
                assertTrue(keys.none { it.endsWith(".scale") })
                assertTrue(keys.contains(
                    "lora.model.diffusion_model.transformer_blocks.0.attn.to_q.weight.lora_down"
                ))
                assertTrue(keys.contains(
                    "lora.model.diffusion_model.transformer_blocks.31.img_mlp.out.weight.lora_up"
                ))
            }

            val wrongTurbo = File(shared, DitLoraIdentity.OMNI_V02_TURBO_8)
            writeSyntheticChatRlabsPeftAdapter(wrongTurbo, rank = 63, dtype = "F32")
            val rankError = runCatching {
                repository.validateSafetensorsLoraHeader(wrongTurbo)
            }.exceptionOrNull()
            assertTrue(rankError is java.io.IOException)
            assertTrue(rankError?.message.orEmpty().contains("rank 64"))

            val wrongMain = File(shared, DitLoraIdentity.OMNI_V02_BASE)
            writeSyntheticChatRlabsPeftAdapter(wrongMain, rank = 128, dtype = "F32")
            val dtypeError = runCatching {
                repository.validateSafetensorsLoraHeader(wrongMain)
            }.exceptionOrNull()
            assertTrue(dtypeError is java.io.IOException)
            assertTrue(dtypeError?.message.orEmpty().contains("dtype BF16"))

            val wrongAlphaDtype = File(shared, DitLoraIdentity.OMNI_V02_BASE)
            writeSyntheticChatRlabsPeftAdapter(
                wrongAlphaDtype,
                rank = 128,
                dtype = "BF16",
                alphaDtype = "I32"
            )
            val alphaDtypeError = runCatching {
                repository.validateSafetensorsLoraHeader(wrongAlphaDtype)
            }.exceptionOrNull()
            assertTrue(alphaDtypeError is java.io.IOException)
            assertTrue(alphaDtypeError?.message.orEmpty().contains("alpha"))

            val wrongAlphaShape = File(shared, DitLoraIdentity.OMNI_V02_BASE)
            writeSyntheticChatRlabsPeftAdapter(
                wrongAlphaShape,
                rank = 128,
                dtype = "BF16",
                alphaShape = listOf(2)
            )
            val alphaShapeError = runCatching {
                repository.validateSafetensorsLoraHeader(wrongAlphaShape)
            }.exceptionOrNull()
            assertTrue(alphaShapeError is java.io.IOException)
            assertTrue(alphaShapeError?.message.orEmpty().contains("scalar"))

            val missingTarget = File(shared, DitLoraIdentity.OMNI_V02_TURBO_4)
            writeSyntheticChatRlabsPeftAdapter(
                missingTarget,
                rank = 64,
                dtype = "F32",
                omitTarget = "31.img_mlp.proj"
            )
            val missingError = runCatching {
                repository.validateSafetensorsLoraHeader(missingTarget)
            }.exceptionOrNull()
            assertTrue(missingError is java.io.IOException)
            assertTrue(missingError?.message.orEmpty().contains("thiếu 2"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun writeSyntheticChatRlabsPeftAdapter(
        file: File,
        rank: Int = 2,
        dtype: String = "F32",
        alphaDtype: String = "F32",
        alphaShape: List<Int> = emptyList(),
        omitTarget: String? = null,
        includeAlpha: Boolean = true
    ) {
        // Exact published target set: 224 module pairs across 32 blocks.
        // v0.2 Main is rank-128 BF16; Turbo 4/8 are rank-64 FP32.
        // Only a synthetic payload is created; no upstream model weights are embedded.
        require(rank > 0)
        val bytesPerElement = when (dtype) {
            "BF16", "F16" -> 2L
            "F32" -> 4L
            else -> error("Unsupported fixture dtype: $dtype")
        }
        val modules = listOf(
            "attn.to_q",
            "attn.to_k",
            "attn.to_v",
            "attn.to_out.0",
            "img_mlp.gate_layer",
            "img_mlp.proj",
            "img_mlp.out"
        )
        val header = JSONObject()
        var offset = 0L
        for (block in 0 until 32) {
            for (module in modules) {
                if (omitTarget == "$block.$module") continue
                val prefix = "base_model.model.transformer_blocks.$block.$module"
                val factorBytes = rank.toLong() * 4L * bytesPerElement
                header.put("$prefix.lora_A.weight", JSONObject()
                    .put("dtype", dtype)
                    .put("shape", JSONArray().put(rank).put(4))
                    .put("data_offsets", JSONArray().put(offset).put(offset + factorBytes)))
                header.put("$prefix.lora_B.weight", JSONObject()
                    .put("dtype", dtype)
                    .put("shape", JSONArray().put(4).put(rank))
                    .put("data_offsets", JSONArray().put(offset + factorBytes).put(offset + 2L * factorBytes)))
                val alphaElementBytes = when (alphaDtype) {
                    "F32", "I32" -> 4L
                    "F16", "BF16" -> 2L
                    "F64" -> 8L
                    else -> error("Unsupported fixture alpha dtype: $alphaDtype")
                }
                val alphaElementCount = alphaShape.fold(1L) { count, dimension ->
                    require(dimension > 0) { "Fixture alpha dimensions must be positive." }
                    Math.multiplyExact(count, dimension.toLong())
                }
                // Keep the synthetic payload descriptor-valid so the test reaches
                // validateAdapterScalar() instead of failing the earlier byte-count check.
                val alphaBytes = if (includeAlpha) alphaElementCount * alphaElementBytes else 0L
                if (includeAlpha) {
                    header.put("$prefix.alpha", JSONObject()
                        .put("dtype", alphaDtype)
                        .put("shape", JSONArray().apply { alphaShape.forEach { put(it) } })
                        .put("data_offsets", JSONArray().put(offset + 2L * factorBytes).put(offset + 2L * factorBytes + alphaBytes)))
                }
                offset += 2L * factorBytes + alphaBytes
            }
        }
        val rawHeader = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawHeader.size % 8) % 8
        val paddedHeader = rawHeader + ByteArray(padding) { 0x20 }
        val lengthPrefix = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(paddedHeader.size.toLong()).array()
        file.outputStream().use { output ->
            output.write(lengthPrefix)
            output.write(paddedHeader)
            output.write(ByteArray(offset.toInt()))
        }
    }

    private fun writeMinimalKohyaNativeAlphaAdapter(file: File) {
        // Kohya key stems mirror the 7 documented Qwen Image 2.1 LoRA targets.
        // Each source alpha precedes its factors in JSON to exercise order-free
        // matching. The parser must map each stem without blanket underscore
        // replacement, which would corrupt names such as gate_layer/to_out.0.
        val modules = listOf(
            "lora_unet_transformer_blocks_0_attn_to_q",
            "lora_unet_transformer_blocks_0_attn_to_k",
            "lora_unet_transformer_blocks_0_attn_to_v",
            "lora_unet_transformer_blocks_0_attn_to_out_0",
            "lora_unet_transformer_blocks_0_img_mlp_proj",
            "lora_unet_transformer_blocks_0_img_mlp_gate_layer",
            "lora_unet_transformer_blocks_0_img_mlp_out"
        )
        val header = JSONObject()
        var offset = 0L
        modules.forEach { prefix ->
            header.put("$prefix.alpha", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray())
                .put("data_offsets", JSONArray().put(offset + 64L).put(offset + 68L)))
            header.put("$prefix.lora_down.weight", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray().put(2).put(4))
                .put("data_offsets", JSONArray().put(offset).put(offset + 32L)))
            header.put("$prefix.lora_up.weight", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray().put(4).put(2))
                .put("data_offsets", JSONArray().put(offset + 32L).put(offset + 64L)))
            offset += 68L
        }
        val rawHeader = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawHeader.size % 8) % 8
        val paddedHeader = rawHeader + ByteArray(padding) { 0x20 }
        val lengthPrefix = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(paddedHeader.size.toLong()).array()
        file.outputStream().use { output ->
            output.write(lengthPrefix)
            output.write(paddedHeader)
            output.write(ByteArray(offset.toInt()))
        }
    }

    private fun writeSyntheticChatRlabsNativeAlphaAdapter(file: File) {
        val base = "lora.model.diffusion_model.transformer_blocks.0.img_mlp.out"
        val header = JSONObject().apply {
            put("$base.weight.alpha", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray())
                .put("data_offsets", JSONArray().put(64).put(68)))
            put("$base.lora.down.weight", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray().put(2).put(4))
                .put("data_offsets", JSONArray().put(0).put(32)))
            put("$base.lora.up.weight", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray().put(4).put(2))
                .put("data_offsets", JSONArray().put(32).put(64)))
        }
        val rawHeader = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawHeader.size % 8) % 8
        val paddedHeader = rawHeader + ByteArray(padding) { 0x20 }
        val lengthPrefix = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(paddedHeader.size.toLong()).array()
        file.outputStream().use { output ->
            output.write(lengthPrefix)
            output.write(paddedHeader)
            output.write(ByteArray(68))
        }
    }

    private fun writeMinimalHybridPeftNativeAdapter(file: File) {
        val header = JSONObject().apply {
            put("transformer_blocks.0.attn.to_q.lora_A.weight", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray().put(2).put(4))
                .put("data_offsets", JSONArray().put(0).put(32)))
            put("transformer_blocks.0.attn.to_q.lora_B.weight", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray().put(4).put(2))
                .put("data_offsets", JSONArray().put(32).put(64)))
            put("lora.model.diffusion_model.transformer_blocks.0.attn.to_k.weight.lora_down",
                JSONObject().put("dtype", "F32")
                    .put("shape", JSONArray().put(2).put(4))
                    .put("data_offsets", JSONArray().put(64).put(96)))
            put("lora.model.diffusion_model.transformer_blocks.0.attn.to_k.weight.lora_up",
                JSONObject().put("dtype", "F32")
                    .put("shape", JSONArray().put(4).put(2))
                    .put("data_offsets", JSONArray().put(96).put(128)))
        }
        val rawHeader = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawHeader.size % 8) % 8
        val paddedHeader = rawHeader + ByteArray(padding) { 0x20 }
        val lengthPrefix = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(paddedHeader.size.toLong()).array()
        file.outputStream().use { output ->
            output.write(lengthPrefix)
            output.write(paddedHeader)
            output.write(ByteArray(128))
        }
    }

    private fun writeMinimalPeftDefaultAdapter(file: File) {
        // Mirrors abenzerps: transformer_blocks.N.attn.{to_q,...}.lora_{A,B}.default.weight
        val prefix = "transformer_blocks.0.attn.to_q"
        val header = JSONObject().apply {
            put("$prefix.lora_A.default.weight", JSONObject()
                .put("dtype", "BF16")
                .put("shape", JSONArray().put(2).put(4))
                .put("data_offsets", JSONArray().put(0).put(16)))
            put("$prefix.lora_B.default.weight", JSONObject()
                .put("dtype", "BF16")
                .put("shape", JSONArray().put(4).put(2))
                .put("data_offsets", JSONArray().put(16).put(32)))
        }
        val rawHeader = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawHeader.size % 8) % 8
        val paddedHeader = rawHeader + ByteArray(padding) { 0x20 }
        val lengthPrefix = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(paddedHeader.size.toLong()).array()
        file.outputStream().use { output ->
            output.write(lengthPrefix)
            output.write(paddedHeader)
            output.write(ByteArray(32))
        }
    }

    private fun readSafetensorsKeys(file: File): Set<String> {
        val bytes = file.readBytes()
        val headerLength = ByteBuffer.wrap(bytes, 0, 8)
            .order(ByteOrder.LITTLE_ENDIAN).long.toInt()
        val header = JSONObject(
            String(bytes, 8, headerLength, StandardCharsets.UTF_8).trim()
        )
        val keys = mutableSetOf<String>()
        val iterator = header.keys()
        while (iterator.hasNext()) keys += iterator.next()
        return keys
    }

    private fun writeMinimalPeftAdapter(
        file: File,
        prefix: String = "base_model.model.transformer.transformer_blocks.0.attn.to_q"
    ) {
        val header = JSONObject().apply {
            put("$prefix.lora_A.weight", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray().put(2).put(4))
                .put("data_offsets", JSONArray().put(0).put(32)))
            put("$prefix.lora_B.weight", JSONObject()
                .put("dtype", "F32")
                .put("shape", JSONArray().put(4).put(2))
                .put("data_offsets", JSONArray().put(32).put(64)))
        }
        val rawHeader = header.toString().toByteArray(StandardCharsets.UTF_8)
        val padding = (8 - rawHeader.size % 8) % 8
        val paddedHeader = rawHeader + ByteArray(padding) { 0x20 }
        val lengthPrefix = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(paddedHeader.size.toLong()).array()
        file.outputStream().use { output ->
            output.write(lengthPrefix)
            output.write(paddedHeader)
            output.write(ByteArray(64))
        }
    }

}
