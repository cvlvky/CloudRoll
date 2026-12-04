package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.tg.ChatInfo
import com.cvlvky.cloudroll.tg.ChatKind
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.tg.TgSend
import kotlinx.coroutines.launch

/** The chats to send to: Saved Messages first, then chats and groups, then channels. */
fun sendTargets(chats: Collection<ChatInfo>, query: String): List<ChatInfo> {
    val q = query.trim().lowercase()
    return chats
        .filter { it.kind != ChatKind.SECRET }
        .filter { q.isEmpty() || Tg.chatTitle(it.id).lowercase().contains(q) }
        .sortedWith(
            compareBy<ChatInfo>(
                { if (Tg.isSavedMessages(it)) 0 else if (it.kind == ChatKind.CHANNEL) 2 else 1 },
                { if (it.order != 0L) 0 else 1 },
            ).thenByDescending { maxOf(it.order, it.archiveOrder) },
        )
}

/**
 * Picks a chat to send to. [copyOption] adds "Hide where it came from" (sends a copy instead of
 * forwarding, so it arrives without "Forwarded from").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatPickerSheet(title: String, copyOption: Boolean, onDismiss: () -> Unit, onPick: (chatId: Long, asCopy: Boolean) -> Unit) {
    val all by Tg.chats.collectAsState()
    var query by remember { mutableStateOf("") }
    var asCopy by remember { mutableStateOf(false) }
    val list = remember(all, query) { sendTargets(Tg.listedChats(), query) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        ChatPickerBody(title, list, query, { query = it }, copyOption, asCopy, { asCopy = it }) { onPick(it, asCopy) }
    }
}

/** The chat list to send to, from plain values (also drawn in tests). */
@Composable
fun ChatPickerBody(
    title: String,
    list: List<ChatInfo>,
    query: String,
    onQuery: (String) -> Unit,
    copyOption: Boolean,
    asCopy: Boolean,
    onAsCopy: (Boolean) -> Unit,
    titleOf: (ChatInfo) -> String = { Tg.chatTitle(it.id) },
    onPick: (Long) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text("Search chats") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (copyOption) {
            Row(
                Modifier.fillMaxWidth().clickable { onAsCopy(!asCopy) }.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Hide where it came from")
                    Text(
                        "Sends a copy, without \"Forwarded from\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = asCopy, onCheckedChange = onAsCopy)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            items(list, key = { it.id }) { c ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(c.id) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChatAvatar(c, 40.dp)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(titleOf(c), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val kind = when {
                            Tg.isSavedMessages(c) -> "Your own cloud"
                            c.kind == ChatKind.CHANNEL -> "Channel (only if you can post there)"
                            c.kind == ChatKind.GROUP -> "Group"
                            else -> null
                        }
                        if (kind != null) Text(kind, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/**
 * "Send to a chat" for photos and videos: forwards them without uploading again. [load] gives the
 * items when a chat is picked (selections are resolved only then).
 */
@Composable
fun SendSheet(count: Int, load: suspend () -> List<TgMedia>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    ChatPickerSheet(
        title = if (count == 1) "Send to a chat" else "Send $count to a chat",
        copyOption = true,
        onDismiss = onDismiss,
    ) { chatId, asCopy ->
        onDismiss()
        UiScope.launch {
            toast(ctx, "Sending…")
            val items = load()
            val r = TgSend.forward(items, chatId, asCopy)
            toast(
                ctx,
                when {
                    r.failed == 0 -> if (r.sent == 1) "Sent to ${Tg.chatTitle(chatId)}" else "Sent ${r.sent} to ${Tg.chatTitle(chatId)}"
                    r.sent == 0 -> r.error ?: "Couldn't send: the chat they came from doesn't allow forwarding"
                    else -> "Sent ${r.sent}; ${r.failed} couldn't be sent"
                },
            )
        }
    }
}
