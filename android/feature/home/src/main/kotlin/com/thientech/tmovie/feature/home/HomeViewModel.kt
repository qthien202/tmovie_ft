package com.thientech.tmovie.feature.home

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.thientech.tmovie.core.model.Film
import com.thientech.tmovie.core.model.Filter
import com.thientech.tmovie.core.model.tmdbImage
import com.thientech.tmovie.core.rust.Core
import com.thientech.tmovie.core.ui.ListRoute
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A horizontal rail on Home. */
data class Rail(val title: String, val route: ListRoute)

val homeRails = listOf(
    Rail("Mới cập nhật", ListRoute.type("Mới cập nhật", "phim-moi-cap-nhat")),
    Rail("Phim Hàn Quốc", ListRoute.country("Hàn Quốc", "han-quoc")),
    Rail("Phim Trung Quốc", ListRoute.country("Trung Quốc", "trung-quoc")),
    Rail("Phim lẻ", ListRoute.type("Phim lẻ", "phim-le")),
    Rail("TV Shows", ListRoute.type("TV Shows", "tv-shows")),
    Rail("Hành động", ListRoute.genre("Hành động", "hanh-dong")),
    Rail("Tình cảm", ListRoute.genre("Tình cảm", "tinh-cam")),
    Rail("Kinh dị", ListRoute.genre("Kinh dị", "kinh-di")),
    Rail("Hoạt hình", ListRoute.type("Hoạt hình", "hoat-hinh")),
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val api = Core.api
    var hero by mutableStateOf<List<Film>>(emptyList()); private set
    var top10 by mutableStateOf<List<Film>>(emptyList()); private set
    /** Textless TMDB backdrops (w1280) per hero slug: cleaner key art than PhimAPI thumbs. */
    val heroArt = mutableStateMapOf<String, String>()
    val rails = mutableStateMapOf<Rail, List<Film>>()
    var failed by mutableStateOf(false); private set
    var refreshing by mutableStateOf(false); private set

    init { load() }

    fun load(refresh: Boolean = false) = viewModelScope.launch {
        failed = false
        refreshing = refresh
        coroutineScope {
            // Hero first and independent of the rails, published together with its key art so the
            // image never swaps from thumb to backdrop on screen.
            launch {
                val (h, t) = loadHero(refresh)
                val art = withTimeoutOrNull(2_500) { heroArtFor(h) }.orEmpty()
                heroArt.putAll(art)
                hero = h
                top10 = t
            }
            homeRails.forEach { rail ->
                launch { rails[rail] = runCatching { api.list(rail.route.source, 1, Filter()).items }.getOrDefault(emptyList()) }
            }
        }
        // Art that missed the timeout fills in afterwards (only pages not yet on screen benefit).
        heroArtFor(hero.filter { it.slug !in heroArt }).let(heroArt::putAll)
        failed = hero.isEmpty() && rails.values.all { it.isEmpty() }
        refreshing = false
    }

    /** Textless TMDB backdrops (w1280) per slug. */
    private suspend fun heroArtFor(films: List<Film>): Map<String, String> = coroutineScope {
        films.map { film ->
            async {
                runCatching { api.backdrops(film.slug) }.getOrDefault(emptyList()).firstOrNull()
                    ?.let { tmdbImage(it, "w1280") }?.let { film.slug to it }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    /** tmovie-core picks, the same as every app: Top 10 Vietnam, else most viewed, else freshest. */
    private suspend fun loadHero(@Suppress("UNUSED_PARAMETER") refresh: Boolean): Pair<List<Film>, List<Film>> =
        runCatching { api.homeHero() }.getOrNull()?.let { it.films to it.series } ?: (emptyList<Film>() to emptyList())
}
