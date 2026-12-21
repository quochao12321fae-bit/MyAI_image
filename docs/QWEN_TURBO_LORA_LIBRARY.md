# Qwen Image 2.1 LoRA library in MyAI

The Settings > LoRA manager is scoped to the selected Qwen Image 2.1 model IDs:
`qwen_image_2_1`, `qwen_image_2_1_turbo`, `qwen_image_2_1_omni`, and
`qwen_image_2_1_uncensored_gguf`. Catalog adapter bytes use the shared Qwen LoRA
directory while enable/strength preferences remain per-model. Every downloaded
file is validated as Safetensors and passed through the same adapter-key
normalization used by manual imports.

## Catalog

| Group | Adapter | MyAI behavior | Compatibility notes |
|---|---|---|---|
| Uncensored | ChatR Labs Uncensored Omni v0.1 | Direct download and install | PEFT Qwen Image 2.1 Base adapter; same Qwen 2.1 architecture, but not a Turbo-specific release. Experimental on Turbo. Qwen Research license. |
| Uncensored / Omni v0.2 | ChatR Labs Omni base + Turbo 8/4-step companion | Direct download on Qwen Base, merged Omni and RaymondJ GGUF | On raw Qwen Base/GGUF, MyAI enables the Omni v0.2 strength-1 adapter together with exactly one Turbo companion. The app sends both through native multi-LoRA rather than physically fusing the Omni adapter into the checkpoint, so the combination remains experimental until on-device tensor counts and fixed-seed visual A/B pass. v0.2 recipe: ER-SDE + Simple scheduler, CFG 1.0, fixed 8 or 4 steps. Not for the separate stock Qwen Turbo checkpoint. |
| Uncensored | abenzerps Qwen Image 2.1 Uncensored LoRA | Direct download and install | 33.6 MB, rank 16, 256 BF16 tensors. PEFT default-named attention A/B tensors. Qwen Image 2.1 Base source-verified; Turbo experimental. Qwen Research license (non-commercial). SHA-256 pinned. |
| Uncensored | f23gg NSFW Qwen Image 2.1 | Alternate source for existing TheseAlpacas adapter | Its 159 MB file has the exact same SHA-256 as the TheseAlpacas file already catalogued in MyAI. It is one adapter with two download mirrors, not a second distinct LoRA; the f23gg URL is primary and TheseAlpacas mirror is fallback. Turbo remains experimental. |
| Realistic | RunningHub PhotoReal10 | Source page only | Declared for Qwen Image 2.1 Base. Turbo compatibility and exact tensor naming have not been verified, so automatic installation is disabled. |
| Anime | FUSAL Turbo E6 Preview R128 | Direct download and install | Explicitly for Qwen Image 2.1 Turbo. Experimental preview; documented style/knowledge degradation. Alpha tensors are preserved during normalization. Recommended starting strength 0.7. |
| 3D | tiny.london v3 | Direct download and install | Turbo-trained, but narrowly specialized for converting oblique aerial 3D map renders into isometric pixel art. It is not a general-purpose 3D object LoRA. |
| 3D | Spellcast3D Albedo | Source page only | Requires a custom VAE decoder, condition embedding and albedo inference path; normal Transformer-LoRA loading in MyAI is insufficient. |

## Adult anatomy adapters

| Adapter | Publisher guidance | MyAI Qwen Turbo behavior |
|---|---|---|
| FemaleNudityHelper — Danrom | Requires the matching trigger token(s): `nipples` and/or `pussy`; the author says to use only the token for the visible target region. The optional `hairy pussy` variant is a separate trigger. The author explicitly warns about poor rear-view results and occasional edit failures. | Catalogued for Qwen 2.1 Base and Turbo. Base uses its regular Qwen 2.1 profile. Turbo is experimental in MyAI and forces 8 steps, Euler, CFG 1.0, and the author's nine official sigma boundaries through the native ABI. Initial strength 0.8 is a conservative MyAI trial value, not an author-validated setting. Experimental until native tensor counts and visual A/B are reviewed. |
| Genitalia Anatomy 2.1 v1 — perpetual3x | 3,689 training images, rank 64; shared trigger `zl_private_v1` plus optional one category token. Natural language is recommended first. Non-commercial license; no redistribution or commercial use without written permission. | Base is source-verified; Turbo is experimental. The native Turbo preset still runs because it belongs to the checkpoint, but the author has not published a Turbo-specific result. |
| Qwen Image 2.1 Full Body v1 — PromptPotamus | 999 full-body adult photographs, rank 16 / alpha 16, no trigger. Publisher examples use strength 0.8, 25 steps, CFG 4, ER-SDE, beta scheduler and 1792x2400 on Base. Community feedback is mixed. | Base is source-verified; Turbo is experimental. Do not copy the 25-step Base recipe into Turbo; the Turbo checkpoint stays on its own 8-step Euler/CFG1/manual-sigma schedule. |

All three adapters remain OFF until explicitly enabled. Anatomy LoRAs have independent user-controlled switches; MyAI does not auto-disable another anatomy adapter or reject a combination solely because several anatomy adapters are selected. Start by testing each alone with identical prompt, seed, size and input reference, then deliberately test combinations. Combined effects and strength interactions remain unverified on Turbo. A reported native tensor match is not a visual-quality guarantee. MyAI writes per-image provenance with each adapter's strength, native applied/compatible/skipped tensor counters when the native log reports them, and an explicit unverified state when it does not.

## Important behavior

- Catalog download never enables the adapter or master LoRA switch automatically. Users must explicitly enable the reviewed adapter and then the model-level master switch.
- Downloads are accepted only over HTTPS from `huggingface.co`, limited to 2 GiB, and are not moved into the active LoRA directory until Safetensors validation succeeds.
- The current importer maps Qwen PEFT `lora_A` / `lora_B` tensors to the native `lora_down` / `lora_up` format. Matching PEFT `.alpha` scalars are retained so the native runtime can apply alpha/rank scaling.
- Structural validation and successful APK compilation do not prove image-quality/runtime behavior on every device. Actual generation must still be tested on the target phone.

## Sources

- ChatR Labs Uncensored Omni: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1
- abenzerps Uncensored LoRA mirror and format details: https://huggingface.co/JoyFusionAI/Qwen-Image-2.1-Uncensored-LoRA (PEFT rank 16, 256 BF16 tensors, SHA-256 `00ee2cb7f00a37b097640c1880ed0d17e368e30599f34bb348fee0e8c2cc4ca1`, Qwen Research license).
- f23gg NSFW Qwen Image 2.1: https://huggingface.co/f23gg/NSFW-LORA-Qwen-Image-2.1 (same file SHA-256 as the existing TheseAlpacas adapter).
- Anime FUSAL Turbo: https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal
- tiny.london: https://huggingface.co/ktoyame/tiny-london-lora
- PhotoReal10: https://huggingface.co/RunningHubAI/rh-pipi-qwen2.1-photoreal10-lora
- Spellcast3D Albedo: https://huggingface.co/IgorAherne/spellcast3d-marigold-albedo-qwen-image-2.1
