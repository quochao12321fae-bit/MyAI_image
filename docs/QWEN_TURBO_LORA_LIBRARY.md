# Qwen Image 2.1 LoRA library in MyAI

The Settings > LoRA manager is scoped to `qwen_image_2_1` and
`qwen_image_2_1_turbo`. Catalog downloads are stored under the selected model's
private `loras/` directory. Every downloaded file is validated as Safetensors
and passed through the same adapter-key normalization used by manual imports.

## Catalog

| Group | Adapter | MyAI behavior | Compatibility notes |
|---|---|---|---|
| Uncensored | ChatR Labs Uncensored Omni v0.1 | Direct download and install | PEFT Qwen Image 2.1 Base adapter; same Qwen 2.1 architecture, but not a Turbo-specific release. Experimental on Turbo. Qwen Research license. |
| Realistic | RunningHub PhotoReal10 | Source page only | Declared for Qwen Image 2.1 Base. Turbo compatibility and exact tensor naming have not been verified, so automatic installation is disabled. |
| Anime | FUSAL Turbo E6 Preview R128 | Direct download and install | Explicitly for Qwen Image 2.1 Turbo. Experimental preview; documented style/knowledge degradation. Alpha tensors are preserved during normalization. Recommended starting strength 0.7. |
| 3D | tiny.london v3 | Direct download and install | Turbo-trained, but narrowly specialized for converting oblique aerial 3D map renders into isometric pixel art. It is not a general-purpose 3D object LoRA. |
| 3D | Spellcast3D Albedo | Source page only | Requires a custom VAE decoder, condition embedding and albedo inference path; normal Transformer-LoRA loading in MyAI is insufficient. |

## Important behavior

- Catalog download never switches on the master LoRA toggle automatically.
- The downloaded adapter is enabled in the per-adapter list; users must separately enable the master switch.
- Downloads are accepted only over HTTPS from `huggingface.co`, limited to 2 GiB, and are not moved into the active LoRA directory until Safetensors validation succeeds.
- The current importer maps Qwen PEFT `lora_A` / `lora_B` tensors to the native `lora_down` / `lora_up` format. Matching PEFT `.alpha` scalars are retained so the native runtime can apply alpha/rank scaling.
- Structural validation and successful APK compilation do not prove image-quality/runtime behavior on every device. Actual generation must still be tested on the target phone.

## Sources

- ChatR Labs Uncensored Omni: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1
- Anime FUSAL Turbo: https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal
- tiny.london: https://huggingface.co/ktoyame/tiny-london-lora
- PhotoReal10: https://huggingface.co/RunningHubAI/rh-pipi-qwen2.1-photoreal10-lora
- Spellcast3D Albedo: https://huggingface.co/IgorAherne/spellcast3d-marigold-albedo-qwen-image-2.1
