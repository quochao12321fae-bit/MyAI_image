# Qwen Image 2.1 Uncensored — experimental model intake

This document tracks two separate community checkpoints for evaluation. They are **not yet enabled as runnable Local Dream models**. Do not register them as ordinary Qwen model packages until the runtime accepts their exact transformer and text-encoder formats.

## 1. ChatR Labs Qwen Image 2.1 Uncensored Omni (merged)

- Repository: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized
- Base: `Qwen/Qwen-Image-2.1`
- Change: rank-128 Omni adapter merged into the base transformer at strength 1.0, then quantized.
- Purpose: text-to-image and image editing.
- Formats listed by the publisher: GGUF, FP8, INT8, NVFP4 and NF4.
- The repository distributes **quantized transformer weights only**. The text encoder and VAE are unchanged and must be sourced separately.
- License: Qwen Research License Agreement; the publisher states non-commercial research/evaluation only unless separately licensed.
- Checksums: use the publisher's `SHA256SUMS`; MyAI must verify hashes before marking files ready.

### MyAI integration status

**DOWNLOAD/INSPECTION ONLY — NOT VERIFIED FOR LOCAL DREAM INFERENCE.**

Do not point the current Qwen package loader at these weights blindly. Current MyAI Qwen package uses a Qwen3-VL-8B GGUF + vision projection + tokenizer + VAE layout. The Omni repository says transformer-only and its text encoder/VAE are separate. Confirm exact file variants and loader ABI before enabling inference.

## 2. RaymondJ Qwen-Image-2.1 Uncensored GGUF

- Repository: https://huggingface.co/RaymondJ/Qwen-Image-2.1-Uncensored-GGUF
- Base: `Qwen/Qwen-Image-2.1`
- Purpose: GGUF transformer quantizations for local text-to-image.
- Publisher's recommended balance: Q4_K_M.
- Publisher's documented companion files:
  - Text encoder BF16: `text_encoders/qwen3vl_8b_bf16.safetensors` (17.53 GB)
  - Text encoder INT8 ConvRot: `text_encoders/qwen3vl_8b_int8_convrot.safetensors` (9.35 GB)
  - VAE: `vae/qwen_image_2.1_vae_bf16.safetensors` (676 MB)
- License: Qwen Research License Agreement.

### Published transformer sizes

| Variant | File | Approx. size |
|---|---|---:|
| BF16 | `qwen-image-2.1-UC-BF16.gguf` | 14.23 GB |
| FP8 | `qwen-image-2.1-UC-fp8.safetensors` | 6.63 GB |
| INT8 ConvRot | `qwen-image-2.1-UC-int8_convrot.safetensors` | 6.76 GB |
| NVFP4 | `qwen-image-2.1-UC-NVFP4.gguf` | 4.05 GB |
| Q8_0 | `qwen-image-2.1-UC-Q8_0.gguf` | 7.59 GB |
| Q6_K | `qwen-image-2.1-UC-Q6_K.gguf` | 5.88 GB |
| Q5_K_M | `qwen-image-2.1-UC-Q5_K_M.gguf` | 5.22 GB |
| Q4_K_M | `qwen-image-2.1-UC-Q4_K_M.gguf` | 4.60 GB |
| Q4_0 | `qwen-image-2.1-UC-Q4_0.gguf` | 4.15 GB |

The publisher also documents a ComfyUI workflow using the maintained `leejet/ComfyUI-GGUF` fork, Qwen Image 2.1 text encoder and VAE. These instructions are for ComfyUI, not proof that MyAI's Android Local Dream engine supports the same GGUF path.

### MyAI integration status

**DOWNLOAD/INSPECTION ONLY — NOT VERIFIED FOR LOCAL DREAM INFERENCE.**

The existing Android download manager accepts the app's registered package layout and the current native Qwen path expects the app's Qwen DiT components. Do not mark this GGUF as installed/runnable until the embedded native engine and external Local Dream API are tested with the exact GGUF transformer + matching text encoder + VAE.

## Safe implementation plan

1. Keep both checkpoints separate from the existing Qwen Base and Turbo directories. Never overwrite existing weights.
2. Download into dedicated model IDs and use resumable transfers, free-space checks, SHA-256 verification, and atomic rename from `.part`.
3. Store a manifest containing the exact repository revision, filenames, file sizes, hashes, license, and companion-file mapping.
4. Validate the GGUF magic/header and Safetensors header as appropriate; do not run the LoRA validator on merged full-model checkpoints.
5. Add a runtime capability gate. Until native Local Dream and HTTP backend tests pass, expose these as experimental downloads only and do not offer Generate.
6. Verify actual inference on both embedded and external backend modes. A successful download or model load is not proof of correct tensor application or image generation.
7. Preserve the existing Qwen Base/Turbo package definitions and their current tests.

## Source references

- Omni model card: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized
- GGUF model card and file list: https://huggingface.co/RaymondJ/Qwen-Image-2.1-Uncensored-GGUF
- GGUF ComfyUI instructions: https://github.com/leejet/ComfyUI-GGUF

All sizes and file mappings above are publisher-reported and must be rechecked against the selected repository revision at download time.
