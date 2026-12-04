//! PhimAPI through tmovie-core (private/rust/core), the same core the Android and iOS apps use. The web only
//! supplies the download ([WebFetch]); URLs, parsing, the 18+ policy, labels and caching are the core's.

use std::sync::Arc;

pub use tmovie_core::model::{Category, Detail, Film, Filter, Hot, Page, Person, Source};
use tmovie_core::api::{Api, Fetch};
use tmovie_core::CoreError;

/// fetch() for the core.
struct WebFetch;

#[async_trait::async_trait(?Send)]
impl Fetch for WebFetch {
    async fn get(&self, url: String) -> Result<Vec<u8>, CoreError> {
        let res = gloo_net::http::Request::get(&url).send().await.map_err(|e| CoreError::Network { msg: e.to_string() })?;
        if !res.ok() { return Err(CoreError::Http { code: res.status() }); }
        res.binary().await.map_err(|e| CoreError::Network { msg: e.to_string() })
    }
}

thread_local!(static API: Arc<Api> = Api::new(Arc::new(WebFetch)));

fn api() -> Arc<Api> { API.with(Arc::clone) }

/// `entitlements/{uid}.allowAdult` of the signed-in account.
pub fn set_allow_adult(allow: bool) { api().set_allow_adult(allow) }

pub async fn list(source: &Source, page: i64, filter: &Filter) -> Result<Page, String> {
    api().list(source.clone(), page as i32, filter.clone()).await.map_err(|e| e.to_string())
}

pub async fn detail(slug: &str) -> Result<Detail, String> { api().detail(slug.into()).await.map_err(|e| e.to_string()) }
pub async fn backdrops(slug: &str) -> Vec<String> { api().backdrops(slug.into()).await }
pub async fn peoples(slug: &str) -> Vec<Person> { api().people(slug.into()).await }
pub async fn taxonomy(kind: &str) -> Vec<Category> { api().taxonomy(kind == "quoc-gia").await }
pub async fn hot() -> Option<Hot> { api().hot().await }
pub async fn home_hero() -> tmovie_core::model::HomeHero { api().home_hero().await }

pub fn ep_label(name: &str) -> String { tmovie_core::text::ep_label(name.into()) }
pub fn plain(html: &str) -> String { tmovie_core::text::plain_text(html.into()) }
pub fn tmdb(path: &str, size: &str) -> String { tmovie_core::text::tmdb_image(Some(path.into()), size.into()).unwrap_or_default() }
pub fn enc(s: &str) -> String { js_sys::encode_uri_component(s).as_string().unwrap_or_default() }
