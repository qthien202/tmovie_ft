// tmovie-core (rust/core) in the functions: the same HLS ad filter the Android apps run. Built by rust/wasm/build.sh.
import wasm from './core.wasm';

const core = new WebAssembly.Instance(wasm, {}).exports;

/** The playlist without its ads, or null when it stays as it is. */
export function cleanPlaylist(text) {
  const input = new TextEncoder().encode(text);
  const ptr = core.alloc(input.length);
  new Uint8Array(core.memory.buffer, ptr, input.length).set(input);
  const changed = core.clean_playlist(ptr, input.length);
  core.free(ptr, input.length);
  return changed ? new TextDecoder().decode(new Uint8Array(core.memory.buffer, core.out_ptr(), core.out_len())) : null;
}
