package com.thientech.tmovie.core.data

import android.content.Context
import com.thientech.tmovie.core.model.EpisodeRef
import com.thientech.tmovie.core.model.Film
import com.thientech.tmovie.core.model.WatchRecord
import com.thientech.tmovie.core.model.filmFromJson
import com.thientech.tmovie.core.model.filmToJson
import com.thientech.tmovie.core.model.recordWatch
import com.thientech.tmovie.core.model.watchFromJson
import com.thientech.tmovie.core.model.watchProgress
import com.thientech.tmovie.core.model.watchToJson
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class SavedFilm(val film: Film, val addedAt: Long)

/** 0…1 of an episode watched (tmovie-core's rule). */
fun WatchRecord.progress(episodeSlug: String): Float = watchProgress(this, episodeSlug).toFloat()

/** Progress of the episode last played, for "Xem tiếp" cards. */
val WatchRecord.lastProgress: Float get() = progress(episodeSlug)

/**
 * On-device library (replaces the Flutter Drift tables): My List, watch history, resume points.
 * Held in memory as StateFlows and written to one JSON file shortly after each change.
 */
// ponytail: one JSON file rewritten on change; move to Room if the library grows to thousands of rows.
@OptIn(FlowPreview::class)
object Library {
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var file: File

    private val _saved = MutableStateFlow<List<SavedFilm>>(emptyList())
    private val _history = MutableStateFlow<List<WatchRecord>>(emptyList())

    /** Newest first. */
    val saved: StateFlow<List<SavedFilm>> = _saved.asStateFlow()

    /** Most recently watched first. */
    val history: StateFlow<List<WatchRecord>> = _history.asStateFlow()

    fun init(context: Context) {
        file = File(context.filesDir, "library.json")
        // Films and records are read by the core (it also reads the field names older versions wrote).
        runCatching { json.parseToJsonElement(file.readText()).jsonObject }.getOrNull()?.let { root ->
            _saved.value = root["saved"]?.jsonArray.orEmpty().mapNotNull { e ->
                val o = e.jsonObject
                filmFromJson(o["film"].toString())?.let { SavedFilm(it, o["addedAt"]?.jsonPrimitive?.longOrNull ?: 0) }
            }
            _history.value = root["history"]?.jsonArray.orEmpty().mapNotNull { watchFromJson(it.toString()) }
        }
        kotlinx.coroutines.flow.merge(_saved, _history).drop(2).debounce(500).onEach { persist() }.launchIn(scope)
    }

    private fun persist() {
        val tmp = File(file.parentFile, "library.json.tmp")
        val root = buildJsonObject {
            put("saved", JsonArray(_saved.value.map { buildJsonObject { put("film", json.parseToJsonElement(filmToJson(it.film))); put("addedAt", JsonPrimitive(it.addedAt)) } }))
            put("history", JsonArray(_history.value.map { json.parseToJsonElement(watchToJson(it)) }))
        }
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    fun isSaved(slug: String) = _saved.value.any { it.film.slug == slug }

    fun record(slug: String): WatchRecord? = _history.value.firstOrNull { it.film.slug == slug }

    /** Adds or removes from My List; returns the new state. */
    fun toggleSaved(film: Film): Boolean {
        val wasSaved = isSaved(film.slug)
        _saved.update { list ->
            if (wasSaved) list.filterNot { it.film.slug == film.slug }
            else listOf(SavedFilm(film, System.currentTimeMillis())) + list
        }
        return !wasSaved
    }

    /** Called by the player on start, every 10s, on episode switch and on close. */
    fun save(film: Film, server: Int, episode: Int, episodeName: String, episodeSlug: String, position: Double, duration: Double) {
        _history.update { list ->
            val new = recordWatch(list.firstOrNull { it.film.slug == film.slug }, film, EpisodeRef(server.toUInt(), episode.toUInt()),
                episodeName, episodeSlug, position, duration, System.currentTimeMillis().toDouble())
            listOf(new) + list.filterNot { it.film.slug == film.slug }
        }
    }

    /**
     * Merges synced entries in: missing films are added, newer history wins. Playback positions
     * from the Flutter app are keyed `{slug}_{episodeName}`, so they are stored under the episode name.
     */
    internal fun mergeRemote(favorites: List<LibrarySync.Entry>, history: List<LibrarySync.Entry>, playback: Map<String, Double>) {
        _saved.update { local ->
            val known = local.map { it.film.slug }.toSet()
            (local + favorites.filter { it.film.slug !in known }.map { SavedFilm(it.film, it.timestamp) }).sortedByDescending { it.addedAt }
        }
        _history.update { local ->
            val bySlug = local.associateBy { it.film.slug }.toMutableMap()
            history.forEach { e ->
                val existing = bySlug[e.film.slug]
                if (existing == null || existing.updatedAt < e.timestamp.toDouble()) {
                    val name = e.episode.orEmpty()
                    val positions = playback.filterKeys { it.startsWith("${e.film.slug}_") }.mapKeys { it.key.removePrefix("${e.film.slug}_") }
                    bySlug[e.film.slug] = (existing ?: WatchRecord(e.film)).copy(
                        episodeName = name,
                        episodeSlug = existing?.episodeSlug?.takeIf { existing.episodeName == name } ?: name,
                        positions = (existing?.positions.orEmpty()) + positions,
                        updatedAt = e.timestamp.toDouble(),
                    )
                }
            }
            bySlug.values.sortedByDescending { it.updatedAt }
        }
    }

    fun remove(slug: String) = _history.update { list -> list.filterNot { it.film.slug == slug } }
    fun clearHistory() { _history.value = emptyList() }
    fun clearSaved() { _saved.value = emptyList() }
}
