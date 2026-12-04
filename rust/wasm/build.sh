#!/bin/sh
# Builds tmovie-core for the web's functions: web/functions/_core/core.wasm (committed, so a deploy needs no Rust).
set -e
cd "$(dirname "$0")/../.."
cargo build -p tmovie-wasm --target wasm32-unknown-unknown --release
cp target/wasm32-unknown-unknown/release/tmovie_wasm.wasm web/functions/_core/core.wasm
ls -l web/functions/_core/core.wasm
