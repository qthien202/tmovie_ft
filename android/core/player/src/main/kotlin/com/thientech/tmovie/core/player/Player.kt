package com.thientech.tmovie.core.player

import android.content.Context
import android.content.Intent
import com.thientech.tmovie.core.data.Library
import com.thientech.tmovie.core.model.Detail
import com.thientech.tmovie.core.model.detailToJson
import com.thientech.tmovie.core.model.startEpisode

/** Entry points for playback, used by every screen with a Play button. */
object Player {
    /** The activity that plays; the TV app swaps in its remote-driven player (same extras). */
    var activity: Class<out android.app.Activity> = PlayerActivity::class.java

    /** Plays `servers[server].serverData[index]`, resuming at the saved second. */
    /** [fromDetail]: the film's detail page is underneath, so the player needn't offer it. */
    fun play(context: Context, detail: Detail, server: Int, index: Int, fromDetail: Boolean = false) {
        context.startActivity(
            Intent(context, activity)
                .putExtra(PlayerActivity.EXTRA_DETAIL, detailToJson(detail))
                .putExtra(PlayerActivity.EXTRA_SERVER, server)
                .putExtra(PlayerActivity.EXTRA_INDEX, index)
                .putExtra(PlayerActivity.EXTRA_FROM_DETAIL, fromDetail)
                .addFlags(if (context is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** A live TV channel, in the film player's live mode. */
    fun live(context: Context, name: String, url: String, userAgent: String? = null, referrer: String? = null) {
        context.startActivity(
            Intent(context, activity)
                .putExtra(PlayerActivity.EXTRA_LIVE_NAME, name)
                .putExtra(PlayerActivity.EXTRA_LIVE_URL, url)
                .putExtra(PlayerActivity.EXTRA_LIVE_USER_AGENT, userAgent)
                .putExtra(PlayerActivity.EXTRA_LIVE_REFERRER, referrer)
                .addFlags(if (context is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** "Phát" / "Tiếp tục": the last watched episode, else the first playable one (tmovie-core decides). False when nothing plays. */
    fun start(context: Context, detail: Detail, fromDetail: Boolean = false): Boolean {
        val at = startEpisode(detail, Library.record(detail.film.slug)) ?: return false
        play(context, detail, at.server.toInt(), at.index.toInt(), fromDetail)
        return true
    }
}
