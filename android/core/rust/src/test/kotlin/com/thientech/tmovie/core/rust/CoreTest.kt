package com.thientech.tmovie.core.rust

import com.thientech.tmovie.core.model.Api
import com.thientech.tmovie.core.model.CoreException
import com.thientech.tmovie.core.model.EpisodeRef
import com.thientech.tmovie.core.model.Fetch
import com.thientech.tmovie.core.model.Filter
import com.thientech.tmovie.core.model.Source
import com.thientech.tmovie.core.model.cleanPlaylist
import com.thientech.tmovie.core.model.parseM3u
import com.thientech.tmovie.core.model.startEpisode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kotlin → tmovie-core over the real FFI (the host build of the library), with a canned download. */
class CoreTest {
    private val answers = mapOf(
        "danh-sach" to """{"data":{"items":[{"name":"A","slug":"a","thumb_url":"a.jpg","episode_current":"Tập 3","category":[{"name":"Tình Cảm"}]}],
            "params":{"pagination":{"totalPages":2,"currentPage":1}}}}""",
        "/phim/a" to """{"data":{"item":{"name":"A","slug":"a","episodes":[{"server_name":"Vietsub","server_data":[
            {"name":"01","link_m3u8":""},{"name":"02","link_m3u8":"https://x/2.m3u8"}]}]}}}""",
    )

    private val fetch = object : Fetch {
        override suspend fun get(url: String): ByteArray =
            answers.entries.firstOrNull { url.contains(it.key) }?.value?.toByteArray() ?: throw CoreException.Http(404u)
    }

    @Test fun listAndDetail() = runBlocking {
        val api = Api(fetch)
        val page = api.list(Source.Type("phim-bo"), 1, Filter())
        assertEquals("https://phimimg.com/uploads/movies/a.jpg", page.items.single().thumb)
        assertEquals("Tập 3", page.items.single().badge)
        assertTrue(page.hasMore)
        val d = api.detail("a")
        assertTrue(d.playable)
        assertEquals("Tập 2", d.episodes[0].serverData[1].label)
        assertEquals(EpisodeRef(0u, 1u), startEpisode(d, null))
    }

    @Test fun errorsCrossBack() = runBlocking {
        val e = runCatching { Api(fetch).detail("missing") }.exceptionOrNull()
        assertTrue(e is CoreException.Http && e.code.toInt() == 404)
    }

    @Test fun adsAndChannels() {
        val ad = "#EXTM3U\n#EXTINF:6,\na.ts\n#EXTINF:6,\nb.ts\n#EXTINF:6,\nc.ts\n#EXTINF:6,\nd.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:2,\nads/x.ts\n"
        assertTrue(cleanPlaylist(ad)!!.contains("a.ts") && !cleanPlaylist(ad)!!.contains("ads/"))
        assertNull(cleanPlaylist("#EXTM3U\n#EXTINF:6,\na.ts\n"))
        assertEquals("VTV1", parseM3u("#EXTINF:-1 tvg-id=\"VTV1.vn\",VTV1 (720p)\nhttp://x\n").single().name)
    }
}
