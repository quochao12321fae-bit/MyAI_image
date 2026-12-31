#!/usr/bin/env bash
# Reproducible native build entrypoint for the Snapdragon Android toolchain image.
# This file is executed directly by Docker; it is intentionally not embedded in
# a nested "bash -lc '...'" string in the GitHub Actions YAML.
set -Eeuo pipefail

: "${ANDROID_NDK_ROOT:?ANDROID_NDK_ROOT is required}"
: "${QNN_SDK_ROOT:?QNN_SDK_ROOT is required}"
: "${HEXAGON_SDK_ROOT:?HEXAGON_SDK_ROOT is required}"
: "${HEXAGON_TOOLS_ROOT:?HEXAGON_TOOLS_ROOT is required}"
: "${HOST_UID:?HOST_UID is required}"
: "${HOST_GID:?HOST_GID is required}"

WORKSPACE=/workspace
CPP_ROOT="$WORKSPACE/app/src/main/cpp"
TOKENIZERS_DIR="$CPP_ROOT/3rdparty/tokenizers-cpp"
PATCH_FILE="$WORKSPACE/patches/tokenizers-cpp-rust-autoref.patch"
APP_MAIN="$WORKSPACE/app/src/main"
APP_JNI_DIR="$APP_MAIN/jniLibs/arm64-v8a"
APP_ASSETS_DIR="$APP_MAIN/assets"
RUST_VERSION=1.100.1
ANDROID_RUST_TARGET=aarch64-linux-android

restore_runner_ownership() {
    local result=$?
    trap - EXIT
    local generated_path
    for generated_path in \
        /myai-cache \
        "$CPP_ROOT/build" \
        "$CPP_ROOT/dit/build" \
        "$APP_MAIN/jniLibs" \
        "$APP_MAIN/assets" \
        "$CPP_ROOT/3rdparty/tokenizers-cpp/rust/src/lib.rs" \
        "$CPP_ROOT/3rdparty/stable-diffusion.cpp"; do
        if [[ -e "$generated_path" ]]; then
            chown -R "$HOST_UID:$HOST_GID" "$generated_path" || true
        fi
    done
    exit "$result"
}
trap restore_runner_ownership EXIT

# The image is run as root so host build tools can be installed predictably.
if [[ "$(id -u)" -ne 0 ]]; then
    echo "::error::Native toolchain container must run as root to install build tools."
    exit 1
fi

export HOME=/root
export CARGO_HOME=/myai-cache/cargo
export RUSTUP_HOME=/myai-cache/rustup
export CARGO_TARGET_DIR=/myai-cache/cargo-target
export CCACHE_DIR=/myai-cache/ccache
export CCACHE_BASEDIR="$WORKSPACE"
export CCACHE_MAXSIZE=5G
export PATH="$CARGO_HOME/bin:$PATH"

mkdir -p "$CARGO_HOME" "$RUSTUP_HOME" "$CARGO_TARGET_DIR" "$CCACHE_DIR"

if ! command -v cc >/dev/null 2>&1 \
    || ! command -v ccache >/dev/null 2>&1 \
    || ! command -v patch >/dev/null 2>&1 \
    || ! command -v curl >/dev/null 2>&1; then
    apt-get update
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        build-essential ccache patch curl ca-certificates
fi

command -v cc
command -v ccache
command -v patch
cmake --version
ninja --version

test -f "$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake"
test -d "$QNN_SDK_ROOT/examples/QNN/SampleApp/SampleApp"
test -f "$QNN_SDK_ROOT/LICENSE.pdf"
test -d "$HEXAGON_SDK_ROOT"
test -d "$HEXAGON_TOOLS_ROOT"

echo "Android NDK: $ANDROID_NDK_ROOT"
echo "QNN SDK: $QNN_SDK_ROOT"
echo "Hexagon SDK: $HEXAGON_SDK_ROOT"
echo "Hexagon tools: $HEXAGON_TOOLS_ROOT"
echo "Rust toolchain: $RUST_VERSION"
echo "Cargo cache: $CARGO_HOME"
echo "Rustup cache: $RUSTUP_HOME"
echo "Ccache: $CCACHE_DIR"

ccache --set-config=compiler_check=content
ccache --max-size="$CCACHE_MAXSIZE"

# Install/select a pinned compiler. Do not use the moving 'stable' channel.
if [[ ! -x "$CARGO_HOME/bin/rustup" ]]; then
    RUSTUP_INSTALLER=/tmp/myai-rustup-init.sh
    curl --fail --location --retry 4 --retry-all-errors \
        https://sh.rustup.rs --output "$RUSTUP_INSTALLER"
    sh "$RUSTUP_INSTALLER" -y --no-modify-path --profile minimal \
        --default-toolchain "$RUST_VERSION"
fi

rustup toolchain install "$RUST_VERSION" --profile minimal
rustup default "$RUST_VERSION"
rustup target add --toolchain "$RUST_VERSION" "$ANDROID_RUST_TARGET"
cargo --version
rustc --version
rustup target list --installed | grep -Fx "$ANDROID_RUST_TARGET"
test "$(rustc --version | awk '{print $2}')" = "$RUST_VERSION"

# Apply the narrowly scoped fix for Rust's dangerous_implicit_autorefs lint.
# The upstream submodule is checked out fresh for every hosted runner.
test -f "$TOKENIZERS_DIR/rust/src/lib.rs"
test -f "$PATCH_FILE"

if grep -Fq '(&(*handle).decode_str).len()' "$TOKENIZERS_DIR/rust/src/lib.rs" \
    && grep -Fq '(&(*handle).id_to_token_result).len()' "$TOKENIZERS_DIR/rust/src/lib.rs"; then
    echo "Tokenizers Rust compatibility patch is already present."
else
    grep -Fq '(*handle).decode_str.len()' "$TOKENIZERS_DIR/rust/src/lib.rs"
    grep -Fq '(*handle).id_to_token_result.len()' "$TOKENIZERS_DIR/rust/src/lib.rs"
    (
        cd "$TOKENIZERS_DIR"
        patch --dry-run --batch --forward -p1 -i "$PATCH_FILE"
        patch --batch --forward -p1 -i "$PATCH_FILE"
    )
fi

grep -Fq '(&(*handle).decode_str).len()' "$TOKENIZERS_DIR/rust/src/lib.rs"
grep -Fq '(&(*handle).id_to_token_result).len()' "$TOKENIZERS_DIR/rust/src/lib.rs"
echo "Tokenizers Rust compatibility patch verified."

# Build the Rust static library before the large MNN/QNN Ninja graph. In the
# previous CI run this exact dependency failed at task 799/817; compiling it
# first catches Rust/linker errors before spending time on the other 798 tasks.
TOKENIZERS_BUILD_DIR="$CPP_ROOT/build/android/tokenizers"
NDK_LLVM_BIN="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin"
mkdir -p "$TOKENIZERS_BUILD_DIR"

# Confirm the NDK toolchain binaries exist before invoking Cargo.
for ndk_tool in \
    "$NDK_LLVM_BIN/llvm-ar" \
    "$NDK_LLVM_BIN/aarch64-linux-android21-clang" \
    "$NDK_LLVM_BIN/aarch64-linux-android21-clang++"; do
    if [[ ! -x "$ndk_tool" ]]; then
        echo "::error::Required Android NDK tool is missing or not executable: $ndk_tool"
        exit 1
    fi
done

(
    cd "$TOKENIZERS_DIR/rust"
    # Bash assignment syntax cannot represent environment names containing '-'.
    # env accepts these target-triple variables exactly as Cargo's cc build script expects.
    env \
        "CARGO_TARGET_DIR=$TOKENIZERS_BUILD_DIR" \
        "AR_aarch64-linux-android=$NDK_LLVM_BIN/llvm-ar" \
        "CC_aarch64-linux-android=$NDK_LLVM_BIN/aarch64-linux-android21-clang" \
        "CXX_aarch64-linux-android=$NDK_LLVM_BIN/aarch64-linux-android21-clang++" \
        "RUSTFLAGS=" \
        cargo build --target "$ANDROID_RUST_TARGET" --release
)
TOKENIZERS_RUST_ARCHIVE="$TOKENIZERS_BUILD_DIR/$ANDROID_RUST_TARGET/release/libtokenizers_c.a"
test -s "$TOKENIZERS_RUST_ARCHIVE"
cp "$TOKENIZERS_RUST_ARCHIVE" "$TOKENIZERS_BUILD_DIR/libtokenizers_c.a"
echo "Tokenizers Rust preflight build passed."

# Preflight each Hexagon patch section independently before the expensive native
# core build. This catches source drift and safely supports partially applied patches.
GGML_DIR="$CPP_ROOT/3rdparty/stable-diffusion.cpp/ggml"
GGML_PATCH="$CPP_ROOT/dit/ggml.patch"

# The container runs as root while submodules are checked out by the hosted
# runner. Mark only this exact nested repository as trusted before Git reads it.
git config --global --add safe.directory "$GGML_DIR"
EXPECTED_GGML_REVISION=f0ac7d87039573d032db5382e3d211127eac7ea2
GGML_REVISION="$(git -C "$GGML_DIR" rev-parse --verify HEAD)"
if [[ "$GGML_REVISION" != "$EXPECTED_GGML_REVISION" ]]; then
    echo "::error::Unexpected ggml revision: $GGML_REVISION (expected $EXPECTED_GGML_REVISION)"
    exit 1
fi
echo "Pinned ggml revision: $GGML_REVISION"
# ConvRot must dispatch through the matching SD graph builder and HTP kernel.
# The older graph sent W8 weights to a generic I8 stub that aborts at runtime.
if ! grep -Fq 'GGML_TENSOR_FLAG_W8_CONVROT' "$GGML_DIR/../src/model/common/ggml_block.hpp" ||
   ! grep -Fq 'hmx-w8a8-gemm.c' "$GGML_DIR/src/ggml-hexagon/htp/CMakeLists.txt" ||
   ! grep -Fq 'op_matmul_convrot_w8a8(' "$GGML_DIR/src/ggml-hexagon/htp/main.c"; then
    echo "::error::Missing ConvRot W8A8 graph or Hexagon dispatch"
    exit 1
fi
for patch_target in \
    "src/ggml-hexagon/CMakeLists.txt" \
    "src/ggml-hexagon/htp/cpy-ops.c"; do
    if (cd "$GGML_DIR" && git apply "--include=$patch_target" --reverse --check "$GGML_PATCH"); then
        echo "Hexagon patch already applied: $patch_target"
    elif (cd "$GGML_DIR" && git apply "--include=$patch_target" --check "$GGML_PATCH"); then
        echo "Hexagon patch can be applied cleanly: $patch_target"
    else
        echo "::error::Hexagon patch does not match pinned ggml source: $patch_target"
        (cd "$GGML_DIR" && git status --short -- "$patch_target") || true
        exit 1
    fi
done

cd "$CPP_ROOT"
bash build.sh
bash dit/build.sh

test -s "$APP_JNI_DIR/libstable_diffusion_core.so"
test -s "$APP_JNI_DIR/libdit_engine.so"
for htp_version in v73 v75 v79 v81; do
    test -s "$APP_ASSETS_DIR/ditlibs/libggml-htp-${htp_version}.so"
done

echo "Native output verification passed."
echo "Native ccache statistics:"
ccache --show-stats
