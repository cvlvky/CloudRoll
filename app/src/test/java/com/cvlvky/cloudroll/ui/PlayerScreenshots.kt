package com.cvlvky.cloudroll.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cvlvky.cloudroll.player.Aspect
import com.cvlvky.cloudroll.player.TrackChoice
import com.cvlvky.cloudroll.player.VideoUiState
import com.cvlvky.cloudroll.ui.viewer.PlayerControls
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The player's controls, drawn over black at phone sizes: portrait, landscape, while buffering,
 * with the controls away, locked, and after a playback failure. No player is involved: the controls
 * are a pure function of the state, which is exactly what makes them checkable here.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = Application::class)
class PlayerScreenshots {

    private fun state(
        playing: Boolean = true,
        buffering: Boolean = false,
        duration: Long = 2 * 60 * 60 * 1000L + 14 * 60 * 1000L + 5_000L,
        position: Long = 38 * 60 * 1000L + 12_000L,
        speed: Float = 1f,
        aspect: Aspect = Aspect.FIT,
        error: String? = null,
    ) = VideoUiState(
        title = "Kumbalangi Nights",
        chat = "Malayalam Movies",
        playing = playing,
        buffering = buffering,
        positionMs = position,
        durationMs = duration,
        bufferedMs = position + 4 * 60 * 1000L,
        speed = speed,
        aspect = aspect,
        videoWidth = 1920,
        videoHeight = 1080,
        hasPrev = true,
        hasNext = true,
        audioTracks = listOf(
            TrackChoice("a0", "Malayalam", "eac3 · 6ch", selected = true),
            TrackChoice("a1", "Tamil", "aac · 2ch"),
        ),
        textTracks = listOf(
            TrackChoice("t0", "English", "subrip", selected = true),
            TrackChoice("t1", "Malayalam", "subrip"),
        ),
        error = error,
        canRetry = error != null,
    )

    private fun shot(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        captureRoboImage("build/outputs/roborazzi/$name.png") {
            PreviewTheme(true) {
                Box(Modifier.fillMaxSize().background(Color(0xFF101010))) { content() }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun controls(
        state: VideoUiState,
        visible: Boolean = true,
        locked: Boolean = false,
        remaining: Boolean = true,
    ) {
        PlayerControls(
            state = state.copy(locked = locked),
            visible = visible,
            remaining = remaining,
            seekStepSec = 10,
            onToggleRemaining = {},
            onBack = {},
            onPlayPause = {},
            onSeekTo = {},
            onSeekBy = {},
            onPrev = {},
            onNext = {},
            onLock = {},
            onSpeed = {},
            onAspect = {},
            onSubtitles = {},
            onAudio = {},
            onSettings = {},
            onRotate = {},
            onPip = {},
            onRetry = {},
            onOpenExternal = {},
            onSave = {},
            onShare = {},
            onInfo = {},
            onChat = {},
            onTelegram = {},
        )
    }

    @Test
    fun portraitPlaying() = shot("player_portrait") { controls(state()) }

    @Test
    fun portraitPaused() = shot("player_paused") { controls(state(playing = false, speed = 1.5f, aspect = Aspect.ZOOM), remaining = false) }

    @Test
    fun controlsAway() = shot("player_idle") { controls(state(), visible = false) }

    @Test
    fun locked() = shot("player_locked") { controls(state(), visible = false, locked = true) }

    @Test
    fun failure() = shot("player_error") { controls(state(playing = false, error = "Telegram stopped sending this file.")) }

    @Test
    @Config(sdk = [35], qualifiers = "w915dp-h412dp-xxhdpi", application = Application::class)
    fun landscape() = shot("player_landscape") { controls(state()) }
}
