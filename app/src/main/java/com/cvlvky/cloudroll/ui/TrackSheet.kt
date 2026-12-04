package com.cvlvky.cloudroll.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.cvlvky.cloudroll.data.Prefs
import java.util.Locale

/** A language code as a name ("ta" or "tam" → "Tamil"); empty when the file doesn't say. */
@OptIn(UnstableApi::class)
fun languageName(code: String?): String {
    if (code.isNullOrBlank() || code == "und" || code == "zxx" || code == "mul") return ""
    // Films often say "tam" or "mal" (three letters): the same languages as "ta" and "ml".
    val norm = androidx.media3.common.util.Util.normalizeLanguageCode(code) ?: code
    val name = Locale.forLanguageTag(norm).getDisplayLanguage(Locale.ENGLISH)
    return if (name.isBlank() || name.equals(norm, ignoreCase = true)) code.uppercase(Locale.ROOT) else name
}

/** "Stereo", "5.1"… from the number of channels. */
fun channelsName(count: Int): String = when (count) {
    Format.NO_VALUE, 0 -> ""
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$count channels"
}

/** How a track reads in the sheet: "Tamil · 5.1 · Dolby Digital", or "Track 2" when it says nothing. */
fun trackLabel(f: Format, number: Int, audio: Boolean): String {
    val parts = ArrayList<String>()
    val lang = languageName(f.language)
    if (lang.isNotEmpty()) parts += lang
    f.label?.takeIf { it.isNotBlank() && !it.equals(lang, ignoreCase = true) }?.let { parts += it }
    if (audio) channelsName(f.channelCount).takeIf { it.isNotEmpty() }?.let { parts += it }
    codecName(f.sampleMimeType).takeIf { it.isNotEmpty() }?.let { parts += it }
    if (!audio && (f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) parts += "forced"
    return if (parts.isEmpty()) "Track $number" else (if (lang.isEmpty()) listOf("Track $number") + parts else parts).joinToString(" · ")
}

/** One sound or subtitle track to pick. */
data class TrackChoice(val label: String, val note: String?, val selected: Boolean, val enabled: Boolean, val pick: () -> Unit)

/** Sound tracks, subtitles (inside the file, or files from the chat) and how subtitles look. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackSheet(player: Player, onFindFiles: () -> Unit, onDismiss: () -> Unit) {
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    val subSize by Prefs.subSize.flow.collectAsState()
    val subBox by Prefs.subBox.flow.collectAsState()
    val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    val audio = ArrayList<TrackChoice>()
    audioGroups.forEach { g ->
        for (i in 0 until g.length) {
            val supported = g.isTrackSupported(i)
            audio += TrackChoice(
                trackLabel(g.getTrackFormat(i), audio.size + 1, audio = true),
                if (supported) null else "Can't play on this phone",
                g.isTrackSelected(i),
                supported,
            ) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                    .build()
            }
        }
    }
    val text = ArrayList<TrackChoice>()
    textGroups.forEach { g ->
        for (i in 0 until g.length) {
            val supported = g.isTrackSupported(i)
            text += TrackChoice(
                trackLabel(g.getTrackFormat(i), text.size + 1, audio = false),
                if (supported) null else "Can't be shown",
                g.isTrackSelected(i),
                supported,
            ) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                    .build()
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        TrackSheetBody(
            audio = audio,
            text = text,
            textOff = textGroups.none { it.isSelected },
            subSize = subSize,
            subBox = subBox,
            onTextOff = {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            },
            onFindFiles = onFindFiles,
            onSubSize = { Prefs.subSize.value = it },
            onSubBox = { Prefs.subBox.value = it },
        )
    }
}

/** The sheet's contents, from plain values (also drawn in tests). */
@Composable
fun TrackSheetBody(
    audio: List<TrackChoice>,
    text: List<TrackChoice>,
    textOff: Boolean,
    subSize: Int,
    subBox: Boolean,
    onTextOff: () -> Unit,
    onFindFiles: () -> Unit,
    onSubSize: (Int) -> Unit,
    onSubBox: (Boolean) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 12.dp),
    ) {
        SectionLabel("Sound")
        if (audio.isEmpty()) Hint("This video has no sound track.")
        audio.forEach { TrackPickRow(it.label, it.note, it.selected, it.enabled, it.pick) }
        SectionLabel("Subtitles")
        TrackPickRow("Off", null, selected = textOff, enabled = true, onClick = onTextOff)
        text.forEach { TrackPickRow(it.label, it.note, it.selected, it.enabled, it.pick) }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onFindFiles)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.primary)
            Text("  Subtitle files posted in this chat…", color = MaterialTheme.colorScheme.primary)
        }
        SectionLabel("How subtitles look")
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Small", "Normal", "Large", "Huge").forEachIndexed { i, s ->
                FilterChip(selected = subSize == i, onClick = { onSubSize(i) }, label = { Text(s) })
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { onSubBox(!subBox) }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Dark box behind the words")
                Text(
                    "Off draws an outline around the letters instead",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = subBox, onCheckedChange = onSubBox)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun TrackPickRow(label: String, note: String?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Always a click handler: without one the button shrinks and the rows stop lining up.
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}
