package com.cvlvky.cloudroll.ui

import android.content.Intent
import android.media.audiofx.AudioEffect
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.player.AudioFx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** "60 Hz", "1 kHz" for a band's centre. */
fun hzLabel(hz: Int): String = if (hz >= 1000) "${if (hz % 1000 == 0) hz / 1000 else "%.1f".format(hz / 1000f)} kHz" else "$hz Hz"

/** The music player's sound: equalizer with the phone's presets, bass, loudness, and more. */
@Composable
fun EqualizerScreen() {
    val ctx = LocalContext.current
    val on by Prefs.eqOn.flow.collectAsState()
    val preset by Prefs.eqPreset.flow.collectAsState()
    val saved by Prefs.eqBands.flow.collectAsState()
    val bass by Prefs.bassBoost.flow.collectAsState()
    val loud by Prefs.loudness.flow.collectAsState()
    val skip by Prefs.skipSilence.flow.collectAsState()
    val fade by Prefs.fadePlay.flow.collectAsState()
    val even by Prefs.replayGain.flow.collectAsState()
    val layout by produceState<AudioFx.Layout?>(null) { value = withContext(Dispatchers.Default) { AudioFx.layout(ctx) } }
    val levels = remember { mutableStateListOf<Int>() }
    LaunchedEffect(layout, saved, preset) {
        val l = layout ?: return@LaunchedEffect
        val values = if (preset >= 0) AudioFx.presetLevels(preset) ?: AudioFx.levelsOf(saved, l.bands) else AudioFx.levelsOf(saved, l.bands)
        levels.clear()
        levels.addAll(values)
    }
    var systemPanel by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val i = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
        systemPanel = i.resolveActivity(ctx.packageManager) != null
    }
    EqualizerContent(
        layout = layout,
        on = on,
        preset = preset,
        levels = levels,
        bass = bass,
        loud = loud,
        skip = skip,
        fade = fade,
        even = even,
        systemPanel = systemPanel,
        onBack = { Nav.back() },
        onOn = { Prefs.eqOn.value = it },
        onPreset = { i ->
            Prefs.eqPreset.value = i
            AudioFx.apply()
        },
        onCustom = { AudioFx.saveLevels(levels.toList()) },
        onLevel = { i, v -> if (i < levels.size) levels[i] = v },
        onLevelsDone = { AudioFx.saveLevels(levels.toList()) },
        onBass = { Prefs.bassBoost.value = it },
        onLoud = { Prefs.loudness.value = it },
        onSkip = { Prefs.skipSilence.value = it },
        onFade = { Prefs.fadePlay.value = it },
        onEven = { Prefs.replayGain.value = it },
        onSystemPanel = {
            val i = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioFx.session)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, ctx.packageName)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            runCatching { ctx.startActivity(i) }.onFailure { toast(ctx, "The phone's sound settings didn't open") }
        },
    )
}

/** What the Sound screen shows, from plain values (also drawn in tests). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerContent(
    layout: AudioFx.Layout?,
    on: Boolean,
    preset: Int,
    levels: List<Int>,
    bass: Int,
    loud: Int,
    skip: Boolean,
    fade: Boolean,
    even: Boolean,
    systemPanel: Boolean,
    onBack: () -> Unit,
    onOn: (Boolean) -> Unit,
    onPreset: (Int) -> Unit,
    onCustom: () -> Unit,
    onLevel: (Int, Int) -> Unit,
    onLevelsDone: () -> Unit,
    onBass: (Int) -> Unit,
    onLoud: (Int) -> Unit,
    onSkip: (Boolean) -> Unit,
    onFade: (Boolean) -> Unit,
    onEven: (Boolean) -> Unit,
    onSystemPanel: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("Sound") },
            actions = { Switch(checked = on, onCheckedChange = onOn, modifier = Modifier.padding(end = 12.dp)) },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                if (on) "Equalizer, bass and loudness are on for music." else "Turn on to shape the music's sound. It changes only CloudRoll's music, not other apps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (layout == null) {
                Text(
                    "This phone doesn't offer an equalizer to apps.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                SectionLabel("Presets")
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = preset < 0, enabled = on, onClick = onCustom, label = { Text("Custom") })
                    layout.presets.forEachIndexed { i, name ->
                        FilterChip(selected = preset == i, enabled = on, onClick = { onPreset(i) }, label = { Text(name) })
                    }
                }
                SectionLabel("Bands")
                layout.centres.forEachIndexed { i, hz ->
                    val level = levels.getOrElse(i) { 0 }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(hzLabel(hz), Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = level.toFloat(),
                            onValueChange = { v -> onLevel(i, v.toInt()) },
                            onValueChangeFinished = onLevelsDone,
                            valueRange = layout.minLevel.toFloat()..layout.maxLevel.toFloat(),
                            enabled = on,
                            modifier = Modifier.weight(1f),
                        )
                        Text("${if (level > 0) "+" else ""}${level / 100} dB", Modifier.width(52.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            SectionLabel("Bass boost")
            Slider(
                value = bass.toFloat(),
                onValueChange = { onBass(it.toInt()) },
                valueRange = 0f..1000f,
                enabled = on,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            SectionLabel("Extra loudness")
            Slider(
                value = loud.toFloat(),
                onValueChange = { onLoud(it.toInt()) },
                valueRange = 0f..1000f,
                enabled = on,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                "For quiet recordings. Very high settings can make loud songs distort.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            SectionLabel("Playing")
            SwitchRow(Icons.Filled.GraphicEq, "Skip silence", "Jumps over quiet parts, handy for voice messages and talks", skip, onSkip)
            SwitchRow(Icons.Filled.GraphicEq, "Fade when playing and pausing", "Music comes in and goes out gently instead of cutting", fade, onFade)
            SwitchRow(Icons.Filled.VolumeUp, "Even out the volume", "Loud songs come down to match quiet ones, using the level the song's own file asks for", even, onEven)
            if (systemPanel) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onSystemPanel, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Icon(Icons.Filled.SurroundSound, null)
                    Text("  The phone's own sound effects")
                }
                Text(
                    "Dolby Atmos and other effects on your phone, for CloudRoll's music.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
    }
}
