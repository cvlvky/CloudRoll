package com.cvlvky.cloudroll.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One saved setting, readable as a flow so screens redraw when it changes. */
class Pref<T>(
    private val sp: () -> SharedPreferences,
    private val key: String,
    private val default: T,
    private val read: SharedPreferences.(String, T) -> T,
    private val write: SharedPreferences.Editor.(String, T) -> Unit,
) {
    private val state by lazy { MutableStateFlow(sp().read(key, default)) }
    val flow: StateFlow<T> get() = state
    var value: T
        get() = state.value
        set(v) {
            state.value = v
            sp().edit().apply { write(key, v) }.apply()
        }
}

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.applicationContext.getSharedPreferences("cloudroll", Context.MODE_PRIVATE)
    }

    private fun bool(key: String, d: Boolean) = Pref({ sp }, key, d, { k, v -> getBoolean(k, v) }, { k, v -> putBoolean(k, v) })
    private fun int(key: String, d: Int) = Pref({ sp }, key, d, { k, v -> getInt(k, v) }, { k, v -> putInt(k, v) })
    private fun long(key: String, d: Long) = Pref({ sp }, key, d, { k, v -> getLong(k, v) }, { k, v -> putLong(k, v) })
    private fun str(key: String, d: String) = Pref({ sp }, key, d, { k, v -> getString(k, v) ?: v }, { k, v -> putString(k, v) })
    private fun strings(key: String) = Pref<Set<String>>(
        { sp }, key, emptySet(),
        { k, v -> getStringSet(k, v)?.toSet() ?: v },
        { k, v -> putStringSet(k, v) },
    )

    // Telegram API keys from my.telegram.org. They stay on this phone only.
    val apiId = int("api_id", 0)
    val apiHash = str("api_hash", "")

    data class ApiKeys(val id: Int, val hash: String)

    fun apiKeys(): ApiKeys? {
        val id = apiId.value
        val hash = apiHash.value
        return if (id > 0 && hash.length >= 16) ApiKeys(id, hash) else null
    }

    // Appearance: 0 follows the phone, 1 light, 2 dark.
    val theme = int("theme", 0)
    val dynamicColor = bool("dynamic_color", true)
    /** True black surfaces behind the content, for OLED screens. */
    val amoled = bool("amoled_black", true)
    /** Which accent colour the theme uses; see [com.cvlvky.cloudroll.ui.Accents]. */
    val accent = int("accent_color", 0)

    // Privacy
    val appLock = bool("app_lock", false)
    val hiddenChats = strings("hidden_chats")
    val favourites = strings("favourites")

    // Storage: how much TDLib may keep as cache, in GB.
    val cacheLimitGb = int("cache_limit_gb", 2)

    // Backup
    val backupEnabled = bool("backup_enabled", false)
    val backupFolders = strings("backup_folders")
    val backupVideos = bool("backup_videos", true)
    val backupWifiOnly = bool("backup_wifi_only", true)
    val backupChargingOnly = bool("backup_charging_only", false)
    val backupChatId = long("backup_chat_id", 0L)
    val backupLastRun = long("backup_last_run", 0L)

    // Small one-time markers
    val askedNotifications = bool("asked_notifications", false)

    // Movies (TMDB and OMDb keys are free; the same keys as ReelPulse work here)
    val tmdbKey = str("tmdb_key", "")
    val omdbKey = str("omdb_key", "")
    val movieLangs = strings("movie_langs")
    val movieRegion = str("movie_region", "IN")
    val findMovies = bool("find_movies", true)

    // Gallery and viewer
    val gridColumns = int("grid_columns", 4)

    // Gallery
    val gallerySort = int("gallery_sort", 0)
    val galleryGroup = int("gallery_group", 0)
    val galleryOriginals = bool("gallery_originals", true)
    val chatBadges = bool("chat_badges", false)
    /** Chats the gallery shows; empty means every chat. */
    val galleryChats = strings("gallery_chats")
    val albumSort = int("album_sort", 0)
    val indexEverything = bool("index_everything", false)
    /** The gallery index has walked again since archived chats were added to it. */
    val indexWalkedArchive = bool("index_walked_archive", false)
    /** The Telegram user the gallery index was built for; 0 before the first build. */
    val indexOwner = long("index_owner", 0L)
    val starred = strings("starred")

    /** People: faces in your photos are found and grouped, on this phone. */
    val faceGroups = bool("face_groups", false)
    /** People may download photos on mobile data too (normally Wi-Fi only). */
    val faceMobile = bool("face_mobile", false)
    /** People looks at channels' photos too (normally chats, groups and Saved Messages). */
    val faceChannels = bool("face_channels", false)

    /** Music shows songs from these chats only (empty: every chat). */
    val musicChats = strings("music_chats")
    /** Video songs shows videos from these chats. */
    val videoSongChats = strings("video_song_chats")
    val videoSongSort = int("video_song_sort", 0)

    // Saved tab
    val savedSort = int("saved_sort", 0)
    val savedGrid = bool("saved_grid", false)
    /** Keeps the Saved tab's folders as a small file in Saved Messages, to restore them on a new phone. */
    val savedBackup = bool("saved_backup", true)
    /** Downloads from links wait for Wi-Fi. */
    val downloadWifiOnly = bool("download_wifi_only", false)
    /** Split files (name.001, name.002…) are joined into one file when downloaded together. */
    val joinParts = bool("join_parts", true)

    val resumeVideos = bool("resume_videos", true)
    val pip = bool("pip", true)

    /** The movie languages chosen, Malayalam, Tamil and English when none were chosen. */
    fun langs(): List<String> = movieLangs.value.toList().ifEmpty { listOf("ml", "ta", "en") }

    fun isStarred(key: String) = starred.value.contains(key)

    fun toggleStarred(key: String) {
        val s = starred.value.toMutableSet()
        if (!s.remove(key)) s.add(key)
        starred.value = s
    }

    fun setStarred(keys: Collection<String>, on: Boolean) {
        val s = starred.value.toMutableSet()
        if (on) s.addAll(keys) else s.removeAll(keys.toSet())
        starred.value = s
    }

    fun isHidden(chatId: Long) = hiddenChats.value.contains(chatId.toString())

    fun toggleHidden(chatId: Long) {
        val s = hiddenChats.value.toMutableSet()
        if (!s.remove(chatId.toString())) s.add(chatId.toString())
        hiddenChats.value = s
    }

    fun isFavourite(key: String) = favourites.value.contains(key)

    fun toggleFavourite(key: String) {
        val s = favourites.value.toMutableSet()
        if (!s.remove(key)) s.add(key)
        favourites.value = s
    }

    // Music player
    /** Playback speed as a percentage (50 to 250). */
    val musicSpeedPct = int("music_speed_pct", 100)
    /** Seconds of fade between tracks; 0 turns it off. */
    val crossfadeSec = int("music_crossfade_sec", 0)
    /** The equalizer, bass and loudness settings, as JSON. */
    val fxState = str("fx_state", "")
    /** Presets the listener saved, as JSON. */
    val fxPresets = str("fx_presets", "")

    // Video player. Aspect and speed are remembered so the next video opens the same way.
    val videoAspect = int("video_aspect", 0)
    /** Playback speed as a percentage (25 to 300). */
    val videoSpeedPct = int("video_speed_pct", 100)
    /** Seconds one double-tap, and one press of the seek buttons, moves. */
    val seekStepSec = int("seek_step_sec", 10)
    /** 0 slow, 1 normal, 2 fast: how much of the film a full-width swipe covers. */
    val gestureSensitivity = int("gesture_sensitivity", 1)
    /** Subtitle delay in milliseconds: positive makes the text appear later. */
    val subDelayMs = int("sub_delay_ms", 0)
    /** Subtitle text size, colour, background and height, as percentages of the defaults. */
    val subSizePct = int("sub_size_pct", 100)
    val subColor = int("sub_color", 0)
    val subBgPct = int("sub_bg_pct", 55)
    val subPosPct = int("sub_pos_pct", 8)
    /** The audio and subtitle languages last chosen; empty means let the file decide. */
    val audioLang = str("audio_lang", "")
    val textLang = str("text_lang", "")
    /** Subtitle files picked from a chat, one per video: "chat:msg|chatId|msgId|mime|name". */
    val subtitleFiles = strings("subtitle_files")

    /** What belongs to the signed-in account only, cleared when signing out. */
    fun clearAccountData() {
        backupChatId.value = 0L
        backupLastRun.value = 0L
        favourites.value = emptySet()
        hiddenChats.value = emptySet()
        starred.value = emptySet()
        galleryChats.value = emptySet()
        musicChats.value = emptySet()
        videoSongChats.value = emptySet()
    }
}
