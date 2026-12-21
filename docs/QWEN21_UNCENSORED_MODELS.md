# Qwen Image 2.1 Uncensored — MyAI integration (Omni v0.2)

This branch adds two isolated Qwen Image 2.1 community checkpoints and their download/LoRA recipes. Existing Qwen Base and Qwen Turbo installations are not overwritten.

> Runtime status: **experimental pending device inference**. The app catalog, package layout, SHA verification, Kotlin selection logic and native Qwen Turbo validation are implemented. A successful download or model initialization is not proof that every LoRA tensor was applied. Embedded and external Local Dream image tests and native applied-tensor evidence are still required.

## 1. ChatR Labs Qwen Image 2.1 Uncensored Omni v0.2 (pre-merged)

- Model card: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized
- Transformer: `omni_v0.2/qwen-image-2.1-omni-v0.2-Q4_K_M.gguf` (~4.47 GB)
- Source path: `chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized/omni_v0.2/` (the `step90000` GGUF files at the repository root are the older v0.1 release; do not substitute them for Omni v0.2).
- SHA-256: `aa9d9039e239e5a0d81e5660e1bc4374cc01f65a7fdcec96388b170d48e96a03`
- The Omni v0.2 rank-128 adapter is already merged into this Qwen Image 2.1 transformer and then quantized. Do not load the Omni base adapter again.
- Local Dream package layout:
  - `dit.gguf` — Omni v0.2 Q4_K_M transformer.
  - `llm.gguf` — Qwen3-VL-8B text encoder (same companion used by MyAI's Qwen Image 2.1 package).
  - `llm_vision.gguf` — Qwen3-VL vision projection for native image editing.
  - `tokenizer.json` — Qwen3-VL tokenizer.
  - `vae.safetensors` — Qwen Image 2.1 VAE.
  - `QWEN_IMAGE_2_1` marker created after all required files download.
- Dedicated storage ID: `qwen_image_2_1_omni`.
- Regular recipe: 35 steps, CFG 5.0, ER-SDE (Euler is offered as an alternative).
- Turbo recipe: load exactly one companion adapter:
  - 8-step: `chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors`, strength 1.0, ER-SDE + Simple scheduler, 8 steps, CFG 1.0.
  - 4-step: `chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors`, strength 1.0, ER-SDE + Simple scheduler, 4 steps, CFG 1.0.
- The two Turbo adapters are mutually exclusive. The Omni v0.2 base adapter is rejected for this checkpoint because the base is already merged.

## 2. RaymondJ Qwen Image 2.1 Uncensored GGUF (original Qwen base, quantized)

- Model card: https://huggingface.co/RaymondJ/Qwen-Image-2.1-Uncensored-GGUF
- Transformer: `qwen-image-2.1-UC-Q4_K_M.gguf` (~4.60 GB).
- SHA-256: `e79c8a009f2ecbdb6c70fd663d9aea9ee304a0d91f347e4169a756b8ad141b41`
- This is the original Qwen Image 2.1 base transformer in GGUF format, not an Omni v0.2 fine-tune. The publisher states there is no built-in safety checker in this release; that does not mean the weights are an NSFW-trained fine-tune.
- Uses the same Qwen3-VL encoder, vision projection, tokenizer and Qwen Image 2.1 VAE files as MyAI's existing Qwen package.
- Dedicated storage ID: `qwen_image_2_1_uncensored_gguf`.
- Default original-base recipe (without Omni adapters): 20 steps, CFG 6.0, Euler with the Simple noise scheduler. When CFG is above 1.0 and the negative prompt is blank, MyAI sends a single space to activate True CFG.
- If using the Omni v0.2 recipe on this original base:
  1. Install and enable `chatrlabs-omni-lora-v0.2-bf16.safetensors` at strength 1.0.
  2. For standard generation, MyAI selects 35 steps, CFG 5.0, ER-SDE + Simple noise scheduler.
  3. For Turbo, also enable exactly one matching v0.2 Turbo companion at strength 1.0: 8 steps or 4 steps, CFG 1.0, ER-SDE + Simple scheduler.
- The original-base path passes Omni v0.2 + one Turbo companion as two native runtime LoRAs. The publisher's documented recipe fuses Omni into the base before applying Turbo. The Android engine does not rewrite the GGUF file to physically fuse Omni, so this additive native composition remains experimental until tensor-application and image A/B tests confirm equivalence.

## 3. Existing Qwen Image 2.1 Base — Omni v0.2 + Turbo v0.2

- Existing model ID: `qwen_image_2_1`; original Qwen Image 2.1 FP8 transformer, not the stock Qwen Turbo checkpoint.
- MyAI now allows the Omni v0.2 base adapter at strength 1.0 and exactly one Turbo v0.2 companion at strength 1.0 on this Base checkpoint.
- One-click download and Quick Controls pair Omni with Turbo; Turbo is locked until the Omni adapter is installed and selected. Turning Omni off also turns Turbo off.
- Turbo 8-step recipe: 8 steps, CFG 1.0, ER-SDE sampler + Simple noise scheduler.
- Turbo 4-step recipe: 4 steps, CFG 1.0, ER-SDE sampler + Simple noise scheduler.
- This is an experimental additive native multi-LoRA composition, not a physically fused checkpoint. Although the Base model shares Qwen Image 2.1 transformer architecture, compatibility is not considered verified until real device logs show native tensor application for both adapters and fixed-prompt/fixed-seed A/B confirms the intended Turbo effect.
- The LoRA UI and repository prevent a Turbo adapter from being enabled without the Omni base companion, prevent both 4/8-step adapters from being enabled together, and keep all adapter choices opt-in.

## 4. v0.2 LoRA downloads and SHA pins

Model card / folder: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/tree/main/omni_v0.2

| File | Target | Strength | Recipe | SHA-256 |
|---|---|---:|---|---|
| `chatrlabs-omni-lora-v0.2-bf16.safetensors` | Existing Qwen Base and original-base RaymondJ GGUF | 1.0 | Standard Omni 35 steps, CFG 5 | `ec8559183051f031d94ccc1c86728200aa5f1429317f19b0db7ab7ee809fcb78` |
| `chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors` | Qwen Base, merged Omni checkpoint, and RaymondJ GGUF (Omni companion required on raw Base) | 1.0 | ER-SDE + Simple, 8 steps, CFG 1 | `cc3ede9ea9c73f37c599a1de3f19406c5a243ea0646a5efe7123d5ae8e8c2aa4` |
| `chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors` | Qwen Base, merged Omni checkpoint, and RaymondJ GGUF (Omni companion required on raw Base) | 1.0 | ER-SDE + Simple, 4 steps, CFG 1 | `e578eab5051599d5231ca11e6695386d604d737b324b49140a206e77890a7e47` |

The v0.2 model card documents standard generation at 35 steps / CFG 5 and the matching Turbo adapters at 8 and 4 steps / CFG 1. The merged Omni v0.2 transformer repository also distributes paired Turbo v0.2 adapters.

## 5. Runtime behavior and current limits

- Both entries use Local Dream backend type `qwen21`, native DiT engine and the Qwen marker `QWEN_IMAGE_2_1`.
- GGUF transformer loading uses the existing `dit.gguf` fallback in the Local Dream Qwen loader. Encoder, vision projector and VAE files are reused from the existing MyAI Qwen model package.
- Every download stays in its own model directory; the original Qwen Base and Turbo directories are unchanged.
- Transformer SHA-256 values are pinned and verified before installation is accepted. LoRA SHA-256 values are pinned and verified by the LoRA downloader. All Safetensors adapters are structurally validated and Qwen PEFT keys are normalized before native generation.
- The C++ pipeline checks the selected v0.2 Turbo filename, enforces steps/CFG, requires Omni v0.2 on raw Qwen Base and RaymondJ GGUF, and rejects using both step adapters at once. The original Qwen Turbo model's custom sigma table is unchanged.
- The native ABI was extended to pass `sample_method` and a separate noise `scheduler` to stable-diffusion.cpp. MyAI now sends `er_sde + simple` for standard Omni and Turbo 4/8-step v0.2 workflows; stock Qwen Image 2.1 Turbo retains its separate Euler schedule. The ABI still does not expose a dedicated `shift_terminal` field; Turbo leaves custom sigmas unset and uses the native FlowMatch default without an explicit terminal stretch. Exact sigma parity therefore still requires device A/B validation against the publisher's Diffusers/ComfyUI recipe.
- The app verifies Safetensors tensor structure before activating LoRAs. The generic MyAI NSFW image-blanking pass is skipped only for these two explicitly selected Uncensored model IDs; all other model pipelines retain their existing checker. Native log counters (applied/compatible/skipped tensors) and fixed-prompt/fixed-seed image comparisons remain necessary before upgrading EXPERIMENTAL to VERIFIED.
- These two entries are restricted to the embedded QNN HTP backend in the catalog. External Local Dream HTTP is intentionally not advertised because the remote server's model storage, two-field sampling recipe, and LoRA API have not been validated for these checkpoints.

## 6. Licensing and hardware

Both source repositories identify the Qwen Research License. Confirm current license terms before redistribution or commercial use. The app should download from the user's own connection and must not redistribute the weights as part of the APK.

Each Q4 transformer is about 4.5 GB; the complete package also includes text encoder, vision projection, tokenizer and VAE. MyAI reserves roughly 12.5 GB of device storage per installed model and uses its existing 16 GB RAM / Snapdragon DiT hardware gate. Actual inference memory is higher than file size and depends on resolution and backend.

## Sources

- ChatR Labs Omni v0.2 release, standard/4/8-step recipes and adapter rules: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-LoRA-v0.1/tree/main/omni_v0.2
- ChatR Labs merged Omni v0.2 Q4_K_M transformer and Turbo companions: https://huggingface.co/chatrlabs/Qwen-Image-2.1-Uncensored-Omni-Quantized
- RaymondJ original-base Q4_K_M GGUF, companion file names and published hashes: https://huggingface.co/RaymondJ/Qwen-Image-2.1-Uncensored-GGUF
- Local Dream native runtime and DiT package layout: https://github.com/xororz/local-dream

All upstream filenames, hashes and license terms must be checked against the chosen repository revision when the catalog is updated.
