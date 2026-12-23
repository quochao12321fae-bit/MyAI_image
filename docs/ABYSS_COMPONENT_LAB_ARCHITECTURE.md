# ABYSS Component Laboratory — Architecture and Delivery Plan

## Product contract

ABYSS is a separate Android application forked from the latest verified MyAI build. The original model catalog, model files, generation/editing pipelines, LoRA management, gallery, history, settings, upscale tools, local backend, and existing screens remain available. ABYSS adds an isolated **Component Laboratory**; it must not replace or mutate the original model packages.

The launcher icon and launcher artwork intentionally remain the existing MyAI assets for the first ABYSS release. App label, in-app wordmark, user-facing product references, package identity, and build artifacts use ABYSS.

## Non-negotiable data-safety rules

1. Original catalog entries and original installed model files are immutable from Component Laboratory operations.
2. A replacement is stored as a separate ABYSS component profile linked to one base model ID and one architecture fingerprint.
3. Importing a file never silently overwrites a model component. The user must select a target slot and confirm the profile.
4. Applying a profile is reversible. “Restore original” removes the profile association; it does not rewrite original model files.
5. No component is advertised as compatible merely because its extension or filename matches.
6. A component that cannot be validated is marked **Experimental** or **Incompatible**, never silently loaded.
7. Existing MyAI model IDs, download packages, model files, and generation defaults are retained.

## Component slots by architecture

The UI must expose only slots that exist for the selected architecture. Do not show one universal list of interchangeable files.

| Architecture family | Replaceable slots | Important constraints |
|---|---|---|
| SD 1.5 | UNet, text encoder/CLIP, VAE, tokenizer/config, scheduler/config, LoRA | UNet channel/block layout, CLIP hidden size and vocabulary, VAE latent channels, SD1.5-specific tensor names |
| SDXL | UNet, CLIP-L, OpenCLIP-G, VAE, tokenizer/config, scheduler/config, LoRA | Dual text encoders, pooled embeddings, SDXL conditioning dimensions, UNet and VAE signatures |
| Z-Image / FLUX-family DiT | Diffusion Transformer (DiT), text LLM, vision encoder where supported, VAE encoder/decoder, tokenizer/config, scheduler/config, LoRA | Exact model family, tensor names/shapes, quantization, hidden dimensions, block count, latent channels, tokenizer vocabulary and native backend contract |
| Qwen Image 2.1 | DiT, text LLM, vision encoder, VAE, tokenizer/config, scheduler/config, LoRA | Qwen-specific multimodal conditioning, vision pathway, latent/patch layout, text and image token IDs, Base/Turbo/Omni distinctions |
| Krea 2 Turbo | DiT/MoE weights, text/vision encoder files required by the selected package, VAE, tokenizer/config, scheduler/config, LoRA | MoE expert layout, quantization, vision/text contracts, exact Krea runtime package |

A slot is not necessarily one physical file. A logical component may consist of a file set and a manifest. The catalog determines the required slot set and the backend determines which file paths it can consume.

## Import and component manifest

Import uses Android Storage Access Framework document selection. Each imported file is copied into ABYSS-owned app storage after validating size, extension, readable bytes, and a SHA-256 digest. Original source files are never moved or deleted.

Each component record stores at least:

- component ID, display name, slot type, architecture family and supported model IDs;
- source URI label, local managed path, file size and SHA-256;
- file format and quantization (when detectable);
- safetensors metadata and tensor-name/shape signature (when applicable);
- declared base model, revision, license and provenance (when provided);
- validation state, validation report, and creation timestamp.

A user-provided manifest may add architecture details, but it cannot override contradictions discovered in the file header or tensor signature. GGUF and safetensors require separate parsers; unsupported formats must be rejected with a clear reason rather than guessed.

## Compatibility and test pipeline

Validation is staged. The UI shows each stage separately and retains the report:

1. **File integrity** — readable, non-empty, supported format, size limit, SHA-256.
2. **Metadata parse** — safetensors header or GGUF metadata parsed without loading full weights into RAM.
3. **Architecture signature** — tensor names, tensor shapes, dimensions, block/expert count, latent channels, tokenizer vocabulary and quantization compared with the selected base model/slot.
4. **Package contract** — all required companion files exist; names and paths resolve to the selected backend's actual runtime contract.
5. **Backend load test** — load the staged profile in an isolated test session; capture native error and diagnostics. Do not replace the active generation session on failure.
6. **Smoke inference** — run a conservative low-resolution test using a fixed prompt and seed. A successful file parse alone is not a successful runtime test.
7. **Baseline comparison** — optionally run the original and candidate profile with the same prompt, seed, dimensions and sampler; report success/failure, latency, peak memory if available, and output links.

Compatibility states:
- **Compatible**: all required static checks pass and backend load/smoke inference pass.
- **Experimental**: metadata is incomplete or backend support is not proven; explicit user confirmation required.
- **Incompatible**: architecture, tensor signature, package layout or backend contract conflicts. Activation is blocked.

A component's “Test” action must test the selected slot in the context of its target base model, not merely check that a file exists.

## Runtime activation and rollback

The component resolver produces a profile-specific runtime manifest. It must resolve each logical slot to either the original component or the validated replacement. The native backend must receive explicit resolved paths; do not rename or overwrite the original files in place.

If a backend only accepts a flat model directory, create a profile-specific staging directory and link/copy files there using a verified strategy. Check free storage before copying large weights. Preserve the original package and active model session until the candidate has passed load validation. Activation is atomic at the profile/session level; failure restores the previous active profile.

The first implementation must audit the current Local Dream and `libdit_engine.so` file-loading contracts before changing the native ABI. Do not assume every backend can independently swap a text encoder, VAE, or DiT file.

## UI flow

Add a **Components** entry to the ABYSS navigation without removing or rearranging existing MyAI destinations.

The Component Laboratory has:
- base model selector (all original catalog models remain selectable);
- architecture-aware component slot list;
- per-slot current/original/replacement state;
- “Import file”, “Choose installed component”, “Inspect”, “Test”, and “Remove from profile” actions;
- compatibility stage report with exact failure reason;
- profile save, duplicate, activate, and restore-original actions;
- optional fixed-seed baseline comparison.

The UI must distinguish “file imported”, “statically compatible”, “runtime tested”, and “currently active”. These are not synonyms.

## Delivery sequence

### Phase A — ABYSS fork identity (in progress)
- Separate branch and Android application ID.
- ABYSS launcher/app label and in-app wordmark; keep current MyAI launcher icon temporarily.
- CI workflow runs on the ABYSS branch.
- Preserve existing backend and screens.

### Phase B — Read-only component inventory
- Add component/slot data models and architecture slot definitions.
- Read and display original model component files without modifying them.
- Add unit tests for every architecture-to-slot mapping.

### Phase C — Import and static validation
- SAF import, app-private managed storage, SHA-256, safetensors/GGUF metadata readers.
- Tensor-signature and package-layout compatibility reports.
- Unit tests for malformed, truncated, mismatched, and valid manifests/files.

### Phase D — Isolated runtime test
- Audit backend path contracts and add profile-specific path resolution.
- Test candidate load without disrupting the active model.
- Native diagnostics, low-resolution smoke inference, cleanup and rollback tests.

### Phase E — Profile activation and comparison
- Save multiple profiles per base model.
- Activate/restore atomically.
- Fixed-seed baseline comparison, latency and memory reporting.

## Acceptance criteria

- ABYSS installs alongside MyAI using a different application ID.
- The original MyAI branch and original model packages are unchanged.
- Every original model remains in the catalog and remains runnable through its original path.
- Importing or testing a component cannot overwrite/delete an original model file.
- Incompatible components cannot be activated.
- Failed tests leave the currently active model/profile unchanged.
- Every component slot is tested against its own architecture contract.
- Existing chat, image generation/editing, LoRA, upscale, gallery, history, model download/import, and settings regression tests continue to pass.
- CI builds the ABYSS APK and runs all unit tests on `feature/abyss-app`.
