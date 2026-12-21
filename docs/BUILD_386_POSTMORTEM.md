# Android build #386 postmortem

- Workflow run: https://github.com/quochao12321fae-bit/MyAI_image/actions/runs/50805423252
- Failed task: `:app:compileDebugKotlin`
- Exact compiler diagnostic: `LocalDreamImageSynthesizer.kt:951:31 Unresolved reference 'useOpenCl'`
- Native compilation (stable-diffusion.cpp and Hexagon DiT) completed successfully before the Kotlin failure.
- Cause: the Qwen sampling-recipe refactor removed the local `useOpenCl` declaration while leaving the JSON request field `use_opencl` in place.
- Correction: restore `val useOpenCl = session.activeBackend == ComputeBackend.MNN_OPENCL_GPU` before constructing the request payload.
- Validation pending: a new CI run on the corrected commit must compile Kotlin, assemble the Debug APK, and execute Unit Tests. This postmortem does not claim that validation has passed.
