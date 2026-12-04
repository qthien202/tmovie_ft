# rust/

`wasm/`: tmovie-core as WebAssembly for the web's Cloudflare functions (`build.sh` writes
`web/functions/_core/core.wasm`, committed so deploys need no Rust).

The core itself is private: `private/rust/core` (see `private/rust/README.md`). Everything else in the
workspace is listed in the root `Cargo.toml`.
