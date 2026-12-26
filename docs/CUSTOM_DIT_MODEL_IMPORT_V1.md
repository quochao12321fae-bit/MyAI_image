# Custom DiT Model Import (v1)

Custom DiT profiles let a user import a fine-tune or compatible weight variant using a DiT backend already compiled into this MyAI build. They do **not** add a new native architecture or convert arbitrary Diffusers/ComfyUI checkpoints.

## Supported runtime profiles

Choose an installed catalog profile as the template, for example:

- `qwen_image_2_1` or `qwen_image_2_1_turbo`
- `flux2_klein_4b` or `flux2_klein_9b`
- `z_image_turbo`
- `krea_2_turbo`

The selected template defines the exact backend, required component filenames, marker file, device constraints, and generation capabilities. Do not use a different template merely because two checkpoints share the `.safetensors` extension.

## Manifest

Create a UTF-8 JSON file with this schema:

```json
{
  "format": "myai-custom-dit-v1",
  "displayName": "My Qwen Fine Tune",
  "templateModelId": "qwen_image_2_1",
  "license": "See the original model license",
  "files": [
    {
      "sourceName": "my-transformer.safetensors",
      "destination": "dit.safetensors",
      "minSizeBytes": 1000000000,
      "sha256": ""
    }
  ]
}
```

The `files` array must map every required component from the selected template exactly once. `sourceName` is the exact filename displayed by Android's file picker; `destination` is the runtime filename expected by the selected profile. File paths and directory traversal are rejected. If a SHA-256 is supplied, it must be 64 hexadecimal characters and is checked against the imported file. Custom components default to a minimum size of 1 byte; the built-in template's original file-size threshold is not inherited, because quantized/fine-tuned variants may be smaller. A non-empty file can be imported and trialed; truncation or tensor incompatibility is reported by the real loader/generation attempt.

The example above is illustrative: a real manifest must contain every required component for its selected template. Use the MyAI model detail/runtime profile to confirm the complete component list.

## Import and runtime safety

1. MyAI validates the manifest, template ID, supported DiT backend, required component set, filename mappings, minimum sizes and optional hashes.
2. The user selects the weight files (or a ZIP containing the mapped filenames).
3. Files are staged and imported through the existing model installer.
4. The existing strict on-disk verifier checks required files and the completion marker before the model is treated as installed.
5. The normal hardware compatibility and native-load path remains authoritative. A successful import does not imply that native loading or generation has succeeded.

Custom profiles are persisted in the app's private `custom_model_profiles` directory and restored at startup. Removing the model from storage should also remove its custom profile metadata in a later cleanup pass.

## Explicit non-goals in v1

- No arbitrary new DiT architecture loading.
- No automatic conversion of raw checkpoints.
- No guarantee that a fine-tune is tensor-compatible just because filenames and sizes match.
- No automatic LoRA merging or checkpoint surgery.

A profile can pass package validation and still fail native loading if tensor names, shapes, quantization, model revision, or conditioning layout differ from the compiled pipeline. These uncertainties are warnings, not pre-flight blockers: installed Custom DiT cards expose **Dùng thử** even when heuristic compatibility estimates are negative. The native loader and actual generation request are the compatibility tests. Only objective prerequisites such as missing weight components, missing native/DiT runtime, an unsupported process ABI, or an actual native initialization failure stop execution.
