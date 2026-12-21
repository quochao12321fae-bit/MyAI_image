# MyAI Qwen Image 2.1 verification notes

This note records the source-level corrections on `feature/qwen21-uncensored-models`.
It is not a claim that inference has been validated on a physical phone.

## Corrected in this revision

- ChatR Labs Omni v0.2 4/8-step adapters resolve to fixed 4/8 steps, CFG 1.0,
  ER-SDE and the Simple noise scheduler.
- The native DiT pipeline now honors ER-SDE when either Omni Turbo adapter is
  present. The stock `qwen_image_2_1_turbo` checkpoint remains on its own
  8-step Euler sigma table.
- The generation result metadata records the effective sampler actually sent
  to the backend, not the sampler previously selected in the UI.
- Qwen Base, Turbo, merged Omni and uncensored GGUF expose the native mask
  inpaint capability. The request sends exactly one source image plus a mask.
  Exact unmasked-pixel preservation requires source dimensions to equal the
  requested output dimensions; the app rejects mismatches before inference.
- Multi-reference routing remains enabled for Klein, Qwen and Krea. Krea is
  deliberately not advertised as supporting the manual rectangular mask path.

## Tests added

- Qwen Omni 4/8-step recipe tests, merged Omni 35-step recipe test, stock Turbo
  Euler test and mutually-exclusive Turbo adapter test.
- Catalog capability test: Qwen variants expose mask inpaint; Z-Image does not.

## Required device validation (not covered by CI)

1. Run identical prompt/seed/resolution on Base without LoRA, then with Omni
   v0.2, then with Omni + 8-step Turbo and Omni + 4-step Turbo.
2. Confirm diagnostics show the exact selected adapter filenames and native
   per-file tensor counts; zero applied tensors or partial coverage must remain
   visible as failure/partial status.
3. Confirm progress and saved metadata show exactly 35, 8 or 4 denoising steps
   as appropriate, with ER-SDE + Simple for Omni Turbo recipes.
4. Run one-image Img2Img and manual-mask Inpaint on Qwen. Verify that pixels
   outside the selected rectangle are byte-for-byte unchanged in the saved PNG.
5. Run 2- and 3-reference requests separately; verify each reference is passed
   and that memory failures are reported rather than silently dropping images.
6. Capture fixed-seed A/B outputs. Native tensor counters alone do not prove
   that the LoRA produces the intended visual effect.
7. Verify actual HTP/NPU execution on a supported phone using runtime logs;
   successful compilation or an APK build is not proof of NPU execution.
