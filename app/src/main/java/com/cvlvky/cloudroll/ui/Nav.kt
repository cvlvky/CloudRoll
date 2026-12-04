package com.cvlvky.cloudroll.ui

import androidx.compose.runtime.mutableStateListOf
import com.cvlvky.cloudroll.tg.MediaFilter
import com.cvlvky.cloudroll.tg.TgMedia
import java.util.concurrent.atomic.AtomicInteger

/** The screens above the home tabs. */
sealed interface Screen {
    val key: String

    data class ChatMedia(val chatId: Long, val start: MediaFilter = MediaFilter.PHOTOS) : Screen {
        override val key get() = "chat:$chatId"
    }

    data class Viewer(val listId: Int, val index: Int) : Screen {
        override val key get() = "viewer:$listId:$index"
    }

    data object Player : Screen {
        override val key get() = "player"
    }

    data object Hidden : Screen {
        override val key get() = "hidden"
    }

    data object Settings : Screen {
        override val key get() = "settings"
    }

    /** A film's page. [title] and [year] are only hints shown while TMDB answers. */
    data class Movie(val id: Int, val title: String = "", val year: Int = 0) : Screen {
        override val key get() = "movie:$id"
    }

    /** One chat's photos and videos as an album. */
    data class Album(val chatId: Long) : Screen {
        override val key get() = "album:$chatId"
    }

    /** Telegram's own search over photos and videos. */
    data class MediaSearch(val query: String) : Screen {
        override val key get() = "mediasearch:$query"
    }

    /** Download from pasted Telegram links. */
    data object Downloads : Screen {
        override val key get() = "downloads"
    }

    /** Phone photo backup, opened from Saved or Settings. */
    data object Backup : Screen {
        override val key get() = "backup"
    }

    /** A film or series from the Movies library: its copies or episodes in your chats. */
    data class Film(val filmKey: String, val show: Boolean = false) : Screen {
        override val key get() = (if (show) "show:" else "film:") + filmKey
    }

    /** People: one person's photos. */
    data class Person(val id: Long) : Screen {
        override val key get() = "person:$id"
    }

    /** Telegram videos matching some text (series, or a film TMDB does not know). */
    data class TgSearch(val query: String) : Screen {
        override val key get() = "tgsearch:$query"
    }

    /** Quick edit of one photo. */
    data class Edit(val chatId: Long, val msgId: Long) : Screen {
        override val key get() = "edit:$chatId:$msgId"
    }

    /** The music player's equalizer and sound settings. */
    data object Equalizer : Screen {
        override val key get() = "equalizer"
    }

    /** The songs coming up in the music player. */
    data object Queue : Screen {
        override val key get() = "queue"
    }

    /** One of your playlists. */
    data class Playlist(val id: Long) : Screen {
        override val key get() = "playlist:$id"
    }

    /** An artist's or an album's songs ([kind] is "artist" or "album"). */
    data class SongGroup(val kind: String, val name: String) : Screen {
        override val key get() = "songs:$kind:$name"
    }
}

/** A screen asked for from outside (a cloudroll:// link from ReelPulse), opened once signed in. */
object DeepLinks {
    val pending = androidx.compose.runtime.mutableStateOf<Screen?>(null)

    /** A photo to open from the home-screen widget, as (chat, message). */
    val photo = androidx.compose.runtime.mutableStateOf<Pair<Long, Long>?>(null)

    /** cloudroll://photo?chat=1&msg=2 (the widget): the photo opens in the viewer. */
    fun parsePhoto(uri: android.net.Uri?): Pair<Long, Long>? {
        if (uri == null || uri.scheme != "cloudroll" || uri.host != "photo") return null
        val chat = uri.getQueryParameter("chat")?.toLongOrNull() ?: return null
        val msg = uri.getQueryParameter("msg")?.toLongOrNull() ?: return null
        return chat to msg
    }

    /** cloudroll://movie?tmdb=123&kind=movie&title=Leo&year=2023 */
    fun parse(uri: android.net.Uri?): Screen? {
        if (uri == null || uri.scheme != "cloudroll" || uri.host == "photo" || uri.host == "gallery") return null
        val title = uri.getQueryParameter("title").orEmpty()
        val year = uri.getQueryParameter("year")?.toIntOrNull() ?: 0
        val id = uri.getQueryParameter("tmdb")?.toIntOrNull()
        val kind = uri.getQueryParameter("kind") ?: "movie"
        return when {
            id != null && kind == "movie" -> Screen.Movie(id, title, year)
            title.isNotBlank() -> Screen.TgSearch(title)
            else -> null
        }
    }
}

/** A plain back stack: the home tabs are always at the bottom. */
object Nav {
    val stack = mutableStateListOf<Screen>()

    fun go(s: Screen) {
        stack.add(s)
    }

    fun back(): Boolean {
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun clear() = stack.clear()
}

/** Lists handed to the viewer, so it can swipe through the same items the screen showed. */
object ViewerLists {
    private val next = AtomicInteger(1)
    private val lists = HashMap<Int, List<TgMedia>>()
    private val playAll = HashSet<Int>()

    fun put(list: List<TgMedia>, playsAll: Boolean = false): Int {
        val id = next.getAndIncrement()
        lists[id] = list
        if (playsAll) playAll += id
        if (lists.size > 20) {
            lists.keys.sorted().take(lists.size - 20).forEach {
                lists.remove(it)
                playAll.remove(it)
            }
        }
        return id
    }

    fun get(id: Int): List<TgMedia> = lists[id].orEmpty()

    /** True when a video that ends moves on to the next one (Video songs). */
    fun playsAll(id: Int): Boolean = id in playAll
}

fun openViewer(list: List<TgMedia>, index: Int, playAll: Boolean = false) {
    val viewable = list.filter { it.isImage || it.isVideo }
    val item = list.getOrNull(index) ?: return
    val at = viewable.indexOfFirst { it.key == item.key }
    if (at < 0) return
    Nav.go(Screen.Viewer(ViewerLists.put(viewable, playAll), at))
}
