//! `com.thientech.tmovie.core.network.RustCore` (android/core/network): tmovie-core for Kotlin.
//! Bytes in, bytes out (UTF-8), so nothing goes through Java's UTF-16 strings. A panic returns null and the
//! Kotlin side falls back to its own code.

use std::panic::{catch_unwind, AssertUnwindSafe};

use jni::objects::{JByteArray, JClass};
use jni::sys::jbyteArray;
use jni::JNIEnv;

fn bytes_in_out(env: &mut JNIEnv, input: &JByteArray, f: impl FnOnce(&str) -> Option<Vec<u8>>) -> jbyteArray {
    let run = AssertUnwindSafe(|| {
        let bytes = env.convert_byte_array(input).ok()?;
        let out = f(&String::from_utf8_lossy(&bytes))?;
        env.byte_array_from_slice(&out).ok().map(|a| a.into_raw())
    });
    catch_unwind(run).ok().flatten().unwrap_or(std::ptr::null_mut())
}

/// The playlist without ads, or null when it stays as it is.
#[no_mangle]
pub extern "system" fn Java_com_thientech_tmovie_core_network_RustCore_cleanPlaylist<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, playlist: JByteArray<'l>) -> jbyteArray {
    bytes_in_out(&mut env, &playlist, |p| tmovie_core::hls::clean(p).map(String::into_bytes))
}

/// Channels as records split by \u{2}, fields by \u{1}: name, logo, url, user agent, referrer, geo-blocked ("1"),
/// country, categories (";"-joined). An empty field is a missing value.
#[no_mangle]
pub extern "system" fn Java_com_thientech_tmovie_core_network_RustCore_parseM3u<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, text: JByteArray<'l>) -> jbyteArray {
    bytes_in_out(&mut env, &text, |t| {
        let mut out = String::new();
        for (i, c) in tmovie_core::m3u::parse(t).iter().enumerate() {
            if i > 0 { out.push('\u{2}') }
            let fields = [
                c.name.as_str(), c.logo.as_deref().unwrap_or(""), &c.url, c.user_agent.as_deref().unwrap_or(""),
                c.referrer.as_deref().unwrap_or(""), if c.geo_blocked { "1" } else { "" }, c.country.as_deref().unwrap_or(""), &c.categories.join(";"),
            ];
            out.push_str(&fields.join("\u{1}"));
        }
        Some(out.into_bytes())
    })
}
