#!/usr/bin/env bash
# Builds the Rust bridge (core/) for every Android ABI into the app's jniLibs
# and regenerates its Kotlin bindings. Needs rustup with the Android targets,
# cargo-ndk, and the Android NDK.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root/core"

# Prefer rustup's toolchain over any other cargo on PATH (e.g. Homebrew rust),
# which cannot cross-compile to Android.
if command -v rustup >/dev/null; then
  export PATH="$(rustup run stable rustc --print sysroot)/bin:$HOME/.cargo/bin:$PATH"
fi
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  ANDROID_NDK_HOME="$(ls -d "$sdk"/ndk/* | sort -V | tail -1)"
  export ANDROID_NDK_HOME
fi

app="$root/android/app/src/main"
cargo ndk -t armeabi-v7a -t arm64-v8a -t x86_64 -P 24 -o "$app/jniLibs" build --release

# Bindings come from an unstripped host build, which still carries UniFFI metadata.
cargo build --lib
host_lib="$(ls target/debug/libkinema_tv_core.{dylib,so} 2>/dev/null | head -1 || true)"
cargo run --features bindgen --bin uniffi-bindgen -- generate \
  --library "$host_lib" --language kotlin --out-dir "$app/java" --no-format
echo "Rust core built into $app/jniLibs and bindings into $app/java/uniffi"
