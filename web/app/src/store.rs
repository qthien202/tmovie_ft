//! What the apps keep in their library and settings, kept in this browser's localStorage.

use std::collections::HashMap;

use serde::{de::DeserializeOwned, Serialize};

use crate::api::Film;

fn storage() -> Option<web_sys::Storage> { web_sys::window()?.local_storage().ok().flatten() }

pub fn get<T: DeserializeOwned>(key: &str) -> Option<T> {
    serde_json::from_str(&storage()?.get_item(key).ok()??).ok()
}

pub fn set<T: Serialize>(key: &str, value: &T) {
    if let (Some(s), Ok(json)) = (storage(), serde_json::to_string(value)) {
        let _ = s.set_item(key, &json);
    }
}

pub fn remove(key: &str) {
    if let Some(s) = storage() { let _ = s.remove_item(key); }
}

/// Watch progress per film: the core's record (same rules as the other apps).
pub use tmovie_core::library::WatchRecord as Watch;
use tmovie_core::library::EpisodeRef;

/// Stored films come back without the fields the core derives.
fn ready(mut w: Watch) -> Watch { w.film = w.film.prepare(); w }

pub fn history() -> Vec<Watch> {
    let mut all: Vec<Watch> = get::<HashMap<String, Watch>>("tm.hist").unwrap_or_default().into_values().map(ready).collect();
    all.sort_by(|a, b| b.updated_at.total_cmp(&a.updated_at));
    all
}

pub fn watch(slug: &str) -> Option<Watch> { get::<HashMap<String, Watch>>("tm.hist")?.remove(slug).map(ready) }

#[allow(clippy::too_many_arguments)]
pub fn save_watch(film: &Film, server: usize, episode: usize, name: &str, ep_slug: &str, position: f64, duration: f64) {
    let mut all: HashMap<String, Watch> = get("tm.hist").unwrap_or_default();
    let w = tmovie_core::library::record_watch(all.remove(&film.slug), film.clone(), EpisodeRef { server: server as u32, index: episode as u32 },
        name.to_string(), ep_slug.to_string(), position, duration, js_sys::Date::now());
    all.insert(film.slug.clone(), w.clone());
    set("tm.hist", &all);
    crate::account::push_watch(&w, false);
}

pub fn forget(slug: &str) {
    let mut all: HashMap<String, Watch> = get("tm.hist").unwrap_or_default();
    all.remove(slug);
    set("tm.hist", &all);
    remove(&frame_key(slug));
    crate::account::push_forget(slug);
}

pub fn clear_saved() {
    for f in saved() { crate::account::push_saved(&f, false) }
    set("tm.list", &Vec::<Film>::new());
}

/// "Danh sách của tôi", newest first.
pub fn saved() -> Vec<Film> { get::<Vec<Film>>("tm.list").unwrap_or_default().into_iter().map(Film::prepare).collect() }

pub fn is_saved(slug: &str) -> bool { saved().iter().any(|f| f.slug == slug) }

/// Adds or removes; returns whether it is now saved.
pub fn toggle_saved(film: &Film) -> bool {
    let mut l = saved();
    let on = !l.iter().any(|f| f.slug == film.slug);
    if on { l.insert(0, film.clone()); } else { l.retain(|f| f.slug != film.slug); }
    set("tm.list", &l);
    crate::account::push_saved(film, on);
    on
}

/// The frame on screen when the viewer paused or left a film (a JPEG data URL), for "Xem tiếp".
pub fn frame_key(slug: &str) -> String { format!("tm.frame.{slug}") }

pub fn frame(slug: &str) -> Option<String> { storage()?.get_item(&frame_key(slug)).ok()? }

pub fn set_frame(slug: &str, data_url: &str) {
    if let Some(s) = storage() {
        // Full storage: drop the oldest frames and try once more.
        if s.set_item(&frame_key(slug), data_url).is_err() {
            for w in history().iter().skip(6) { let _ = s.remove_item(&frame_key(&w.film.slug)); }
            let _ = s.set_item(&frame_key(slug), data_url);
        }
    }
}

/// Settings, same keys and defaults as the apps.
pub fn flag(key: &str, default: bool) -> bool { get(key).unwrap_or(default) }
pub fn set_flag(key: &str, on: bool) { set(key, &on) }
