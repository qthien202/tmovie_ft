package com.thientech.tmovie.core.player

import com.thientech.tmovie.core.data.ContinueFrames
import android.view.SurfaceView
import android.view.PixelCopy
import android.os.Looper
import android.os.Handler
import android.graphics.Bitmap
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.thientech.tmovie.core.data.Library
import com.thientech.tmovie.core.designsystem.TMovieTheme
import com.thientech.tmovie.core.model.Detail
import com.thientech.tmovie.core.model.EpisodeRef
import com.thientech.tmovie.core.model.detailFromJson
import com.thientech.tmovie.core.model.nextEpisode
import kotlinx.coroutines.delay

private enum class Panel { None, Settings, Episodes }

/**
 * Full-screen landscape HLS player with custom Compose controls: gestures (double-tap seek,
 * scrub, brightness, volume, pinch zoom), lock, quality / audio / subtitle / speed / aspect,
 * sleep timer, next-episode countdown, in-player episode list, PiP and a
 * MediaSession for headset / PiP controls. Resumes at the saved second and saves every 10 s.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var exo: ExoPlayer
    private var session: MediaSession? = null
    private var inPip by mutableStateOf(false)
    private var saveNow: () -> Unit = {}
    /** The film view, for grabbing the frame on screen; the slug it's saved under. */
    private var playerView: PlayerView? = null
    private var frameSlug: String? = null

    /** Saves the frame on screen as the film's "Xem tiếp" still (ContinueFrames), about 640 px wide. */
    private fun snapshot() {
        val slug = frameSlug ?: return
        val sv = playerView?.videoSurfaceView as? SurfaceView ?: return
        if (sv.width == 0 || sv.height == 0 || exo.currentPosition < 3_000) return
        val bitmap = Bitmap.createBitmap(sv.width, sv.height, Bitmap.Config.ARGB_8888)
        val out = ContinueFrames.file(this, slug)
        runCatching {
            PixelCopy.request(sv, bitmap, { result ->
                if (result != PixelCopy.SUCCESS) return@request
                Thread {
                    val w = minOf(640, bitmap.width)
                    val scaled = Bitmap.createScaledBitmap(bitmap, w, bitmap.height * w / bitmap.width, true)
                    runCatching { out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) } }
                }.start()
            }, Handler(Looper.getMainLooper()))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val liveUrl = intent.getStringExtra(EXTRA_LIVE_URL)
        val detail = intent.getStringExtra(EXTRA_DETAIL)?.let(::detailFromJson)
        if (detail == null && liveUrl == null) return finish()
        val startServer = intent.getIntExtra(EXTRA_SERVER, 0)
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Video under the camera hole too. Android 15 does this for edge-to-edge apps; before it
        // (MIUI 14 is Android 13) the default leaves a black strip on the hole's side.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        exo = if (liveUrl != null) {
            StreamPlayer.create(this, live = true, userAgent = intent.getStringExtra(EXTRA_LIVE_USER_AGENT), referrer = intent.getStringExtra(EXTRA_LIVE_REFERRER))
        } else {
            StreamPlayer.create(this)
        }
        session = MediaSession.Builder(this, exo).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setPictureInPictureParams(pipParams())

        setContent {
            TMovieTheme {
                if (detail != null) PlayerScreen(detail, startServer, startIndex)
                else LiveScreen(intent.getStringExtra(EXTRA_LIVE_NAME).orEmpty(), liveUrl!!)
            }
        }
    }

    @Composable
    private fun PlayerScreen(detail: Detail, startServer: Int, startIndex: Int) {
        val servers = detail.episodes.map { it.serverData }
        val serverNames = detail.episodes.mapIndexed { i, e -> e.serverName ?: "Server ${i + 1}" }
        var server by remember { mutableIntStateOf(startServer) }
        var index by remember { mutableIntStateOf(startIndex) }
        val episodes = servers.getOrNull(server).orEmpty()
        val episode = episodes.getOrNull(index)
        val nextIndex = nextEpisode(detail, EpisodeRef(server.toUInt(), index.toUInt()))?.index?.toInt()

        val playback = rememberPlaybackState(exo)
        val gestures = remember { PlayerGestures(this, playback) }
        var controlsVisible by remember { mutableStateOf(true) }
        var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var locked by remember { mutableStateOf(false) }
        var panel by remember { mutableStateOf(Panel.None) }
        var aspect by remember { mutableStateOf(AspectMode.Fit) }
        var sleepMinutes by remember { mutableIntStateOf(0) }
        var sleepAt by remember { mutableLongStateOf(0L) }
        fun interact() { lastInteraction = System.currentTimeMillis(); controlsVisible = true }

        fun save() {
            val ep = episode ?: return
            Library.save(
                film = detail.film, server = server, episode = index, episodeName = ep.name.orEmpty(),
                episodeSlug = ep.slug.orEmpty(), position = exo.currentPosition / 1000.0,
                duration = exo.duration.takeIf { it > 0 }?.div(1000.0) ?: 0.0,
            )
        }
        saveNow = ::save
        frameSlug = detail.film.slug

        fun switchTo(s: Int, i: Int) {
            save()
            server = s
            index = i
            panel = Panel.None
            if (sleepMinutes == -1) { exo.pause(); sleepMinutes = 0 }  // "end of this episode"
        }

        // Load the episode, resuming unless it was basically finished.
        LaunchedEffect(server, index) {
            val ep = episode ?: return@LaunchedEffect
            val url = ep.stream ?: return@LaunchedEffect
            exo.setMediaItem(
                MediaItem.Builder().setUri(url).setMediaMetadata(
                    MediaMetadata.Builder().setTitle(detail.film.name).setSubtitle(ep.name).setArtworkUri(detail.film.thumb?.let(android.net.Uri::parse)).build(),
                ).build(),
            )
            val record = Library.record(detail.film.slug)
            // Synced Flutter positions are keyed by episode name.
            val resume = record?.positions?.get(ep.slug.orEmpty()) ?: record?.positions?.get(ep.name.orEmpty()) ?: 0.0
            val total = record?.durations?.get(ep.slug.orEmpty()) ?: 0.0
            if (resume > 5 && (total == 0.0 || resume < total - 20)) exo.seekTo((resume * 1000).toLong())
            exo.prepare()
            exo.play()
            save()
            interact()
        }

        // Network loss: show a banner, then resume at the same spot once the connection is back
        // (as many times as it takes). Other stream errors retry up to 3 times.
        val online by rememberOnline()
        var recoveries by remember(server, index) { mutableIntStateOf(0) }
        LaunchedEffect(playback.error, online) {
            val e = playback.error ?: return@LaunchedEffect
            val network = e.errorCode in 2000..2999
            if (network && !online) return@LaunchedEffect  // wait; this effect reruns when online flips
            if (!network && e.errorCode != androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) return@LaunchedEffect
            if (online && !network && recoveries >= 3) return@LaunchedEffect
            recoveries++
            val at = exo.currentPosition
            delay(if (network) 500L else 1_000L * recoveries)
            exo.seekTo(at)
            playback.retry()
        }

        // Keep the screen awake while a film plays (the view's keepScreenOn alone wasn't reliable);
        // let it sleep again when paused or finished.
        LaunchedEffect(playback.isPlaying) {
            if (playback.isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // Paused: keep this frame for the "Xem tiếp" card.
            if (!playback.isPlaying && exo.playbackState == androidx.media3.common.Player.STATE_READY) snapshot()
        }

        // Save every 10 s while playing.
        LaunchedEffect(Unit) {
            while (true) {
                delay(10_000)
                if (exo.isPlaying) save()
            }
        }

        // Controls fade out 3 s after the last touch while playing.
        LaunchedEffect(lastInteraction, playback.isPlaying, panel) {
            if (!playback.isPlaying || panel != Panel.None) return@LaunchedEffect
            delay(3_000)
            controlsVisible = false
        }

        // Sleep timer.
        LaunchedEffect(sleepAt) {
            if (sleepAt <= 0) return@LaunchedEffect
            delay((sleepAt - System.currentTimeMillis()).coerceAtLeast(0))
            exo.pause()
            sleepMinutes = 0
            sleepAt = 0
            controlsVisible = true
        }
        // "End of this episode": pause instead of auto-advancing.
        LaunchedEffect(playback.ended, sleepMinutes) {
            if (playback.ended && sleepMinutes == -1) { sleepMinutes = 0; controlsVisible = true }
        }

        BackHandler(enabled = panel != Panel.None || locked) {
            if (panel != Panel.None) panel = Panel.None else { locked = false; interact() }
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        player = exo
                    }.also { playerView = it }
                },
                update = {
                    it.resizeMode = when {
                        aspect == AspectMode.Fill -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        aspect == AspectMode.Zoom || gestures.zoomed -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize().then(
                    if (inPip) Modifier else gestures.modifier(enabled = !locked && panel == Panel.None) {
                        if (panel != Panel.None) panel = Panel.None
                        else if (controlsVisible) controlsVisible = false else interact()
                    },
                ),
            )

            if (!inPip) {
                PlayerControls(
                    playback = playback,
                    gestures = gestures,
                    title = detail.film.name,
                    episodeName = episode?.name.orEmpty(),
                    nextEpisodeName = nextIndex?.let { episodes[it].name ?: "Tập ${it + 1}" },
                    nextThumb = detail.film.thumb,
                    visible = controlsVisible,
                    locked = locked,
                    hasEpisodes = episodes.size > 1 || servers.size > 1,
                    offline = !online,
                    sleepLabel = when (sleepMinutes) { 0 -> null; -1 -> "Hẹn giờ: hết tập"; else -> "Hẹn giờ: $sleepMinutes phút" },
                    onBack = { finish() },
                    onInteract = ::interact,
                    onToggleLock = { locked = !locked; interact() },
                    onPip = { enterPip() },
                    onSettings = { panel = Panel.Settings; interact() },
                    onEpisodes = { panel = Panel.Episodes; interact() },
                    onNext = { if (sleepMinutes != -1) nextIndex?.let { switchTo(server, it) } },
                    onDetail = if (intent.getBooleanExtra(EXTRA_FROM_DETAIL, false)) null else ({
                        // The app's own deep link; MainActivity (singleTask) opens the detail page.
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("tmovie://phim/${detail.film.slug}")).setPackage(packageName))
                        finish()
                    }),
                )

                AnimatedVisibility(
                    panel != Panel.None,
                    enter = slideInHorizontally { it } + fadeIn(),
                    exit = slideOutHorizontally { it } + fadeOut(),
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    when (panel) {
                        Panel.Settings -> SettingsPanel(
                            playback = playback,
                            aspect = aspect,
                            onAspect = { aspect = it; gestures.zoomed = it == AspectMode.Zoom },
                            sleepMinutes = sleepMinutes,
                            onSleep = { m ->
                                sleepMinutes = m
                                sleepAt = if (m > 0) System.currentTimeMillis() + m * 60_000L else 0
                            },
                            onClose = { panel = Panel.None },
                        )
                        else -> EpisodePanel(serverNames, servers, server, index, onPick = ::switchTo, onClose = { panel = Panel.None })
                    }
                }
            }
        }
    }

    /**
     * A live TV channel with the film player's controls, gestures and settings: no seeking (a
     * "TRỰC TIẾP" button rejoins the live edge), episodes, history or voice-over.
     */
    @Composable
    private fun LiveScreen(name: String, url: String) {
        val playback = rememberPlaybackState(exo)
        val gestures = remember { PlayerGestures(this, playback).apply { seekable = false } }
        var controlsVisible by remember { mutableStateOf(true) }
        var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var locked by remember { mutableStateOf(false) }
        var settings by remember { mutableStateOf(false) }
        var aspect by remember { mutableStateOf(AspectMode.Fit) }
        var sleepMinutes by remember { mutableIntStateOf(0) }
        fun interact() { lastInteraction = System.currentTimeMillis(); controlsVisible = true }
        val online by rememberOnline()

        LaunchedEffect(Unit) {
            val uri = Uri.parse(url)
            // Playlist URLs often hide the .m3u8 (`/live/kgtv`, `chunklist`): anything not obviously a file is HLS.
            val ext = uri.path.orEmpty().substringAfterLast('/').substringAfterLast('.', "").lowercase()
            val hls = ext !in setOf("mp4", "mkv", "ts", "webm", "mp3", "aac")
            exo.setMediaItem(
                MediaItem.Builder().setUri(uri).apply { if (hls) setMimeType(MimeTypes.APPLICATION_M3U8) }
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build()).build(),
            )
            exo.prepare()
            exo.play()
        }
        // Fell behind the live window (a stall), or the network is back: rejoin the live edge.
        LaunchedEffect(playback.error, online) {
            val e = playback.error ?: return@LaunchedEffect
            if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW || (online && e.errorCode in 2000..2999)) {
                delay(500)
                exo.seekToDefaultPosition()
                playback.retry()
            }
        }
        LaunchedEffect(playback.isPlaying) {
            if (playback.isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        LaunchedEffect(lastInteraction, playback.isPlaying, settings) {
            if (!playback.isPlaying || settings) return@LaunchedEffect
            delay(3_000)
            controlsVisible = false
        }
        LaunchedEffect(sleepMinutes) {
            if (sleepMinutes <= 0) return@LaunchedEffect
            delay(sleepMinutes * 60_000L)
            exo.pause()
            sleepMinutes = 0
            controlsVisible = true
        }
        BackHandler(enabled = settings || locked) {
            if (settings) settings = false else { locked = false; interact() }
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { ctx -> PlayerView(ctx).apply { useController = false; keepScreenOn = true; player = exo } },
                update = {
                    it.resizeMode = when {
                        aspect == AspectMode.Fill -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        aspect == AspectMode.Zoom || gestures.zoomed -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize().then(
                    if (inPip) Modifier else gestures.modifier(enabled = !locked && !settings) {
                        if (settings) settings = false else if (controlsVisible) controlsVisible = false else interact()
                    },
                ),
            )
            if (!inPip) {
                PlayerControls(
                    playback = playback, gestures = gestures, title = name, episodeName = "",
                    nextEpisodeName = null, nextThumb = null, visible = controlsVisible, locked = locked,
                    hasEpisodes = false, offline = !online,
                    sleepLabel = if (sleepMinutes > 0) "Hẹn giờ: $sleepMinutes phút" else null,
                    onBack = { finish() }, onInteract = ::interact,
                    onToggleLock = { locked = !locked; interact() },
                    onPip = { enterPip() },
                    onSettings = { settings = true; interact() },
                    onEpisodes = {}, onNext = {},
                    onLive = { exo.seekToDefaultPosition(); exo.play() },
                )
                AnimatedVisibility(
                    settings,
                    enter = slideInHorizontally { it } + fadeIn(),
                    exit = slideOutHorizontally { it } + fadeOut(),
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    SettingsPanel(
                        playback = playback, aspect = aspect,
                        onAspect = { aspect = it; gestures.zoomed = it == AspectMode.Zoom },
                        sleepMinutes = sleepMinutes, onSleep = { sleepMinutes = it.coerceAtLeast(0) },
                        onClose = { settings = false },
                    )
                }
            }
        }
    }

    private fun pipParams(): PictureInPictureParams {
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) b.setAutoEnterEnabled(true).setSeamlessResizeEnabled(true)
        return b.build()
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) enterPictureInPictureMode(pipParams())
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ auto-enters via setAutoEnterEnabled; earlier versions do it here.
        if (exo.isPlaying && Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) enterPip()
    }

    // singleTask: a film or channel picked while this one is open (e.g. in PiP) replaces it.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    override fun onPause() {
        // Leaving the film: keep its frame while the surface still holds it.
        if (!isInPictureInPictureMode) snapshot()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        saveNow()
        if (!isInPictureInPictureMode) exo.pause()
    }

    override fun onDestroy() {
        saveNow()
        session?.release()
        exo.release()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_DETAIL = "detail"
        const val EXTRA_SERVER = "server"
        const val EXTRA_INDEX = "index"
        const val EXTRA_FROM_DETAIL = "fromDetail"
        const val EXTRA_LIVE_URL = "liveUrl"
        const val EXTRA_LIVE_NAME = "liveName"
        const val EXTRA_LIVE_USER_AGENT = "liveUserAgent"
        const val EXTRA_LIVE_REFERRER = "liveReferrer"
    }
}
