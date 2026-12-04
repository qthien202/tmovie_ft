//! TMovie's shared processing, one copy for every app: the Android phone and TV apps call it through JNI
//! (`rust/android`), the web's /hls function through WebAssembly (`rust/wasm`).

pub mod hls;
pub mod m3u;
