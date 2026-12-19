# DiT image-editing capability audit

Branch: `feature/qwen21-turbo-lora-validation`

## Capability matrix from the app catalog

| Model | App capability | Native reference route | Decision |
|---|---|---|---|
| Z-Image Turbo | Text-to-image only | Z-Image has no dedicated edit preset; the former fallback was `preset=flux2` | Do not expose image editing for this checkpoint. Reject accidental native reference requests. |
| Qwen Image 2.1 Base | Image-to-image, multi-reference, inpaint-mask declared | Qwen reference preset | Editing/reference path is implemented through `reference_images`; rectangular inpaint is intentionally blocked for DiT. |
| Qwen Image 2.1 Turbo | Image-to-image, multi-reference, inpaint-mask declared | Same Qwen native kind and Qwen reference preset as Base | Same native reference path; confirm on-device output before calling it visually verified. |
| FLUX.2 Klein 4B | Image-to-image, multi-reference, inpaint-mask declared | FLUX.2 reference preset | Reference conditioning path exists; rectangular inpaint is blocked for DiT. |
| Krea 2 Turbo | Image-to-image declared | Krea Ostris edit preset | Reference conditioning path exists; app currently allows one reference image. |

## Findings

- The UI/model catalog correctly marks Z-Image Turbo as text-to-image only. Official Tongyi-MAI model-zoo documentation describes Turbo as generation-only and lists Z-Image-Edit / Z-Image-Omni-Base as separate editing variants. Those editing weights were listed as not yet released in the official model-zoo table at the time checked.
- Qwen Image 2.1 Turbo is different: the official Qwen model card describes both text-to-image and image-editing tasks with an 8-step schedule. MyAI already declares image-to-image and multi-reference support for Qwen Base and Turbo.
- The Android request builder sends Qwen/Klein references as `reference_images`; Z-Image is intentionally not included. The native engine previously routed any unrecognized reference model to the FLUX.2 preset. This could silently apply the wrong conditioning if a future UI or API path accidentally sent references to Z-Image.
- The native engine now fails closed for `DIT_MODEL_Z_IMAGE` references with an explicit unsupported-edit diagnostic rather than silently selecting `preset=flux2`.
- DiT rectangular mask/inpaint is deliberately rejected in the Android request path; do not advertise that mode as working merely because a model catalog entry lists it. Qwen/Klein reference-based editing and pixel-preserving mask editing are separate capabilities.

## LoRA state

The existing Qwen LoRA pipeline already has:
- shared adapter payload storage for Qwen Base and Turbo, with per-model enable/strength settings;
- Safetensors validation and PEFT key normalization;
- a master switch defaulting OFF and adapters defaulting OFF unless explicitly verified;
- an eight-adapter runtime limit and native path validation;
- catalog entries split by Base/Turbo target, including experimental status.

A catalog download or successful Safetensors parse is not proof of visual effect. Keep the current distinction between downloadable, structurally valid, architecture-compatible, and visually verified. Do not mark Base-trained adapters as verified on Turbo without fixed-seed tests and nonzero native tensor-match logs.

## Verification still required

1. Build the Android APK and native DiT engine for the target ABI.
2. On a supported Snapdragon device, run Qwen Base and Qwen Turbo with one reference image, then multiple reference images, recording native logs and output images.
3. Verify that each request reports nonzero matched LoRA tensors when an adapter is enabled, and compare OFF / zero-strength / nonzero-strength outputs with fixed seed.
4. Verify that Z-Image Turbo rejects a direct reference-image request with the new diagnostic.
5. Do not claim visual editing is verified until the device tests pass.

## External model references

- Tongyi-MAI Z-Image model zoo: https://huggingface.co/Tongyi-MAI/Z-Image-Turbo
- Official Z-Image repository: https://github.com/Tongyi-MAI/Z-Image
- Qwen Image 2.1 Turbo model card: https://huggingface.co/Qwen/Qwen-Image-2.1-Turbo
