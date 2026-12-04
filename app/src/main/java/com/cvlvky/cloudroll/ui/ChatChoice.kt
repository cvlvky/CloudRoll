package com.cvlvky.cloudroll.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.data.Pref
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.KindCounts
import com.cvlvky.cloudroll.tg.MediaFilter
import com.cvlvky.cloudroll.tg.MultiChatLoader
import com.cvlvky.cloudroll.tg.Repo
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia

/** The ticked chats of a choice (Music's, Video songs') as ids, leaving out chats hidden since. */
@Composable
fun rememberChosen(pref: Pref<Set<String>>): Set<Long> {
    val raw by pref.flow.collectAsState()
    val hiddenRaw by Prefs.hiddenChats.flow.collectAsState()
    return remember(raw, hiddenRaw) {
        val hidden = hiddenRaw.mapNotNull { it.toLongOrNull() }.toSet()
        raw.mapNotNull { it.toLongOrNull() }.filterTo(HashSet()) { it !in hidden }
    }
}

/** A sheet to tick chats, with how many songs or videos each one has. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KindChooserSheet(pref: Pref<Set<String>>, counts: KindCounts, words: ChooserWords, onDismiss: () -> Unit) {
    val chats by Tg.chats.collectAsState()
    val hiddenRaw by Prefs.hiddenChats.flow.collectAsState()
    val hidden = remember(hiddenRaw) { hiddenRaw.mapNotNull { it.toLongOrNull() }.toSet() }
    val chosen = rememberChosen(pref)
    val known by counts.counts.collectAsState()
    LaunchedEffect(Unit) { Tg.loadArchivedChats() }
    val picks = remember(chats, known, hidden) { kindPicks(Tg.listedChats(), Tg.me.value?.id, known, hidden, Tg::chatTitle) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ChatChooserContent(
            chats = picks,
            chosen = chosen,
            onToggle = { id ->
                val now = pref.value.toMutableSet()
                if (!now.remove(id.toString())) now.add(id.toString())
                pref.value = now
            },
            onShowAll = { pref.value = emptySet() },
            onDone = onDismiss,
            onVisible = { ids -> counts.want(ids, first = true) },
            words = words,
        )
    }
}

/** The chip that opens a chats chooser, on Music and Video songs. */
@Composable
fun ChatsChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp)) },
        leadingIcon = { Icon(Icons.Filled.Groups, null, Modifier.size(18.dp)) },
        trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) },
    )
}

/** What a chip that opens a chooser says: "All chats", the one chat's name, or "3 chats". */
fun chosenLabel(chosen: Set<Long>, none: String): String = when (chosen.size) {
    0 -> none
    1 -> Tg.chatTitle(chosen.first())
    else -> "${chosen.size} chats"
}

/** Feeds that read only some chats, merged newest first, kept for the session like the others. */
object ChatFeeds {
    private val feeds = HashMap<String, Feed>()

    fun of(chats: Set<Long>, filters: List<MediaFilter>, query: String, keep: (TgMedia) -> Boolean = { true }): Feed {
        val ids = chats.sorted()
        val key = ids.joinToString(",") + "|" + filters.joinToString(",") + "|" + query
        return feeds.getOrPut(key) {
            val loader = MultiChatLoader(ids, filters, keep) { chat, filter, cursor -> Repo.searchChat(chat, filter, query, cursor) }
            Feed { cursor -> loader.page(cursor) }
        }
    }

    fun clear() = feeds.clear()
}
