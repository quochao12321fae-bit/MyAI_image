# ABYSS Component Laboratory — Architecture and Delivery Plan

## Product contract

ABYSS is a separate Android application forked from the verified MyAI build. The original model catalog, generation/editing pipelines, LoRA management, gallery, history, upscaler, and settings remain part of the app. Component replacement is an additive workflow and does not rewrite the installed model directory.

The launcher artwork intentionally remains the existing MyAI icon for the first release. App label, in-app product name, application ID and CI artifact identity use ABYSS.

## Replacement safety contract

1. The installed model directory is treated as read-only by Component Laboratory.
2. Imported files are copied into ABYSS private storage and receive a size and SHA-256 record.
3. A replacement can only be attached to a concrete slot that maps to an exact filename declared by that model's catalog package.
4. The app must not infer a slot from a filename chosen by the user. The user selects the model and slot first.
5. File import and profile activation are separate actions. A file is not active merely because it was imported.
6. Before activation, ABYSS checks the candidate format and available structural signatures against the original file. Anything that cannot be checked is still subject to the native backend load check and must not be shown as runtime-tested.
7. The active runtime directory is separate from the installed model directory. The backend receives this overlay directory through its existing `--model_dir` argument.
8. Original files are linked into the overlay unchanged; only explicitly selected replacement slots resolve to imported files. No original file is renamed, overwritten, deleted, or moved.
9. Any static validation failure rejects activation; any native startup or native inference failure disables active overrides, reports the actual reason available from the parser/native output, attempts to reload the original model directory, and leaves original weight files untouched.
10. A missing native backend cannot be treated as a successful replacement test. ABYSS fails closed rather than routing to an unverified external HTTP server.

## Component slots and real backend files

The UI exposes only slots that map to physical files in the selected `AiModelSpec.requiredWeightFiles`. The native Local Dream server uses fixed filenames inside `--model_dir`; it does not currently accept arbitrary independent paths for each DiT component.

| Backend family | Slot examples | Runtime files currently mapped |
|---|---|---|
| SD 1.5 MNN/QNN | UNet, CLIP, tokenizer, positional/token embeddings, VAE encoder/decoder | `unet.mnn` / `unet.bin`, `clip_v2.mnn`, `tokenizer.json`, `pos_emb.bin`, `token_emb.bin`, `vae_encoder.*`, `vae_decoder.*` |
| SDXL MNN/QNN | UNet, CLIP-L, OpenCLIP-G, tokenizer, both embedding sets, VAE encoder/decoder | `unet.*`, `clip.mnn`, `clip_2.mnn`, `pos_emb*.bin`, `token_emb*.bin`, `tokenizer.json`, `vae_*.*` |
| Z-Image / FLUX.2 Klein | DiT, text encoder, VAE, tokenizer | selected `dit.safetensors`, `dit-convrot.safetensors` or `dit.gguf`, `llm.gguf`, `vae.safetensors`, `tokenizer.json` |
| Qwen Image 2.1 | DiT, text encoder, vision projector, VAE, tokenizer | selected DiT file, `llm.gguf`, `llm_vision.gguf`, `vae.safetensors`, `tokenizer.json` |
| Krea 2 Turbo | DiT/MoE, text encoder, vision projector, VAE, tokenizer | selected DiT file, `llm.gguf`, `llm_vision.gguf`, `vae.safetensors`, `tokenizer.json` |

LoRA remains managed by the existing dedicated LoRA pipeline. A scheduler profile is not advertised as a file slot because the current package contract does not expose a corresponding standalone scheduler file.

## Current implementation

### Import and integrity

- SAF import uses Android Storage Access Framework.
- Files are copied to `filesDir/abyss/components/<modelId>/<slot>/`; no source file is moved.
- File size and SHA-256 are stored with each component profile.
- Importing does not activate or replace a runtime component.
- SHA mismatch disables that component override. The Apply action also validates against the installed original file for the selected model/slot before setting active=true.

### Static compatibility checks

- Safetensors: reads the JSON header and compares tensor-name/shape maps against the original component.
- GGUF: checks magic, supported header version, metadata layout, tensor count, architecture metadata when present, and the tensor-name/dimension map. Quantization/backend support is still subject to native loading.
- Tokenizer JSON: compares exact token-to-ID vocabulary maps.
- MNN/BIN: the Android layer does not claim full graph/context introspection; the native loader is the authoritative validation stage.
- File extensions and catalog target filenames must match exactly. A wrong file type is rejected before activation.

### Runtime overlay

`AbyssComponentRuntime.prepareRuntimeDirectory` creates a fingerprinted directory under `filesDir/abyss/runtime/<fingerprint>/<modelId>/`. The final path segment remains the original model ID because native DiT recipes inspect `model_dir.name`. It creates symlinks for original files and maps the replacement file to the exact backend filename. The backend process is launched with that overlay directory, while the original installed package remains unchanged.

When a user changes the profile, the backend session's model directory no longer matches the current overlay and the current model must be reloaded. On native startup failure, the bounded native stdout/stderr tail is included in the error and the override profile is disabled. If inference itself emits a native error, unexpectedly closes the SSE stream, the process exits, or returns HTTP 5xx, ABYSS disables the override, attempts to reload the original model and reports the underlying cause. User cancellation is not treated as a component failure. The user can then retry the unmodified model. The native process uses the same fixed Local Dream load path as normal inference, so this is a real backend startup test, not merely a file existence check. The overlay also maps the sibling `shared_dit_loras` directory back to the original shared adapter library because PipelineDit resolves LoRA adapters relative to the parent of `model_dir`.

If candidate startup fails, ABYSS disables all active component overrides, captures the native log tail, and attempts to restart the original model directory. The original model is not modified. The replacement failure remains visible to the caller even if the base model restart succeeds. The present flow does not yet preserve the previous live generation session while the candidate is tested; fixed-seed smoke inference remains a follow-up safeguard. Do not label a replacement "runtime-tested" until startup and smoke inference have passed.

## Compatibility statuses shown to the user

- **Imported**: file copied and SHA-256 recorded; not yet applied.
- **Statically accepted**: format and available static signatures match the selected original slot.
- **Active profile**: the next model load will resolve the slot from the ABYSS runtime overlay.
- **Runtime loaded**: the native backend started successfully with this overlay.
- **Runtime failed**: native process failed or timed out; show native output and automatically disable the override profile.

A successful tokenizer health probe confirms that the Local Dream server is responsive; it does not, by itself, prove a full smoke inference or output quality.

## Known limits and next work

- Compare GGUF quantization metadata and validate complete tensor data ranges against the file size.
- Validate complete Safetensors byte ranges and dtype-size contracts in addition to tensor shapes.
- Add a fixed prompt/seed smoke inference before marking an override fully tested.
- Keep the previously active generation session live until candidate smoke inference passes (requires a second native process/port or backend-supported staged context).
- Preserve and restore an existing active session atomically during candidate testing (requires a second native process/port or backend-supported staged context).
- Add unit tests with real small fixture files for valid, malformed, truncated and mismatched formats.
- Provide profile duplication, A/B comparison, latency and memory reporting after runtime validation is reliable.

## Delivery status

- **Phase A — ABYSS identity**: separate branch/application ID, in-app branding and CI workflow naming added.
- **Phase B — Component inventory**: architecture mapping and concrete fixed-filename slots added.
- **Phase C — Import/static checks**: SAF import, private storage, SHA-256, comparison against the selected original slot, Safetensors dtype/shape/data-range checks, GGUF tensor-name/dimension/architecture checks and tokenizer vocabulary checks added; GGUF quantization metadata and MNN/BIN graph inspection remain incomplete.
- **Phase D — Runtime overlay/load check**: isolated path overlay is wired to Local Dream; model identity, per-model LoRA configuration and shared DiT LoRA path are preserved; native startup/inference failures deactivate overrides and attempt original-model restart. CI verification for the latest changes is pending.
- **Phase E — Profiles and comparison**: multiple named profiles, smoke inference and benchmark comparison remain future work.

## Acceptance criteria

- ABYSS installs alongside MyAI using a different application ID.
- The original MyAI branch and installed model files are not mutated by component operations.
- Every visible component slot resolves to a concrete file required by the selected model.
- Wrong extension, corrupted hash, malformed metadata or incompatible checked signatures are rejected before runtime activation.
- A native startup failure reports the process output and disables the failed replacement profile.
- The user can switch back to the original model files without re-downloading or repairing the original package.
- Existing chat, image generation/editing, LoRA, upscale, gallery, history, model import/download and settings remain covered by regression tests.
- CI builds the ABYSS APK and runs all unit tests on `feature/abyss-app`.
