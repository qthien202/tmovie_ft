/**
 * GET /hls?u=<playlist URL>: the stream's HLS playlist without the ads the providers splice in.
 * The filter is tmovie-core's (rust/core/src/hls.rs), the same code the Android apps run.
 *
 * Only playlists (a few KB of text) pass through here. Segment URIs are made absolute so the video
 * itself is fetched straight from the provider; variant playlists point back at /hls so they are
 * cleaned too.
 */
import { cleanPlaylist } from './_core/core.js';

export async function onRequestGet({ request }) {
  const target = new URL(request.url).searchParams.get('u') || '';
  let src;
  try { src = new URL(target); } catch { return new Response('bad url', { status: 400 }); }
  if (!/^https?:$/.test(src.protocol) || !/\.m3u8$/i.test(src.pathname)) return new Response('not a playlist', { status: 400 });

  const res = await fetch(src, { headers: { 'User-Agent': 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X)' }, cf: { cacheTtl: 300, cacheEverything: true } });
  if (!res.ok) return new Response(`upstream ${res.status}`, { status: 502 });
  const text = await res.text();
  if (!text.startsWith('#EXTM3U') || text.length > 4_000_000) return new Response('not a playlist', { status: 502 });

  const self = new URL(request.url);
  const body = text.includes('#EXT-X-STREAM-INF') ? rewriteMaster(text, res.url, self) : absolutize(cleanPlaylist(text) ?? text, res.url);
  return new Response(body, {
    headers: {
      'Content-Type': 'application/vnd.apple.mpegurl',
      'Cache-Control': 'public, max-age=300',
      'Access-Control-Allow-Origin': '*',
    },
  });
}

/** Variant playlists go back through /hls; other URIs become absolute. */
function rewriteMaster(text, base, self) {
  return text.split('\n').map((line) => {
    const t = line.trim();
    if (!t || t.startsWith('#')) return line.replace(/URI="([^"]+)"/g, (_, u) => `URI="${new URL(u, base)}"`);
    const abs = new URL(t, base).toString();
    return /\.m3u8(\?|$)/i.test(abs) ? `${self.origin}/hls?u=${encodeURIComponent(abs)}` : abs;
  }).join('\n');
}

function absolutize(text, base) {
  return text.split('\n').map((line) => {
    const t = line.trim();
    if (!t) return line;
    if (t.startsWith('#')) return line.replace(/URI="([^"]+)"/g, (_, u) => `URI="${new URL(u, base)}"`);
    return new URL(t, base).toString();
  }).join('\n');
}
