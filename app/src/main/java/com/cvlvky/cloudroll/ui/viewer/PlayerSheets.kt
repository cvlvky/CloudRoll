package com.cvlvky.cloudroll.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.player.Aspect
import com.cvlvky.cloudroll.player.TrackChoice
import com.cvlvky.cloudroll.player.VideoPlayback
import com.cvlvky.cloudroll.player.VideoUiState

/** Which sheet is open over the player. */
enum class PlayerSheet { SPEED, ASPECT, AUDIO, SUBTITLES, SETTINGS }

private val SheetBg = Color(0xFF14171C)
private val SheetText = Color(0xFFEDEFF3)
private val SheetDim = Color(0xFF9AA1AC)

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
private val SUB_COLORS = listOf(Color.White, Color(0xFFFFE24B), Color(0xFF8CF3A6), Color(0xFF7FE7FF), Color(0xFF101010))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSheetHost(
    sheet: PlayerSheet?,
    state: VideoUiState,
    onDismiss: () -> Unit,
    onSpeed: (Float) -> Unit,
    onAspect: (Aspect) -> Unit,
    onAudio: (String) -> Unit,
    onText: (String) -> Unit,
    onTextOff: () -> Unit,
    onFindSubtitle: () -> Unit,
    onClearSubtitle: () -> Unit,
) {
    if (sheet == null) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SheetBg,
        contentColor = SheetText,
        scrimColor = Color.Black.copy(alpha = 0.5f),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp),
        ) {
            when (sheet) {
                PlayerSheet.SPEED -> SpeedSheet(state.speed, onSpeed)
                PlayerSheet.ASPECT -> AspectSheet(state.aspect, onAspect)
                PlayerSheet.AUDIO -> AudioSheet(state.audioTracks, onAudio)
                PlayerSheet.SUBTITLES -> SubtitleSheet(state, onText, onTextOff, onFindSubtitle, onClearSubtitle)
                PlayerSheet.SETTINGS -> SettingsSheet()
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String, detail: String? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = SheetText)
        if (detail != null) {
            Spacer(Modifier.height(2.dp))
            Text(detail, fontSize = 12.sp, color = SheetDim)
        }
    }
}

@Composable
private fun RowItem(
    title: String,
    detail: String = "",
    selected: Boolean = false,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (enabled) SheetText else SheetDim,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotBlank()) {
                Text(detail, color = SheetDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) trailing()
        if (selected) Icon(Icons.Filled.Check, "Selected", tint = PlayerAccent, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SpeedSheet(current: Float, onSpeed: (Float) -> Unit) {
    SheetTitle("Playback speed", "Pitch stays the same while the video changes pace")
    SPEEDS.forEach { speed ->
        RowItem(
            title = if (speed == 1f) "Normal (1×)" else "${trim(speed)}×",
            selected = kotlin.math.abs(current - speed) < 0.01f,
            onClick = { onSpeed(speed) },
        )
    }
}

private fun trim(v: Float): String =
    if (v == v.toInt().toFloat()) v.toInt().toString() else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

@Composable
private fun AspectSheet(current: Aspect, onAspect: (Aspect) -> Unit) {
    SheetTitle("Picture", "How the video fills the screen")
    Aspect.entries.forEach { aspect ->
        RowItem(aspect.label, aspect.detail, selected = current == aspect, onClick = { onAspect(aspect) })
    }
}

@Composable
private fun AudioSheet(tracks: List<TrackChoice>, onAudio: (String) -> Unit) {
    SheetTitle("Audio track", "Every soundtrack inside this file")
    if (tracks.isEmpty()) {
        Text("This file has a single audio track.", color = SheetDim, fontSize = 13.sp, modifier = Modifier.padding(20.dp))
    }
    tracks.forEach { track ->
        RowItem(
            title = track.label,
            detail = if (!track.supported) "Not playable on this phone" else track.detail,
            selected = track.selected,
            enabled = track.supported,
            onClick = { onAudio(track.id) },
        )
    }
}

@Composable
private fun SubtitleSheet(
    state: VideoUiState,
    onText: (String) -> Unit,
    onTextOff: () -> Unit,
    onFindSubtitle: () -> Unit,
    onClearSubtitle: () -> Unit,
) {
    val delay by Prefs.subDelayMs.flow.collectAsState()
    val size by Prefs.subSizePct.flow.collectAsState()
    val colorIndex by Prefs.subColor.flow.collectAsState()
    val bg by Prefs.subBgPct.flow.collectAsState()
    val position by Prefs.subPosPct.flow.collectAsState()

    SheetTitle("Subtitles", "Tracks inside the file, or a subtitle posted in the chat")
    RowItem(
        title = "Off",
        selected = !state.subtitleOn && state.externalSubtitle == null,
        onClick = {
            onTextOff()
            if (state.externalSubtitle != null) onClearSubtitle()
        },
    )
    state.textTracks.forEach { track ->
        RowItem(
            title = track.label,
            detail = if (!track.supported) "Not playable on this phone" else track.detail,
            selected = track.selected,
            enabled = track.supported,
            onClick = { onText(track.id) },
        )
    }
    state.externalSubtitle?.let { name ->
        RowItem(
            title = name,
            detail = "Subtitle file from this chat",
            selected = true,
            trailing = {
                TextButton(onClick = onClearSubtitle) { Text("Remove", color = SheetDim, fontSize = 12.sp) }
            },
            onClick = {},
        )
    }
    RowItem(
        title = "Find a subtitle in this chat",
        detail = "Looks for .srt, .vtt, .ass or .ssa files posted here",
        trailing = { Icon(Icons.Filled.ClosedCaption, null, tint = SheetDim, modifier = Modifier.size(20.dp)) },
        onClick = onFindSubtitle,
    )

    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
    Spacer(Modifier.height(10.dp))

    Column(Modifier.padding(horizontal = 20.dp)) {
        Text("Delay", fontSize = 13.sp, color = SheetDim)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { VideoPlayback.setSubtitleDelay(delay - 500) }) { Text("−0.5 s", color = SheetText) }
            Text(
                if (delay == 0) "In sync" else String.format(java.util.Locale.US, "%+.1f s", delay / 1000f),
                color = SheetText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            TextButton(onClick = { VideoPlayback.setSubtitleDelay(delay + 500) }) { Text("+0.5 s", color = SheetText) }
        }
        if (delay != 0) {
            TextButton(onClick = { VideoPlayback.setSubtitleDelay(0) }) { Text("Back in sync", color = PlayerAccent, fontSize = 12.sp) }
        }

        Spacer(Modifier.height(8.dp))
        Text("Text size · ${size}%", fontSize = 13.sp, color = SheetDim)
        Slider(
            value = size.toFloat(),
            onValueChange = { Prefs.subSizePct.value = it.toInt() },
            valueRange = 60f..200f,
            steps = 13,
            colors = SliderDefaults.colors(thumbColor = PlayerAccent, activeTrackColor = PlayerAccent),
        )

        Text("Text colour", fontSize = 13.sp, color = SheetDim)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SUB_COLORS.forEachIndexed { index, color ->
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(color)
                        .clickable { Prefs.subColor.value = index },
                    contentAlignment = Alignment.Center,
                ) {
                    if (index == colorIndex) {
                        Icon(
                            Icons.Filled.Check,
                            "Chosen",
                            tint = if (index == 4) Color.White else Color.Black,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("Background · ${bg}%", fontSize = 13.sp, color = SheetDim)
        Slider(
            value = bg.toFloat(),
            onValueChange = { Prefs.subBgPct.value = it.toInt() },
            valueRange = 0f..90f,
            colors = SliderDefaults.colors(thumbColor = PlayerAccent, activeTrackColor = PlayerAccent),
        )

        Text("Height on screen · ${position}%", fontSize = 13.sp, color = SheetDim)
        Slider(
            value = position.toFloat(),
            onValueChange = { Prefs.subPosPct.value = it.toInt() },
            valueRange = 2f..40f,
            colors = SliderDefaults.colors(thumbColor = PlayerAccent, activeTrackColor = PlayerAccent),
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SettingsSheet() {
    val step by Prefs.seekStepSec.flow.collectAsState()
    val sensitivity by Prefs.gestureSensitivity.flow.collectAsState()
    val resume by Prefs.resumeVideos.flow.collectAsState()
    val pip by Prefs.pip.flow.collectAsState()

    SheetTitle("Player settings", "Applies to every video")
    Text("Seek step", fontSize = 13.sp, color = SheetDim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(5, 10, 15, 30, 60).forEach { seconds ->
            val chosen = step == seconds
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (chosen) PlayerAccent else Color.White.copy(alpha = 0.08f))
                    .clickable { Prefs.seekStepSec.value = seconds }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${seconds}s",
                    color = if (chosen) Color.Black else SheetText,
                    fontSize = 13.sp,
                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }

    Spacer(Modifier.height(14.dp))
    Text("Swipe sensitivity", fontSize = 13.sp, color = SheetDim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Slow" to 0, "Normal" to 1, "Fast" to 2).forEach { (label, value) ->
            val chosen = sensitivity == value
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (chosen) PlayerAccent else Color.White.copy(alpha = 0.08f))
                    .clickable { Prefs.gestureSensitivity.value = value }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (chosen) Color.Black else SheetText,
                    fontSize = 13.sp,
                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
    Text(
        "How much of the film a swipe across the screen covers",
        fontSize = 11.sp,
        color = SheetDim,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )

    Spacer(Modifier.height(8.dp))
    RowItem(
        title = "Continue where I stopped",
        detail = "Films and long videos reopen at the last position",
        trailing = {
            Switch(
                checked = resume,
                onCheckedChange = { Prefs.resumeVideos.value = it },
                colors = SwitchDefaults.colors(checkedTrackColor = PlayerAccent),
            )
        },
        onClick = { Prefs.resumeVideos.value = !resume },
    )
    RowItem(
        title = "Play in a small window",
        detail = "Leaving the app keeps the video going in picture-in-picture",
        trailing = {
            Switch(
                checked = pip,
                onCheckedChange = { Prefs.pip.value = it },
                colors = SwitchDefaults.colors(checkedTrackColor = PlayerAccent),
            )
        },
        onClick = { Prefs.pip.value = !pip },
    )
}
