# Qwen Image 2.1 Turbo LoRA compatibility and validation plan

This document is the acceptance matrix for the MyAI LoRA manager. It deliberately separates **downloadable**, **structurally valid**, **architecture-compatible**, and **visually verified**. A successful Safetensors parse is not proof that an adapter changes generated images.

## Model targets

- Base: `qwen_image_2_1` / `Qwen/Qwen-Image-2.1`
- Turbo: `qwen_image_2_1_turbo` / `Qwen/Qwen-Image-2.1-Turbo`

Do not treat shared Transformer module names as proof of equivalent training behavior.

## Current compatibility matrix

| Category | Candidate | Target | Current decision |
|---|---|---|---|
| Uncensored / Omni | ChatRLabs Omni v0.1 | Base model | Base-only catalog entry. Do not advertise as a direct Turbo adapter. |
| Uncensored / Omni Turbo | ChatR Labs Omni v0.2 + one matching Turbo 8/4-step adapter | Qwen Image 2.1 Base + Omni v0.2, or pre-merged Omni checkpoint | MyAI exposes the pair experimentally on regular `qwen_image_2_1`, the Omni-merged checkpoint and RaymondJ raw-base GGUF. On regular Base/GGUF, both adapters are sent through native multi-LoRA at strength 1.0; MyAI does not physically fuse Omni into the checkpoint as the publisher's workflow does. Use ER-SDE + Simple scheduler, CFG 1.0, fixed 8 or 4 steps. This remains experimental until native tensor counters and fixed-seed image A/B pass. It is still not compatible with the separate stock `qwen_image_2_1_turbo` checkpoint. |
| Photorealism | PhotoReal10 | Qwen Image 2.1 Base | Source-only until its exact tensor layout and runtime matching are verified. |
| Quality | Mayradai Quality | Qwen Image 2.1 Base | Base-targeted; Turbo remains experimental because the author has not verified Turbo inference. |
| Anime | FUSAL E6 Preview R128 | Qwen Image 2.1 Turbo | Turbo-specific experimental preview. Use alone; start at 0.7; fixed Turbo 8-step schedule. Known style/knowledge degradation. |
| 3D | tiny.london v3 | Qwen Image 2.1 Turbo | Downloadable only as a narrow specialist: aerial London 3D tiles to isometric pixel-art map. Not a general-purpose 3D adapter. |
| 3D general-purpose | No verified candidate found | Qwen Image 2.1 Turbo | Do not provide a fake download entry. Keep unavailable until a Turbo-trained general 3D adapter is found and tested. |

| Adult anatomy | FemaleNudityHelper | Qwen Image 2.1 Turbo | Turbo-specific instructions call for the exact official 8-step sigmas, Euler and CFG 1.0; experimental in MyAI until the actual tensor counters and fixed-seed visual A/B are reviewed. Trigger tokens are required by the author. |
| Adult anatomy | Genitalia Anatomy 2.1 v1 | Qwen Image 2.1 Base | Base-targeted source-verified, non-commercial only. Rank 64 / 3,689 training images. |
| Adult anatomy | Genitalia Anatomy 2.1 v1 | Qwen Image 2.1 Turbo | Experimental; use the checkpoint's official Turbo schedule, but do not claim the Base-trained adapter is visually verified on Turbo. |
| Adult anatomy | Qwen Image 2.1 Full Body v1 | Qwen Image 2.1 Base | Base-targeted source-verified; rank 16 / alpha 16. Author's 25-step ER-SDE / beta recipe is Base-only. |
| Adult anatomy | Qwen Image 2.1 Full Body v1 | Qwen Image 2.1 Turbo | Experimental only. Do not transfer the Base 25-step recipe to Turbo; keep Turbo's native 8-step Euler / CFG 1 / official sigma preset. |

## Required pre-download validation

1. Request only the Safetensors header using an HTTP byte-range request. If the host does not support a safe partial-header request, explain that preflight is unavailable and do not claim pre-download verification.
2. Validate the Safetensors header length, JSON, tensor descriptors, dtype, dimensions, byte offsets, payload bounds, and non-overlapping ranges.
3. Require complete LoRA pairs (`lora_A/lora_B` or `lora_down/lora_up`); reject unmatched or duplicate pairs.
4. For Qwen PEFT adapters, require Qwen Transformer module paths and reject text-encoder, VAE, unrelated architecture, path traversal, and unsupported tensor layouts.
5. Compare the adapter's declared base model / repository metadata and catalog allow-list against the selected model ID. Base-only adapters must never be silently enabled on Turbo.
6. Validate rank consistency, alpha scalar shape/dtype, and expected module coverage. Unknown formats remain source-only; do not normalize them speculatively.
7. Only after preflight passes, download to a temporary file, verify exact length and SHA-256 when a pinned digest is available, validate the complete payload again, then atomically move it into the active LoRA directory.

## Required runtime-effect test

For each catalog adapter and target device:

- Generate a baseline with LoRA OFF and save prompt, negative prompt, seed, resolution, steps, sampler, backend, model revision, and output SHA-256.
- Generate again with the same settings and seed, LoRA ON at the adapter's documented strength.
- Generate a third time with the adapter enabled at strength 0.0.
- Confirm the strength-0 result matches the baseline deterministically (or within the backend's documented nondeterminism tolerance).
- Confirm the nonzero-strength result differs from baseline, and inspect a category-specific expected effect. A changed image alone is not sufficient proof of correct effect.
- Record native per-file logs for applied / compatible and incompatible-skipped tensor counts. MyAI stores these counters in the image provenance when reported; no report remains UNKNOWN. Fail the test if the runtime accepts the file but matches zero tensors.
- Test both text-to-image and image editing when the adapter claims to support both.

## Release gate

A LoRA may be labelled **Verified on Turbo** only after:
- pre-download metadata/header validation passes;
- full-file validation and hash check pass;
- runtime reports nonzero matched adapter modules;
- downloaded/imported adapters remain OFF until explicit user activation;
- fixed-seed OFF / zero-strength / nonzero-strength comparison passes;
- a human-reviewed sample confirms the intended category effect;
- the exact model, backend, device, adapter revision, and test settings are recorded.

## Source references

- Qwen Image 2.1 Turbo model and its 8-step sampling behavior: https://huggingface.co/Qwen/Qwen-Image-2.1-Turbo
- FUSAL's explicit separation of Base and Turbo adapters, plus Turbo preview limitations: https://huggingface.co/MicksHF/Qwen-Image-2.1-Anime-Fusal
- tiny.london's Turbo base, required input format, and narrow task scope: https://huggingface.co/ktoyame/tiny-london-lora
- ChatRLabs Omni and the required two-stage Omni-fuse + Turbo-adapter recipe: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1
- PhotoReal10 source (Base-targeted; Turbo not established): https://huggingface.co/RunningHubAI/rh-pipi-qwen2.1-photoreal10-lora
