package com.cvlvky.cloudroll.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.saved.SavedWords
import com.cvlvky.cloudroll.transfer.LinkDownloads
import com.cvlvky.cloudroll.transfer.SaveEngine
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.launch

/** What the links turned out to hold, for the card before downloading. */
data class FoundSummary(
    val files: Int,
    val joined: List<Pair<String, Int>>,
    val bytes: Long,
    val withoutFile: Int,
    val problems: List<String>,
    val blocked: Int = 0,
)

fun summaryOf(f: LinkDownloads.Found) = FoundSummary(f.files, f.joined.map { it.key to it.value.size }, f.bytes, f.withoutFile, f.problems, f.blocked)

/** Download from links: paste message links (or a first and last link), check what they hold, download. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var range by rememberSaveable { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<LinkDownloads.Found?>(null) }
    val save by SaveEngine.state.collectAsState()
    val results by SaveEngine.results.collectAsState()
    val wifiOnly by Prefs.downloadWifiOnly.flow.collectAsState()
    val join by Prefs.joinParts.flow.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { Nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            title = { Text("Download from links") },
        )
        DownloadsContent(
            text = text,
            onText = {
                text = it
                found = null
            },
            range = range,
            onRange = {
                range = it
                found = null
            },
            onPaste = {
                val clip = runCatching {
                    ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
                }.getOrNull().orEmpty()
                if (clip.isBlank()) toast(ctx, "Nothing to paste") else text = (if (text.isBlank()) clip else text.trimEnd() + "\n" + clip)
                found = null
            },
            finding = finding,
            progress = progress,
            onFind = {
                finding = true
                found = null
                scope.launch {
                    try {
                        found = LinkDownloads.resolve(text, range) { progress = it }
                    } finally {
                        finding = false
                        progress = ""
                    }
                }
            },
            found = found?.let { summaryOf(it) },
            onDownload = {
                found?.let {
                    LinkDownloads.start(ctx, it)
                    toast(ctx, "Downloading ${SavedWords.count(it.files, "file", "files")}")
                }
                found = null
                text = ""
            },
            wifiOnly = wifiOnly,
            onWifiOnly = { Prefs.downloadWifiOnly.value = it },
            join = join,
            onJoin = {
                Prefs.joinParts.value = it
                found = null
            },
            save = save,
            onStop = { SaveEngine.cancel() },
            results = results,
            onOpen = { r -> r.uri?.let { openContent(ctx, it, r.mime) } },
            onClearResults = { SaveEngine.clearResults() },
        )
    }
}

/** Opens a file saved on the phone (a content:// address) in another app. */
fun openContent(ctx: Context, uri: String, mime: String) {
    try {
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(uri), mime.ifBlank { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(Intent.createChooser(i, "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        toast(ctx, "No app can open this file")
    }
}

@Composable
fun DownloadsContent(
    text: String,
    onText: (String) -> Unit,
    range: Boolean,
    onRange: (Boolean) -> Unit,
    onPaste: () -> Unit,
    finding: Boolean,
    progress: String,
    onFind: () -> Unit,
    found: FoundSummary?,
    onDownload: () -> Unit,
    wifiOnly: Boolean,
    onWifiOnly: (Boolean) -> Unit,
    join: Boolean,
    onJoin: (Boolean) -> Unit,
    save: SaveEngine.State,
    onStop: () -> Unit,
    results: List<SaveEngine.Result>,
    onOpen: (SaveEngine.Result) -> Unit,
    onClearResults: () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "mode") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !range, onClick = { onRange(false) }, label = { Text("Links") })
                FilterChip(selected = range, onClick = { onRange(true) }, label = { Text("Range: first to last") })
            }
        }
        item(key = "input") {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = onText,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    placeholder = {
                        Text(
                            if (range) {
                                "Paste the link of the first message, then the link of the last one. Every file between them is downloaded."
                            } else {
                                "Paste message links, one per line. In Telegram, press and hold a message and choose Copy Link."
                            },
                        )
                    },
                    leadingIcon = { Icon(Icons.Filled.Link, null) },
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onPaste) {
                        Icon(Icons.Filled.ContentPaste, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Paste")
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onFind, enabled = text.isNotBlank() && !finding) {
                        Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (finding) "Checking…" else "Check links")
                    }
                }
                if (finding) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp))
                    if (progress.isNotBlank()) {
                        Text(progress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        if (found != null) {
            item(key = "found") {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            if (found.files == 0) "No files found" else "${SavedWords.count(found.files, "file", "files")} · ${Fmt.size(found.bytes)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        for ((name, parts) in found.joined) {
                            Text("$name — joined from $parts parts", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        }
                        if (found.withoutFile > 0) {
                            Text(
                                "${SavedWords.count(found.withoutFile, "message has", "messages have")} no file and will be skipped.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        if (found.blocked > 0) {
                            Text(
                                "${SavedWords.count(found.blocked, "file is", "files are")} in a chat that doesn't allow saving, so ${if (found.blocked == 1) "it" else "they"} can't be downloaded.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        for (p in found.problems) {
                            Text(p, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
                        }
                        if (found.files > 0) {
                            Button(onClick = onDownload, modifier = Modifier.padding(top = 12.dp)) {
                                Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download to phone")
                            }
                            Text(
                                "Files go to Pictures, Movies, Music or Download, in a CloudRoll folder named after the chat.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        item(key = "settings") {
            Column {
                SwitchLine(Icons.Filled.Wifi, "Only on Wi-Fi", "Downloads wait for Wi-Fi so they don't use mobile data", wifiOnly, onWifiOnly)
                SwitchLine(Icons.Filled.Info, "Join split files", "Film.mkv.001, .002… found together become one Film.mkv", join, onJoin)
            }
        }
        if (save.running) {
            item(key = "now") {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Downloading ${minOf(save.done + 1, save.total)} of ${save.total}",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(save.currentName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = onStop) { Text("Stop") }
                        }
                        LinearProgressIndicator(progress = { save.currentPct / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }
        }
        if (results.isNotEmpty()) {
            item(key = "results-head") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Finished", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearResults) { Text("Clear") }
                }
            }
            items(results, key = { "r${it.id}" }) { r -> ResultRow(r, onOpen) }
        }
    }
}

@Composable
private fun SwitchLine(icon: ImageVector, title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = onChange)
    }
}

@Composable
private fun ResultRow(r: SaveEngine.Result, onOpen: (SaveEngine.Result) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val (icon, tint) = when (r.outcome) {
            1 -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.primary
            0 -> Icons.Filled.RemoveCircleOutline to MaterialTheme.colorScheme.onSurfaceVariant
            else -> Icons.Filled.ErrorOutline to MaterialTheme.colorScheme.error
        }
        Icon(icon, null, tint = tint)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(r.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = when (r.outcome) {
                1 -> r.note.ifBlank { "Saved" }
                0 -> r.note.ifBlank { "Skipped" }
                else -> r.note.ifBlank { "Failed" }
            }
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (r.uri != null) TextButton(onClick = { onOpen(r) }) { Text("Open") }
    }
}
