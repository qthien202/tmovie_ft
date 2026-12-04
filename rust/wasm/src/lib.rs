//! tmovie-core for web/functions (plain exports, no bindings library): the caller `alloc`s, writes UTF-8 in,
//! calls, reads `out_ptr`/`out_len`, then frees both. See web/functions/_core/core.js.

use std::cell::RefCell;

thread_local!(static OUT: RefCell<Vec<u8>> = const { RefCell::new(Vec::new()) });

#[no_mangle]
pub extern "C" fn alloc(len: usize) -> *mut u8 { std::mem::ManuallyDrop::new(Vec::<u8>::with_capacity(len)).as_mut_ptr() }

/// # Safety
/// `ptr`/`len` come from `alloc(len)` and are freed once.
#[no_mangle]
pub unsafe extern "C" fn free(ptr: *mut u8, len: usize) { drop(Vec::from_raw_parts(ptr, 0, len)) }

#[no_mangle]
pub extern "C" fn out_ptr() -> *const u8 { OUT.with(|o| o.borrow().as_ptr()) }

#[no_mangle]
pub extern "C" fn out_len() -> usize { OUT.with(|o| o.borrow().len()) }

/// 1 with the cleaned playlist in the output, 0 when it stays as it is.
/// # Safety
/// `ptr`/`len` is UTF-8 written into memory from `alloc`.
#[no_mangle]
pub unsafe extern "C" fn clean_playlist(ptr: *const u8, len: usize) -> u32 {
    let text = String::from_utf8_lossy(std::slice::from_raw_parts(ptr, len));
    match tmovie_core::hls::clean(&text) {
        Some(out) => { OUT.with(|o| *o.borrow_mut() = out.into_bytes()); 1 }
        None => 0,
    }
}
