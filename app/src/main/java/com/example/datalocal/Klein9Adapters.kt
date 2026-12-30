package com.example.datalocal

import java.util.Locale

/** Pinned 9B releases. Keep source casing in URLs and a stable local identity. */
internal data class Klein9Adapter(
    val title: String,
    val original: String,
    val repository: String,
    val revision: String,
    val hash: String,
    val bytes: Long,
    val strength: Float
) {
    val file = original.lowercase(Locale.ROOT)
    val infoUrl = "https://huggingface.co/$repository"
    val url = "$infoUrl/resolve/$revision/$original"
}

internal object Klein9Adapters {
    const val MODEL = "flux2_klein_9b"
    val entries = listOf(
        Klein9Adapter(
            "Klein Unchained V2", "KLEIN-Unchained-V2.safetensors",
            "roadworkprod/kleinnsfw", "ceca2e7698b8c08cbc7c7c10aa727790413798e9",
            "bcf84b6b72ccef01f6e36565bd8b69ce8513907e80204476cb3e42098b453341", 331378480L, 0.6f
        ),
        Klein9Adapter(
            "SexGod Cowgirl v1", "SEXGOD_Cowgirl_Klein9b_v1.safetensors",
            "SexGod1979/Flux.2_Klein9b_CowGirl", "4f9674ef7cb91f123b35fdbf06ae8a19952ef0c4",
            "76f2d944c1c382097347ee2366e8d51bd8b4c38b83fd44bc8007b989a5ef2e43", 331392760L, 0.6f
        ),
        Klein9Adapter(
            "SexGod Blowjobs v1", "SEXGOD_Blowjobs_Klein9b_v1.safetensors",
            "SexGod1979/BlowJobs_Flux.2_Klein9b", "55ee8af76fbae36430afd78cefaeaa706b900fcb",
            "33612c77f79d12a3b630a3a01f5c0c45f86b1ea13683f073298e6e746c6a7060", 248555160L, 0.6f
        ),
        Klein9Adapter(
            "MomBod Final v2", "mombod-f2k9b-final-v2.safetensors",
            "xPhoenix777/Flux-Klein-9b-LoRA-NSFW", "6a502892e8eb8d516bc188dda3e25e79f8fb4eaf",
            "fd37e7717fd6512a2be9556f6e6205527bb56596913d24ff9a4feb599ecbac95", 165705616L, 0.6f
        ),
        Klein9Adapter(
            "SexGod Doggystyle v1", "SexGod_Doggystyle_Klein9b_v1.safetensors",
            "SexGod1979/Doggystyle_Flux.2_Klein9b", "3c864264e9ceda9ce538271b2867a28abc60e164",
            "d9efd8374238e0df1f5fb0b8b1b7ddf3f9a345308a12ba88aa729edc4607833d", 662729912L, 0.5f
        ),
        Klein9Adapter(
            "Klein 9B Innies", "flux2-klein-9b-innies.safetensors",
            "CoopMeisterFresh/Flux2-Klein-9B-NSFW", "3261340249ce85cd38aedcdaeaea6a9a8bba1647",
            "b10f547849e75ae122433385b3b9a81a896e671b160ccc24b738ce8148141764", 331379664L, 0.6f
        ),
        Klein9Adapter(
            "Panties Pulled Aside", "panties_pulled_aside_klein-9b-lora.safetensors",
            "CoopMeisterFresh/Flux2-Klein-9B-NSFW", "3261340249ce85cd38aedcdaeaea6a9a8bba1647",
            "5f370d53808010541608c2a3f6be46a2beec7e8c550f8622576a4ec0b4cc0616", 41460320L, 0.6f
        ),
        Klein9Adapter(
            "SexGod Couples Nudity v2", "SEXGOD_CouplesNudity_Klein9b_v2.safetensors",
            "SexGod1979/Flux.2_Klein9b_CouplesNudity", "7611fa29dc529a2719a60c7d184801f0751b4e47",
            "91470c7ee3003a89e2ed47dbb0105f557e711d39ca3d79fe0c56156461e24d39", 331379584L, 0.6f
        ),
    )
    val byFile = entries.associateBy { it.file }
}
