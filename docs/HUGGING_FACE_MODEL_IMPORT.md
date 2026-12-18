# Import Model from Hugging Face

MyAI does not treat every Hugging Face checkpoint as an executable Local Dream model. The runtime must already have the files in the layout expected by one of the backends compiled into this app.

## In the app

1. Open **Explore models**.
2. Select **Import Model from Hugging Face**.
3. Paste the repository URL, choose the architecture and enter a Hugging Face **Read** token only when the repository is gated/private.
4. Press **Analyze repository**. MyAI checks the repository tree, required file names, approximate download size and the device's RAM/SoC/storage requirements.
5. Press **Add & download model**. After all files have been downloaded and verified, MyAI will ask Local Dream to load the model if the native runtime is available on the device.

The token is kept in memory while downloading. It is not written into the imported model's metadata. If a private-repository download is interrupted and the app is restarted, enter the token again before resuming.

## Automatic detection

For **SD 1.5** and **SDXL**, the repository can be imported without a manifest only when it contains one unambiguous complete Local Dream file layout. Examples of required file names:

- SD 1.5 MNN CPU/GPU: `tokenizer.json`, `clip_v2.mnn`, `pos_emb.bin`, `token_emb.bin`, `unet.mnn`, `vae_decoder.mnn`, `vae_encoder.mnn`.
- SD 1.5 QNN NPU: `tokenizer.json`, `clip_v2.mnn`, `pos_emb.bin`, `token_emb.bin`, `unet.bin`, `vae_decoder.bin`, `vae_encoder.bin`.
- SDXL QNN: `tokenizer.json`, `clip.mnn`, `pos_emb.bin`, `token_emb.bin`, `clip_2.mnn`, `pos_emb_2.bin`, `token_emb_2.bin`, `unet.bin`, `vae_decoder.bin`, `vae_encoder.bin`.

These are precompiled runtime files, not the original Diffusers checkpoint. A repository containing only `.safetensors` or `.ckpt` will not pass automatic detection.

## FLUX / DiT and GGUF manifest

FLUX/DiT and GGUF repositories must include a file named `myai-localdream.json` at the repository root. The manifest maps every required Local Dream component to a file in that same Hugging Face repository.

Example for a Klein runtime on a device using the standard `dit.safetensors` variant:

```json
{
  "format": "myai-localdream-model-v1",
  "displayName": "My Klein model",
  "license": "See the model repository license",
  "backendType": "klein",
  "files": [
    {
      "path": "weights/dit.safetensors",
      "destination": "dit.safetensors"
    },
    {
      "path": "weights/llm.gguf",
      "destination": "llm.gguf"
    },
    {
      "path": "weights/vae.safetensors",
      "destination": "vae.safetensors"
    },
    {
      "path": "tokenizer.json",
      "destination": "tokenizer.json"
    }
  ]
}
```

Supported backend values:

| Architecture | Allowed backendType |
| --- | --- |
| SD 1.5 | `sd15cpu` or `sd15npu` |
| SDXL | `sdxl` |
| FLUX / DiT | `klein`, `zimage`, `qwen21`, `krea2turbo` |
| GGUF | A supported DiT backend whose runtime layout includes GGUF components |

The `destination` values must exactly match every required filename for that backend and device. The importer rejects missing files, duplicate destination names, unsafe paths and unsupported backend types. All component files must be in the repository URL being imported; files in other repositories are not fetched as dependencies.

## Important limitations

- The importer validates repository metadata, file presence, sizes, runtime layout, and device requirements. It does not convert weights or prove tensor-level compatibility simply from a file extension.
- A single GGUF file is not a complete image-generation model. The required DiT, language-model, VAE and tokenizer components still have to be provided.
- A model can pass the repository/layout checks and still fail at native load time if its internal weight architecture is not compatible with the selected Local Dream pipeline. Native load is attempted only after the complete package is installed.
- A model may be downloadable but not loadable when the device lacks the relevant native core, QNN/HTP libraries, DiT engine, RAM or SoC capability.
