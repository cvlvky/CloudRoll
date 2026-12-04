package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.cvlvky.cloudroll.data.Prefs
import kotlinx.coroutines.delay

/**
 * How fast the video plays. The same idea as the speed buttons in the open-source players Next
 * Player and Just Player: the choice is remembered, so every video after it starts at that speed.
 * Holding the screen still plays at 2× for as long as it is held, and gives this speed back after.
 */
@Composable
fun VideoSpeedButton(player: Player, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val percent by Prefs.videoSpeed.flow.collectAsState()
    Box(modifier) {
        OutlinedButton(onClick = { open = true }) {
            Icon(Icons.Filled.Speed, null, Modifier.size(18.dp))
            Text("  ${speedLabel(percent)}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SPEEDS.forEach { p ->
                DropdownMenuItem(
                    text = { Text(speedLabel(p)) },
                    onClick = {
                        Prefs.videoSpeed.value = p
                        player.setPlaybackSpeed(p / 100f)
                        open = false
                    },
                )
            }
        }
    }
}

private val SPEEDS = listOf(25, 50, 75, 100, 125, 150, 175, 200)

private fun speedLabel(percent: Int): String =
    if (percent % 100 == 0) "${percent / 100}×" else "${percent / 100f}×"

/**
 * A sleep timer for the video, like the one VLC and mpv have: the picture pauses on its own after
 * the chosen time, so a film at night does not play on into the morning.
 */
@Composable
fun VideoSleepButton(player: Player, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    var until by remember { mutableLongStateOf(0L) }
    var left by remember { mutableLongStateOf(0L) }
    LaunchedEffect(until) {
        if (until <= 0L) {
            left = 0L
            return@LaunchedEffect
        }
        while (true) {
            val remaining = until - System.currentTimeMillis()
            left = remaining.coerceAtLeast(0L)
            if (remaining <= 0L) {
                player.pause()
                until = 0L
                break
            }
            delay(1_000)
        }
    }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }) {
            Icon(Icons.Filled.Bedtime, null, Modifier.size(18.dp))
            Text(if (left > 0) "  ${(left + 59_999) / 60_000} min" else "  Sleep")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(15, 30, 45, 60).forEach { minutes ->
                DropdownMenuItem(
                    text = { Text("Pause after $minutes minutes") },
                    onClick = {
                        until = System.currentTimeMillis() + minutes * 60_000L
                        open = false
                    },
                )
            }
            if (left > 0) {
                DropdownMenuItem(
                    text = { Text("Turn the timer off") },
                    onClick = {
                        until = 0L
                        open = false
                    },
                )
            }
        }
    }
}

/** The speed and sleep buttons over a video, shown with the controls. */
@Composable
fun VideoExtrasRow(player: Player, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        VideoSpeedButton(player)
        VideoSleepButton(player)
    }
}
