# CyberRealistic XL v10 — Reference Reconstruction Architecture

Status: design baseline; runtime implementation is not yet claimed complete.
Base branch: `myai-next-localdream`
Base commit: `b0ee6e04378f7968df0b57b16bd3f8394c11bcfb`

## 1. Problem statement

CyberRealistic XL v10 currently reaches the Local Dream SDXL backend through the generic image-to-image path. The Android client sends one reference image as `image` plus `denoise_strength`. The native SDXL pipeline encodes that image through the VAE and denoises the latent. This is not equivalent to an image-understanding or structure-conditioned editing model.

The current SDXL path has no verified ControlNet residual input, IP-Adapter image embedding input, or multi-reference fusion path. Do not expose these as supported until native tensor inputs and model assets are integrated and tested.

## 2. Verified issues in current code

- `LocalDreamImageSynthesizer.kt` scales the reference directly to the requested width/height with `Bitmap.createScaledBitmap`. If source and output aspect ratios differ, geometry is distorted.
- `GenerationConfigUiState.editStrength` defaults to `0.65f`. This can permit substantial source drift for structure-preserving edits.
- The generic SDXL reference path accepts exactly one reference image. Multiple images must not be silently ignored.
- `PipelineSdxl.hpp` exposes VAE img2img support when the VAE encoder is present, but its UNet execution currently receives only the standard SDXL conditioning tensors (latents, timestep, text hidden states, pooled text embeddings, and time IDs). There is no verified ControlNet residual or IP-Adapter image-conditioning input in this path.
- The Android prompt preflight currently rejects CLIP prompts above the reported tokenizer maximum. Native SDXL has chunked dual-CLIP encoding and dynamic UNet context patching in some packages, but package-specific `fixed_chunks` / patch availability must be checked before changing the guard.

## 3. Target architecture

Implement a model-specific pipeline, selected only for `cyber_realistic_v10` and compatible SDXL derivatives:

1. **Reference intake and geometry**
   - Read EXIF orientation before analysis.
   - Preserve source aspect ratio; never stretch a reference to a different ratio.
   - Offer explicit policies: Match source ratio (default), Center crop, and Fit with padding.
   - Keep an immutable SHA-256 snapshot of every reviewed source image.
   - Reject unsupported multi-reference requests rather than silently selecting the first image.

2. **Reference understanding (preflight)**
   - Run a vision-language analysis pass before diffusion when a compatible local VLM is available.
   - Produce structured observations: subject count, pose, camera angle, framing, body/face attributes, clothing, object positions, lighting, background, and uncertain regions.
   - Convert observations into a preservation plan and let the user review it.
   - The VLM output is descriptive guidance only; it is not a substitute for spatial conditioning.

3. **Spatial conditioning**
   - Add independent optional ControlNet branches: OpenPose for pose, Depth for 3D layout, Canny/Lineart for contours and composition.
   - Each branch must have its own compatible SDXL weights, preprocessing implementation, strength, start/end step, and native tensor validation.
   - The UNet must receive the actual residual tensors at the correct down/mid/up blocks. UI toggles without these tensors are forbidden.
   - If the QNN graph cannot accept the added tensors, use a separately validated MNN/OpenCL SDXL graph or report the feature unsupported. Do not silently fall back to plain img2img.

4. **Appearance and identity conditioning**
   - Add an SDXL IP-Adapter path only after a compatible image encoder, projection weights, and attention injection points are available.
   - Keep identity/reference strength independent from ControlNet strength and text prompt guidance.
   - Do not claim exact identity preservation; expose a similarity/consistency diagnostic and user-controlled trade-off.

5. **Regional editing**
   - Use full-resolution masks for localized edits.
   - Preserve pixels outside the mask exactly where the selected edit mode promises preservation.
   - Keep mask feathering and latent-space mask behavior explicit and testable.

6. **LoRA**
   - Add SDXL LoRA loading as a separate adapter subsystem, not as the DiT LoRA mechanism.
   - Validate SDXL UNet, CLIP-L, and CLIP-G tensor keys and shapes.
   - Report partial application, unsupported keys, rank/alpha, and effective strength.
   - Apply LoRA before inference and verify the actual target tensors changed.

7. **Quality and diagnostics**
   - Record source hash, aspect policy, model/backend, seed, scheduler, steps, CFG, denoise strength, ControlNet/IP-Adapter weights, LoRAs, and warnings in output provenance.
   - Evaluate geometry/pose/edge similarity and image quality separately.
   - A retry must not silently change the source image, aspect policy, or conditioning configuration.

## 4. Safe rollout phases

### Phase A — correctness fixes (no new model weights)
- Add source-aspect-preserving reference preparation.
- Change the CyberRealistic reference-edit preset to a conservative denoise default (initial target 0.30; user can override).
- Add a warning when output dimensions would crop or pad the source.
- Add tests for aspect handling, orientation, source immutability, and denoise preset routing.
- Verify output provenance reports the actual values used.

### Phase B — reference analysis
- Connect the existing local VLM capability to the image-edit preflight.
- Show the scene/pose/identity preservation plan and uncertainty list before generation.
- Keep analysis optional and fully local.

### Phase C — spatial conditioning
- Prototype SDXL OpenPose ControlNet first, then Depth and Canny.
- Validate one control branch at a time on MNN/OpenCL before considering QNN.
- Measure pose/edge adherence and latency on supported devices.

### Phase D — appearance conditioning and adapters
- Add IP-Adapter SDXL after Phase C has stable reference geometry.
- Add SDXL LoRA loading and A/B verification independently.
- Only then expose multi-reference fusion.

## 5. Acceptance criteria

- Reference is never geometrically stretched.
- Same seed/settings produce deterministic output where backend permits determinism.
- Low-denoise reference edit retains composition more closely than the current 0.65 baseline.
- Pose/Depth/Canny controls demonstrably alter their intended conditioning path; disabling a control removes its residual input.
- IP-Adapter demonstrably contributes image embeddings to the SDXL attention path.
- Unsupported assets, missing patches, or incompatible tensor shapes fail with an actionable error; no silent plain-img2img fallback.
- Unit tests pass, Android build passes, and at least one physical-device generation test is recorded before declaring a feature supported.

## 6. Important limitation

ControlNet, IP-Adapter, and SDXL LoRA are not implemented by adding catalog entries or prompt text. They require model assets plus native preprocessing, tensor wiring, memory planning, and runtime tests. This document defines the implementation contract; it does not claim those runtime features already exist.
