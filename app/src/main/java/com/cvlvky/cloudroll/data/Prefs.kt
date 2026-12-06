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

    /** True black for the dark theme: an OLED panel switches those pixels off. */
    val amoled = bool("amoled", true)

    /** Which accent the app draws with; see ui/Theme.kt. */
    val accent = int("accent", 0)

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

    // Video player
    /** Sound language a film starts in when it has several ("" = the film's own first choice). */
    val audioLang = str("audio_lang", "")
    /** Subtitle language turned on by itself ("" = only subtitles the file says to show). */
    val subLang = str("sub_lang", "")
    /** Subtitle size: 0 small, 1 normal, 2 large, 3 extra large. */
    val subSize = int("sub_size", 1)
    /** A dark box behind subtitles, for reading over bright scenes. */
    val subBox = bool("sub_box", true)
    /** Swipes and taps on the video: brightness, volume, seeking, 2× while held, pinch to fill. */
    val videoGestures = bool("video_gestures", true)
    /** How fast videos play, in percent (100 = normal speed), as picked in the player. */
    val videoSpeed = int("video_speed", 100)
    /** Seconds a double tap skips. */
    val seekStep = int("seek_step", 10)

    /** Subtitle delay in milliseconds: positive makes the text appear later than the voices. */
    val subDelay = int("sub_delay", 0)

    /** Subtitle text colour, as ARGB. */
    val subColor = int("sub_color", 0xFFFFFFFF.toInt())

    /** How dark the box behind subtitles is, in per cent; 0 turns the box off. */
    val subBg = int("sub_bg", 60)

    /** How high subtitles sit: 0 low, 1 where Media3 puts them, 2 high. */
    val subPos = int("sub_pos", 1)

    /** How far one swipe moves brightness, volume and the seek bar: 0 slow, 1 normal, 2 fast. */
    val gestureSensitivity = int("gesture_sensitivity", 1)
    /** Films turn the screen sideways by themselves. */
    val autoRotate = bool("auto_rotate", true)
    /** A video's sound keeps playing when the screen turns off or you leave the app. */
    val backgroundAudio = bool("background_audio", false)

    // Music player
    val skipSilence = bool("skip_silence", false)
    /** Evens out the volume: songs whose file asks for a quieter level play quieter. */
    val replayGain = bool("replay_gain", true)
    /** Play and pause fade in and out instead of cutting. */
    val fadePlay = bool("fade_play", true)
    val eqOn = bool("eq_on", false)
    /** The equalizer's level for each band, in millibels, comma separated ("" = flat). */
    val eqBands = str("eq_bands", "")
    /** Index of the phone's equalizer preset picked, or -1 for your own settings. */
    val eqPreset = int("eq_preset", -1)
    /** Bass boost strength, 0 to 1000. */
    val bassBoost = int("bass_boost", 0)
    /** Extra loudness, in millibels (0 to 1000). */
    val loudness = int("loudness", 0)

    // Photos
    /** Search inside photos: words and things in your photos, read on this phone. */
    val photoSearch = bool("photo_search", false)
    /** A photo sent or forwarded to several chats shows once in Gallery. */
    val showOnce = bool("show_once", false)

    // Updates
    /** Keeps a copy of each update in a private Telegram channel, used when GitHub can't be reached. */
    val updateMirror = bool("update_mirror", true)
    val updateChatId = long("update_chat_id", 0L)
    /** The build already copied to that channel. */
    val updateMirrored = int("update_mirrored", 0)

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
        updateChatId.value = 0L
        updateMirrored.value = 0
    }
}
