#!/usr/bin/env bash
set -e
# The presets set CMAKE_POLICY_VERSION_MINIMUM because MNN, msgpack and
# sentencepiece still declare cmake_minimum_required below what CMake 4
# accepts. Keeps the pinned submodules buildable as-is, with no working-tree
# patches to carry.
# Route Android Clang through ccache when the CI toolchain has it installed.
CCACHE_LAUNCHER_ARGS=()
if command -v ccache >/dev/null 2>&1; then
  ccache --zero-stats || true
  CCACHE_LAUNCHER_ARGS=(
    -DCMAKE_C_COMPILER_LAUNCHER=ccache
    -DCMAKE_CXX_COMPILER_LAUNCHER=ccache
  )
fi

cmake --preset android-release "${CCACHE_LAUNCHER_ARGS[@]}" "$@"
cmake --build --preset android-release --parallel

mkdir -p ../assets/qnnlibs ../jniLibs/arm64-v8a
cp build/android/qnnlibs/*.so ../assets/qnnlibs/
cp build/android/bin/arm64-v8a/libstable_diffusion_core.so ../jniLibs/arm64-v8a/
mkdir -p ../assets/licenses/qnn-2.51.0.260929
cp build/android/qnn-notices/* ../assets/licenses/qnn-2.51.0.260929/
if command -v sha256sum >/dev/null 2>&1; then
  (cd ../assets/qnnlibs && sha256sum *.so) > ../assets/licenses/qnn-2.51.0.260929/SHA256SUMS
else
  (cd ../assets/qnnlibs && shasum -a 256 *.so) > ../assets/licenses/qnn-2.51.0.260929/SHA256SUMS
fi
