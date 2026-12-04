package com.cvlvky.cloudroll.player

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.mutableStateOf
import androidx.media3.cast.Cast
import androidx.media3.cast.CastParams
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.cvlvky.cloudroll.tg.TgMedia
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability

/**
 * Cast to TV: plays the viewer's video on a Chromecast or a TV with Google Cast built in, on the
 * same Wi-Fi. The TV reads the video from the phone ([LanStream]), which streams it from Telegram.
 * Needs Google Play services; without them the Cast button doesn't show.
 */
@OptIn(UnstableApi::class)
object CastSupport {
    private const val TAG = "CastSupport"

    /** True once Cast could start on this phone. */
    val ready = mutableStateOf(false)

    /** True while connected to a TV. */
    val connected = mutableStateOf(false)

    /** The TV's name while connected. */
    val device = mutableStateOf("")

    /** The key of the video playing on the TV, or "". */
    val castingKey = mutableStateOf("")

    private var started = false
    private var appContext: Context? = null
    private var remote: RemoteCastPlayer? = null

    private val listener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) = on(session)
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = on(session)
        override fun onSessionEnded(session: CastSession, error: Int) = off()
        override fun onSessionSuspended(session: CastSession, reason: Int) = off()
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionStartFailed(session: CastSession, error: Int) = off()
        override fun onSessionEnding(session: CastSession) = Unit
        override fun onSessionResuming(session: CastSession, sessionId: String) = Unit
        override fun onSessionResumeFailed(session: CastSession, error: Int) = off()
    }

    private fun on(session: CastSession) {
        connected.value = true
        device.value = session.castDevice?.friendlyName.orEmpty()
    }

    private fun off() {
        connected.value = false
        device.value = ""
        castingKey.value = ""
        LanStream.stop()
    }

    /** Starts Cast once (main thread). Does nothing on phones without Google Play services. */
    fun init(ctx: Context) {
        if (started) return
        started = true
        appContext = ctx.applicationContext
        val services = runCatching { GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) }.getOrDefault(ConnectionResult.SERVICE_MISSING)
        if (services != ConnectionResult.SUCCESS) return
        try {
            val cast = Cast.getSingletonInstance(ctx.applicationContext)
            cast.initialize(
                CastParams.Builder()
                    .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
                    .build(),
            )
            cast.addSessionManagerListener(listener)
            ready.value = true
        } catch (e: Exception) {
            Log.w(TAG, "Cast is not available", e)
        }
    }

    /** The player that controls the TV. */
    fun player(ctx: Context): RemoteCastPlayer {
        remote?.let { return it }
        return RemoteCastPlayer.Builder(ctx.applicationContext).build().also { remote = it }
    }

    /** Sends [m] to the TV at [positionMs]. False when the phone has no local network address. */
    fun play(ctx: Context, m: TgMedia, title: String, positionMs: Long): Boolean {
        val url = LanStream.serve(ctx, m) ?: return false
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(LanStream.castMime(m))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setMediaType(if (m.duration >= 40 * 60) MediaMetadata.MEDIA_TYPE_MOVIE else MediaMetadata.MEDIA_TYPE_VIDEO)
                    .build(),
            )
            .build()
        return try {
            val p = player(ctx)
            p.setMediaItem(item, positionMs)
            p.prepare()
            p.play()
            castingKey.value = m.key
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not cast", e)
            false
        }
    }

    /** Where the TV has got to in the video, in milliseconds. */
    fun position(): Long = remote?.currentPosition ?: 0L

    fun duration(): Long = remote?.duration?.takeIf { it > 0 } ?: 0L

    fun isPlaying(): Boolean = remote?.isPlaying == true

    fun toggle() {
        val p = remote ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun seekTo(ms: Long) {
        remote?.seekTo(ms)
    }

    fun state(): Int = remote?.playbackState ?: Player.STATE_IDLE

    /** Stops playing on the TV and disconnects. */
    fun stop(ctx: Context) {
        try {
            Cast.getSingletonInstance(ctx.applicationContext).endCurrentSession(true)
        } catch (e: Exception) {
            Log.w(TAG, "Could not stop casting", e)
        }
        off()
    }
}
