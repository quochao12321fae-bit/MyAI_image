# ABYSS Dynamic Model Import and Runtime Diagnostics

## Goal

Allow a user to import a complete model package or individual components from Android storage, inspect it, select a compatible runtime profile, and run a real smoke-generation test. A model must never be marked READY merely because files exist or static metadata matches.

## User workflow

1. **Import**
   - Import a directory/package through Android Storage Access Framework (SAF), or import individual files.
   - Copy files into ABYSS-private storage; never modify the source or installed baseline model.
   - Preserve directory structure and record source URI, relative path, byte size, SHA-256, and import time.
   - Support resumable/large-file copying where possible and show byte-level progress.
2. **Identify**
   - Inspect manifests/configs and file signatures: Safetensors, GGUF, MNN/BIN, tokenizer JSON, VAE and encoder metadata.
   - Detect candidate architecture, model family, precision, quantization and component roles.
   - Treat filename/repository labels as hints only. Do not infer architecture from filename alone.
   - If detection is ambiguous, ask the user to choose a profile; never silently guess.
3. **Build a model profile**
   - Store a dynamic profile independent of the built-in ModelCatalogRegistry.
   - Profile includes model ID, architecture/runtime family, component map, expected filenames, precision, quantization, tokenizer/conditioning contract, capabilities, source provenance and validation results.
   - Allow replacing one component or importing a complete package.
   - Keep the original profile and every imported candidate as immutable rollback points.
4. **Static validation**
   - Verify file integrity, header bounds, tensor names/shapes/dtypes, quantization types, tensor byte ranges, architecture metadata, tokenizer vocabulary and VAE latent contract where available.
   - Compare only the properties that must match. Dtype differences are not automatically compatible: they require an explicit backend-supported conversion/precision path.
   - Produce structured findings with severity, component, tensor/key, expected value, actual value and remediation.
5. **Backend capability gate**
   - Query the actual installed native backend/runtime for supported architecture, container format, dtype/quantization, device and operation.
   - Distinguish UNSUPPORTED_BACKEND from INVALID_MODEL and RESOURCE_LIMIT.
   - Never bypass native compatibility checks just because static validation passes.
6. **Load test**
   - Load the candidate in an isolated runtime directory/session.
   - Capture native stdout/stderr, process exit code, HTTP status/body, SSE events, elapsed time, memory pressure and the exact stage that failed.
   - Do not replace or unload the currently working model until the candidate passes the load gate.
7. **Smoke inference**
   - Run a small deterministic text-to-image prompt at a conservative supported resolution and step count.
   - Validate that the backend reports completion, output file exists, is decodable, has non-zero dimensions and non-zero bytes, and can be copied into ABYSS output storage.
   - Only then mark the profile READY_VERIFIED.
   - Image-editing and reference-image capabilities require separate smoke tests; text-to-image success must not imply image-to-image support.
8. **Report and rollback**
   - Show a stage-by-stage result, exact error code, native error excerpt, affected component, probable cause and next action.
   - Export/share a diagnostic report without model weights or private prompt/image data by default.
   - On failure, unload the candidate, deactivate its overlay and restore the last known-good profile automatically.
   - Never report generation failed without retaining the underlying cause.

## State machine

- IMPORTED
- IDENTIFYING
- STATIC_VALIDATING
- STATIC_REJECTED
- BACKEND_UNSUPPORTED
- READY_TO_LOAD
- LOADING
- LOAD_FAILED
- READY_TO_TEST
- SMOKE_TESTING
- INFERENCE_FAILED
- OUTPUT_VALIDATING
- READY_VERIFIED
- ROLLING_BACK
- ROLLED_BACK

Only READY_VERIFIED means a model has actually generated and produced a valid image. Keep load compatibility and inference verification as separate facts.

## Diagnostic error taxonomy

| Code | Meaning |
|---|---|
| FILE_MISSING | Required file absent |
| FILE_INTEGRITY_FAILED | Size/hash/header/data range invalid |
| FORMAT_UNSUPPORTED | File container not supported by importer |
| ARCHITECTURE_UNKNOWN | Cannot identify architecture with confidence |
| ARCHITECTURE_MISMATCH | Candidate belongs to a different architecture |
| TENSOR_MISSING | Required tensor absent |
| TENSOR_SHAPE_MISMATCH | Tensor dimensions differ |
| TENSOR_DTYPE_UNSUPPORTED | Dtype not supported by selected native backend |
| QUANTIZATION_UNSUPPORTED | Quantization scheme unsupported |
| TOKENIZER_CONTRACT_MISMATCH | Token IDs/vocabulary/conditioning contract incompatible |
| VAE_CONTRACT_MISMATCH | Latent channels/scaling/downsample contract incompatible |
| BACKEND_UNAVAILABLE | Required native library/service unavailable |
| DEVICE_UNSUPPORTED | Chipset/runtime capability gate failed |
| RESOURCE_LIMIT | RAM/VRAM/NPU allocation or thermal/resource failure |
| MODEL_LOAD_FAILED | Native model initialization failed |
| INFERENCE_FAILED | Native generation failed after load |
| OUTPUT_MISSING | Backend claimed success but no output was produced |
| OUTPUT_INVALID | Output exists but cannot be decoded/validated |
| TIMEOUT | Load or inference exceeded configured timeout |
| CANCELLED | User cancelled; not classified as model incompatibility |
| UNKNOWN_NATIVE_ERROR | Native failure without a recognized signature; retain raw logs |

## Required architecture changes

1. Add a dynamic model-profile repository; do not mutate the static built-in model catalogue.
2. Refactor component validation to return structured diagnostics instead of a single require() string.
3. Add a backend capability interface implemented by each native runtime. The UI must not assume that a .safetensors file can be run merely because the parser can read it.
4. Add a candidate-session API that can load, smoke-test, unload and rollback without replacing the active production session.
5. Add a diagnostic report model and UI timeline.
6. Add tests for import security, parser edge cases, precision/quantization capability gates, backend error propagation, output validation and rollback.

## Current limitations to preserve explicitly

- Current AbyssComponentRuntime validates replacement safetensors by exact tensor name/shape/dtype equality against the installed baseline. This can reject a quantized checkpoint even when names and shapes match; simply removing dtype comparison would be unsafe.
- Current model picker is based on ModelCatalogRegistry and known component slots. It is not yet a generic arbitrary-architecture importer.
- Local Dream's current DiT native entry points are selected by known model types (for example Z-Image, Qwen and Klein). A new architecture cannot be claimed supported until the native backend exposes and passes that architecture's load and inference path.
- A successful hash, parser pass, profile activation or model load is not proof that an image can be generated.
- Preserve installed original files and existing user data. Do not change the original MyAI branch; work on feature/abyss-app.
