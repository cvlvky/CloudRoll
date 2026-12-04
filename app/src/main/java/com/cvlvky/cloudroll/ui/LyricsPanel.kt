package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.music.LyricSource

/**
 * The words of the song, in the player: the line being sung is lit up and kept in the middle of the
 * panel as the song goes on. When the words carry no timings they scroll by hand instead.
 */
@Composable
fun LyricsPanel(state: LyricSource.State, positionMs: Long, modifier: Modifier = Modifier) {
    val lyrics = state.lyrics
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            state.loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.padding(8.dp))
                Text(
                    "Looking for the words…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            lyrics == null || lyrics.isEmpty -> Text(
                state.note.ifBlank { "No lyrics for this song" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )

            else -> {
                val current = if (lyrics.synced) lyrics.lineAt(positionMs) else -1
                val listState = rememberLazyListState()
                // Keep the line being sung a little above the middle, so the next one shows.
                LaunchedEffect(current, lyrics) {
                    if (current >= 0) listState.animateScrollToItem((current - 2).coerceAtLeast(0))
                }
                Column(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(lyrics.lines) { i, line ->
                            val singing = lyrics.synced && i == current
                            Text(
                                line.text,
                                style = if (singing) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                                fontWeight = if (singing) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (singing) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            )
                        }
                    }
                    Text(
                        when (state.from) {
                            "lrclib" -> "Words from LRCLIB"
                            "file" -> "Words from the song's own file"
                            else -> ""
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
    }
}
