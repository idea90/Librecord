#!/data/data/com.termux/files/usr/bin/bash
# Builds the DAVE library and puts it where Gradle packs it into the app (64-bit ARM phones).
# Runs natively in Termux on an arm64 phone: Termux's Rust already targets Android, so no NDK is needed.
set -euo pipefail
cd "$(dirname "$0")"
cargo build --release
out=../../app/src/main/jniLibs/arm64-v8a
mkdir -p "$out"
cp target/release/liblibrecord_dave.so "$out/liblibrecord_dave.so"
# Termux bakes in a library path into its own folder; apps can't use it, so drop it.
patchelf --remove-rpath "$out/liblibrecord_dave.so"
ls -l "$out/liblibrecord_dave.so"
