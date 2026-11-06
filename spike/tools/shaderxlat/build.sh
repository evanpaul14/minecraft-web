#!/bin/sh
# Builds harness/shaderxlat.wasm from the naga 30.0.1 crates in the cargo cache (no network once fetched).
# Needs a sysroot with the wasm32-unknown-unknown std matching the compiler: spike/build/rust-sysroot (see docs/blockers.md, iteration 21).
set -e
cd "$(dirname "$0")"
SYSROOT="$(cd ../.. && pwd)/build/rust-sysroot"
RUSTC="$SYSROOT/bin/rustc" cargo build --offline --release --target wasm32-unknown-unknown --lib
cp target/wasm32-unknown-unknown/release/shaderxlat.wasm ../../harness/shaderxlat.wasm
ls -l ../../harness/shaderxlat.wasm
