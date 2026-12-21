# Qwen Image 2.1 Uncensored — MyAI integration

This branch registers two dedicated, isolated model entries and their component download packages. Both use the existing Local Dream `qwen21` native pipeline and the existing Qwen3-VL text encoder / vision projection / Qwen Image 2.1 VAE layout. They do not overwrite the original Qwen Base or Qwen Turbo directories.

> Runtime status: experimental. Package metadata, native routing and LoRA recipe checks are implemented; the embedded Android engine and external HTTP backend still require on-device inference validation and A/B image tests before these models can be described as fully verified.

## 1. ChatR Labs Qwen Image 2.1 Uncensored Omni (pre-merged)

- Repository: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized
- Transformer file selected by MyAI: `qwen-image-2.1-step90000-Q4_K_M.gguf` (~4.47 GB).
- This is Qwen Image 2.1 with ChatR Labs Omni rank-128 adapter merged at strength 1.0, then quantized.
- Required local package layout:
  - `dit.gguf` — selected pre-merged Omni Q4_K_M transformer.
  - `llm.gguf` — Qwen3-VL-8B text encoder.
  - `llm_vision.gguf` — Qwen3-VL vision projection for native image editing.
  - `tokenizer.json` — Qwen3-VL tokenizer.
  - `vae.safetensors` — Qwen Image 2.1 VAE.
  - `QWEN_IMAGE_2_1` marker — created after all required files download.
- MyAI uses the same Qwen3-VL and VAE package components as its existing Qwen Image 2.1 installation. The transformer is isolated in `qwen_image_2_1_omni/`.
- Regular generation: 35 steps, CFG 5.0, ER-SDE (Euler is also exposed).
- Turbo options:
  - 8-step Turbo LoRA: `chatrlabs-omni-turbo-8step-fp32.safetensors`, strength 1.0, CFG 1.0, Euler, 8 steps.
  - 4-step Turbo LoRA: `chatrlabs-omni-turbo-4step-fp32.safetensors`, strength 1.0, CFG 1.0, Euler, 4 steps.
- Do **not** install `chatrlabs-omni-lora-v0.1-bf16.safetensors` for this model: Omni is already merged into the transformer. MyAI's compatibility registry rejects double application.
- The 4-step adapter is publisher-listed but its quantized-transformer performance is not established by the source benchmark. It remains experimental.

## 2. RaymondJ Qwen Image 2.1 Uncensored GGUF (original base, quantized)

- Repository: https://huggingface.co/RaymondJ/Qwen-Image-2.1-Uncensored-GGUF
- Transformer file selected by MyAI: `qwen-image-2.1-UC-Q4_K_M.gguf` (~4.60 GB).
- This is a quantization of the original Qwen Image 2.1 base weights. It is **not** a separate Omni/NSFW fine-tune; the publisher describes it as uncensored because the release has no built-in safety checker/content filter.
- Required local package layout:
  - `dit.gguf` — Q4_K_M transformer.
  - `llm.gguf` — Qwen3-VL-8B text encoder.
  - `llm_vision.gguf` — Qwen3-VL vision projection for native image editing.
  - `tokenizer.json` — Qwen3-VL tokenizer.
  - `vae.safetensors` — Qwen Image 2.1 VAE.
  - `QWEN_IMAGE_2_1` marker — created after all required files download.
- The transformer is isolated in `qwen_image_2_1_uncensored_gguf/`.
- Default base-weight recipe: 20 steps, CFG 6.0, Euler.
- For ChatR Labs Omni Turbo modes on this unmodified base, MyAI requires the Omni v0.1 adapter plus exactly one Turbo adapter:
  - `chatrlabs-omni-lora-v0.1-bf16.safetensors` at strength 1.0, and
  - either `chatrlabs-omni-turbo-8step-fp32.safetensors` or `chatrlabs-omni-turbo-4step-fp32.safetensors` at strength 1.0.
- This original-base route sends both adapters through the native multi-LoRA interface rather than physically rewriting/fusing the downloaded GGUF file. The source's documented recipe fuses Omni v0.1 into the base before loading Turbo; MyAI's additive native adapter path must therefore be treated as experimental until tensor application and output quality are verified against the published pipeline.
- MyAI disables Turbo selection until the Omni v0.1 file is installed. The two Turbo companions are mutually exclusive.

## 3. LoRA source and exact recipes

Repository: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1

| File | Use | Strength | Steps / CFG |
|---|---|---:|---:|
| `chatrlabs-omni-lora-v0.1-bf16.safetensors` | Omni base adapter, only on original-base GGUF route | 1.0 | regular 35 / CFG 5 |
| `chatrlabs-omni-turbo-8step-fp32.safetensors` | Omni 8-step distilled adapter | 1.0 | 8 / CFG 1 |
| `chatrlabs-omni-turbo-4step-fp32.safetensors` | Omni 4-step distilled adapter | 1.0 | 4 / CFG 1 |

Turbo uses Euler and the Qwen FlowMatch default schedule with no terminal sigma stretch (`shift_terminal=None` in the publisher's Diffusers recipe). The native Android ABI exposes the sampling method and steps, but not a separate explicit `shift_terminal` field; the exact sigma schedule must be checked in native inference logs / output comparison. Turbo modes are experimental until that comparison is done.

The Omni v0.1 file SHA256 published by ChatR Labs is not stored as a fixed install guarantee here; the two Turbo adapter SHA256 values are pinned in the app catalog. Every download must still complete header validation before it is offered for activation.

## 4. MyAI implementation and guardrails

- Separate model IDs and directories:
  - `qwen_image_2_1_omni`
  - `qwen_image_2_1_uncensored_gguf`
- Uses the existing multi-file Local Dream download manager, resumable transfers, required-file verification, and Qwen marker.
- Uses shared DiT adapter storage with per-model enabled/strength settings.
- PEFT adapter names are validated/normalized by the Qwen Safetensors importer before native use.
- Turbo 8-step and Turbo 4-step cannot be enabled at the same time.
- Merged Omni refuses the separate Omni v0.1 adapter to prevent double application.
- Original-base GGUF requires Omni v0.1 at strength 1.0 for Turbo; disabling the companion disables its Turbo adapter.
- Turbo adapters are locked to the two dedicated new checkpoints and are not offered on the original MyAI Qwen Base/Turbo entries.
- Native code enforces Turbo step count and CFG and keeps the existing official Qwen Turbo sigma table unchanged.
- The app must verify applied native tensor counts; a successful download or request handoff is not proof of applied LoRA or image quality.

## 5. Hardware and storage

The selected Q4 transformer is ~4.5–4.6 GB. The full MyAI package includes additional text-encoder, vision projection and VAE assets; the catalog reserves approximately 12.5 GB for each model package. Actual memory consumption during inference is higher than transformer file size and depends on device, backend and image resolution. MyAI currently gates these models to supported Snapdragon DiT devices and uses the existing 16 GB RAM recommendation.

## 6. License

Both repositories are marked with the Qwen Research License. Check the current license text and any publisher-specific notice before redistribution or commercial use. Do not describe these as commercially redistributable by default.

## Sources

- ChatR Labs quantized Omni checkpoint and file list: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized
- ChatR Labs Omni LoRA model card, including 8-step and 4-step recipes: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1
- RaymondJ uncensored GGUF model card, companion files and file sizes: https://huggingface.co/RaymondJ/Qwen-Image-2.1-Uncensored-GGUF

File sizes and exact upstream names are publisher-reported. Recheck them against the repository revision whenever the download catalog is updated.
