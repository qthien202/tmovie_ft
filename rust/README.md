# Rust

TMovie's shared processing, in one Cargo workspace (`Cargo.toml` at the repo root, with `web/app`).

| Crate | What it is | Used by |
|---|---|---|
| `core` | HLS ad filter (`hls.rs`), M3U channel lists (`m3u.rs`) | everything below |
| `android` | JNI layer, builds `libtmovie_core.so` | Android phone and TV apps, through `android/core/player` (Kotlin: `RustCore`) |
| `wasm` | plain WebAssembly exports | the web's `/hls` function (`web/functions/_core`) |

## Build

- Tests: `cargo test -p tmovie-core`
- Android: Gradle builds it (`:core:player:buildRustCore`, before every build). Needs once:
  `rustup target add armv7-linux-androideabi aarch64-linux-android x86_64-linux-android` and `cargo install cargo-ndk`.
- Web functions: `rust/wasm/build.sh` writes `web/functions/_core/core.wasm` (committed, so deploys need no Rust).
- Web app: `trunk build --release` in `web/app`, as before.

If the `.so` can't load, the Android apps fall back to their Kotlin versions (`HlsAdFilter.clean`, `parseM3u`).
