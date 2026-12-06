package com.cvlvky.cloudroll.ui

import androidx.biometric.BiometricManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cvlvky.cloudroll.BuildConfig
import com.cvlvky.cloudroll.data.Db
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.transfer.SaveEngine
import com.cvlvky.cloudroll.update.Updater
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val me by Tg.me.collectAsState()
    val theme by Prefs.theme.flow.collectAsState()
    val dynamic by Prefs.dynamicColor.flow.collectAsState()
    val amoled by Prefs.amoled.flow.collectAsState()
    val accentIndex by Prefs.accent.flow.collectAsState()
    val accentNames = listOf("Azure", "Violet", "Emerald", "Amber", "Rose")
    val lock by Prefs.appLock.flow.collectAsState()
    val hidden by Prefs.hiddenChats.flow.collectAsState()
    val limit by Prefs.cacheLimitGb.flow.collectAsState()
    val saving by SaveEngine.state.collectAsState()
    var cache by remember { mutableLongStateOf(-1L) }
    var themeDialog by remember { mutableStateOf(false) }
    var accentDialog by remember { mutableStateOf(false) }
    var limitDialog by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var keyDialog by remember { mutableStateOf<String?>(null) }
    var langDialog by remember { mutableStateOf(false) }
    var regionDialog by remember { mutableStateOf(false) }
    var gridDialog by remember { mutableStateOf(false) }
    val tmdbKey by Prefs.tmdbKey.flow.collectAsState()
    val omdbKey by Prefs.omdbKey.flow.collectAsState()
    val langsSet by Prefs.movieLangs.flow.collectAsState()
    val region by Prefs.movieRegion.flow.collectAsState()
    val findMovies by Prefs.findMovies.flow.collectAsState()
    val resume by Prefs.resumeVideos.flow.collectAsState()
    val pip by Prefs.pip.flow.collectAsState()
    val grid by Prefs.gridColumns.flow.collectAsState()
    val indexStatus by com.cvlvky.cloudroll.gallery.IndexSync.status.collectAsState()
    val indexAll by Prefs.indexEverything.flow.collectAsState()
    val originals by Prefs.galleryOriginals.flow.collectAsState()
    val chatBadges by Prefs.chatBadges.flow.collectAsState()
    val galleryChats by Prefs.galleryChats.flow.collectAsState()
    var confirmRebuild by remember { mutableStateOf(false) }
    val savedBackup by Prefs.savedBackup.flow.collectAsState()
    val downloadWifi by Prefs.downloadWifiOnly.flow.collectAsState()
    val joinParts by Prefs.joinParts.flow.collectAsState()
    val backupOn by Prefs.backupEnabled.flow.collectAsState()
    val faceGroups by Prefs.faceGroups.flow.collectAsState()
    val faceMobile by Prefs.faceMobile.flow.collectAsState()
    val faceChannels by Prefs.faceChannels.flow.collectAsState()
    var confirmFaces by remember { mutableStateOf(false) }
    val audioLang by Prefs.audioLang.flow.collectAsState()
    val subLang by Prefs.subLang.flow.collectAsState()
    val subSize by Prefs.subSize.flow.collectAsState()
    val gestures by Prefs.videoGestures.flow.collectAsState()
    val seekStep by Prefs.seekStep.flow.collectAsState()
    val autoRotate by Prefs.autoRotate.flow.collectAsState()
    val backgroundAudio by Prefs.backgroundAudio.flow.collectAsState()
    val skipSilence by Prefs.skipSilence.flow.collectAsState()
    val fadePlay by Prefs.fadePlay.flow.collectAsState()
    val photoSearch by Prefs.photoSearch.flow.collectAsState()
    val photoText by com.cvlvky.cloudroll.photos.PhotoText.state.collectAsState()
    val showOnce by Prefs.showOnce.flow.collectAsState()
    val updateMirror by Prefs.updateMirror.flow.collectAsState()
    var audioDialog by remember { mutableStateOf(false) }
    var subDialog by remember { mutableStateOf(false) }
    var subSizeDialog by remember { mutableStateOf(false) }
    var stepDialog by remember { mutableStateOf(false) }
    var confirmPhotoText by remember { mutableStateOf(false) }
    val ffmpeg = remember { com.cvlvky.cloudroll.player.Players.ffmpegReady() }
    LaunchedEffect(Unit) { cache = Tg.cacheSize() }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = { androidx.compose.material3.IconButton(onClick = { Nav.back() }) { androidx.compose.material3.Icon(Icons.Filled.ArrowBack, "Back") } },
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionLabel("Account")
            val name = listOfNotNull(me?.firstName, me?.lastName).joinToString(" ").trim().ifBlank { "Telegram account" }
            ActionRow(Icons.Filled.AccountCircle, name, me?.phoneNumber?.let { "+$it" } ?: "Signed in") {}
            ActionRow(Icons.Filled.Logout, "Sign out", "Signs CloudRoll out of Telegram on this phone") { confirmLogout = true }

            SectionLabel("Appearance")
            ActionRow(Icons.Filled.Brightness6, "Theme", listOf("Same as the phone", "Light", "Dark")[theme.coerceIn(0, 2)]) { themeDialog = true }
            SwitchRow(Icons.Filled.Palette, "Colours from the wallpaper", "Use Android's colours from your wallpaper (Android 12 and newer)", dynamic) {
                Prefs.dynamicColor.value = it
            }
            SwitchRow(Icons.Filled.Brightness6, "True black", "Pure black in the dark theme, so an OLED screen switches those pixels off", amoled) {
                Prefs.amoled.value = it
            }
            ActionRow(Icons.Filled.Brightness6, "Accent colour", accentNames[accentIndex.coerceIn(0, accentNames.lastIndex)]) { accentDialog = true }

            SectionLabel("Movies")
            ActionRow(
                Icons.Filled.Movie,
                "TMDB key",
                when {
                    tmdbKey.isNotBlank() -> "Set. Posters, new releases and OTT come from TMDB"
                    BuildConfig.TMDB_KEY.isNotBlank() -> "Using the key built into this app"
                    else -> "Not set. Use the same free key as ReelPulse"
                },
            ) { keyDialog = "tmdb" }
            ActionRow(
                Icons.Filled.Star,
                "OMDb key (optional)",
                if (omdbKey.isNotBlank() || BuildConfig.OMDB_KEY.isNotBlank()) "Set. IMDb, Rotten Tomatoes and Metacritic scores" else "Adds IMDb and Rotten Tomatoes scores",
            ) { keyDialog = "omdb" }
            ActionRow(Icons.Filled.Language, "Film languages", Prefs.langs().joinToString(", ") { com.cvlvky.cloudroll.movies.MOVIE_LANGS[it] ?: it }) { langDialog = true }
            ActionRow(Icons.Filled.Public, "Streaming country", com.cvlvky.cloudroll.movies.MOVIE_REGIONS[region] ?: region) { regionDialog = true }
            SwitchRow(Icons.Filled.Search, "Posters for my films", "Looks the films in your chats up on TMDB, by their file names", findMovies) {
                Prefs.findMovies.value = it
                if (it) com.cvlvky.cloudroll.movies.TgMovies.requestRefresh()
            }
            ActionRow(Icons.Filled.Refresh, "Match the films again", "Forgets the matches and looks every video up again") {
                Db.clearMatches()
                com.cvlvky.cloudroll.movies.Tmdb.clearCache()
                MovieRows.clear()
                com.cvlvky.cloudroll.movies.TgMovies.requestRefresh()
                toast(ctx, "Matching again")
            }
            if (com.cvlvky.cloudroll.movies.ReelPulse.installed(ctx)) {
                ActionRow(Icons.Filled.MenuBook, "Open ReelPulse", "Your diary, watchlist and OTT alerts") { com.cvlvky.cloudroll.movies.ReelPulse.launch(ctx) }
            }

            SectionLabel("Photos and videos")
            ActionRow(
                Icons.Filled.PhotoLibrary,
                "Gallery index",
                com.cvlvky.cloudroll.gallery.GalleryWords.count(indexStatus.photos, "photo", "photos") + " and " +
                    com.cvlvky.cloudroll.gallery.GalleryWords.count(indexStatus.videos, "video", "videos") + " on this phone, so the gallery opens at once. " +
                    when {
                        indexStatus.complete -> "Everything is indexed."
                        indexStatus.running -> "Finding older ones now."
                        else -> indexStatus.paused ?: "Older ones are added on Wi-Fi."
                    } + " Tap to rebuild it.",
            ) { confirmRebuild = true }
            SwitchRow(
                Icons.Filled.CloudSync,
                "Index everything",
                "Keep going past the newest ${"%,d".format(com.cvlvky.cloudroll.gallery.IndexSync.BACKGROUND_CAP)} photos and videos, on Wi-Fi. Needed to sort your whole history",
                indexAll,
            ) {
                Prefs.indexEverything.value = it
                com.cvlvky.cloudroll.gallery.IndexSync.nudge()
            }
            ActionRow(
                Icons.Filled.Forum,
                "Chats in the gallery",
                if (galleryChats.isEmpty()) "Every chat. Choose chats from the gallery's chat row" else "${galleryChats.size} chosen. Change them from the gallery's chat row",
            ) {
                if (galleryChats.isNotEmpty()) {
                    Prefs.galleryChats.value = emptySet()
                    toast(ctx, "The gallery shows every chat again")
                }
            }
            SwitchRow(Icons.Filled.Description, "Include originals sent as files", "HEIC, RAW, PNG, JPEG XL photos and MKV or MOV videos sent as documents", originals) {
                Prefs.galleryOriginals.value = it
            }
            SwitchRow(Icons.Filled.AccountCircle, "Show the chat on each photo", "A small chat picture in the corner of every tile", chatBadges) {
                Prefs.chatBadges.value = it
            }
            ActionRow(Icons.Filled.GridView, "Photos in a row", "$grid. You can also pinch the grid with two fingers") { gridDialog = true }
            SwitchRow(Icons.Filled.History, "Resume videos", "Start videos where you stopped, and list them in Continue watching", resume) {
                Prefs.resumeVideos.value = it
            }
            SwitchRow(Icons.Filled.PictureInPicture, "Picture-in-picture", "Keep a video playing in a small window when you leave the app", pip) {
                Prefs.pip.value = it
            }

            SwitchRow(
                Icons.Filled.FilterNone,
                "Show each photo once",
                "A photo or video forwarded to several chats appears once in Gallery, where it was first sent",
                showOnce,
            ) { Prefs.showOnce.value = it }

            VideoSettings(
                audioLang = audioLang,
                subLang = subLang,
                subSize = subSize,
                gestures = gestures,
                seekStep = seekStep,
                autoRotate = autoRotate,
                backgroundAudio = backgroundAudio,
                ffmpeg = ffmpeg,
                onAudio = { audioDialog = true },
                onSub = { subDialog = true },
                onSubSize = { subSizeDialog = true },
                onStep = { stepDialog = true },
            )

            SectionLabel("Music player")
            ActionRow(Icons.Filled.GraphicEq, "Sound", "Equalizer, bass boost, extra loudness and the phone's own sound effects") { Nav.go(Screen.Equalizer) }
            SwitchRow(Icons.Filled.GraphicEq, "Skip silence", "Jumps over quiet parts, handy for voice messages and talks", skipSilence) { Prefs.skipSilence.value = it }
            SwitchRow(Icons.Filled.GraphicEq, "Fade when playing and pausing", "Music comes in and goes out gently instead of cutting", fadePlay) { Prefs.fadePlay.value = it }

            val photoLine = when {
                photoText.error != null -> photoText.error
                photoText.waiting != null -> photoText.waiting + "."
                photoText.total > 0 && photoText.read >= photoText.total -> "All ${"%,d".format(photoText.total)} photos read."
                photoText.total > 0 -> "${"%,d".format(photoText.read)} of ${"%,d".format(photoText.total)} photos read."
                else -> "Starts while the app is open."
            }.orEmpty()
            PhotoSearchSettings(
                on = photoSearch,
                line = photoLine,
                onToggle = {
                    Prefs.photoSearch.value = it
                    if (it) com.cvlvky.cloudroll.photos.PhotoText.start() else com.cvlvky.cloudroll.photos.PhotoText.stop()
                    com.cvlvky.cloudroll.faces.FaceScheduler.update(ctx)
                },
                onDelete = { confirmPhotoText = true },
            )

            SectionLabel("People")
            SwitchRow(
                Icons.Filled.Face,
                "Group photos by faces",
                "Finds faces in your photos on this phone and puts each person's photos together. Works while the app is open and while charging.",
                faceGroups,
            ) {
                Prefs.faceGroups.value = it
                if (it) com.cvlvky.cloudroll.faces.FaceScan.start() else com.cvlvky.cloudroll.faces.FaceScan.stop()
                com.cvlvky.cloudroll.faces.FaceScheduler.update(ctx)
            }
            SwitchRow(Icons.Filled.SignalCellularAlt, "Look for faces on mobile data", "Normally it waits for Wi-Fi: it downloads each photo once", faceMobile) {
                Prefs.faceMobile.value = it
                com.cvlvky.cloudroll.faces.FaceScheduler.update(ctx)
            }
            SwitchRow(Icons.Filled.Campaign, "Include channels", "Normally only your chats, groups and Saved Messages", faceChannels) {
                Prefs.faceChannels.value = it
            }
            ActionRow(Icons.Filled.DeleteSweep, "Delete face data", "Removes every face, person and name found on this phone") { confirmFaces = true }

            SectionLabel("Saved and downloads")
            ActionRow(
                Icons.Filled.CloudUpload,
                "Back up phone photos",
                if (backupOn) "On: new photos and videos go to your private backup channel" else "Off. Copy your phone's photos and videos to Telegram",
            ) { Nav.go(Screen.Backup) }
            SwitchRow(
                Icons.Filled.CloudSync,
                "Keep Saved folders in Telegram",
                "A small file in Saved Messages remembers your folders, so a new phone gets them back",
                savedBackup,
            ) { Prefs.savedBackup.value = it }
            ActionRow(Icons.Filled.Download, "Download from links", "Paste t.me links, or the first and last link of a range") { Nav.go(Screen.Downloads) }
            SwitchRow(Icons.Filled.Wifi, "Download links only on Wi-Fi", "Link downloads wait for Wi-Fi", downloadWifi) { Prefs.downloadWifiOnly.value = it }
            SwitchRow(Icons.Filled.Description, "Join split files", "Film.mkv.001, .002… downloaded together become one file", joinParts) { Prefs.joinParts.value = it }

            SectionLabel("Privacy")
            val canLock = remember {
                BiometricManager.from(ctx).canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                ) == BiometricManager.BIOMETRIC_SUCCESS
            }
            SwitchRow(
                Icons.Filled.Fingerprint,
                "App lock",
                if (canLock) "Ask for your fingerprint, face or screen lock when CloudRoll opens" else "Set up a screen lock on the phone first",
                lock && canLock,
            ) { if (canLock) Prefs.appLock.value = it }
            ActionRow(Icons.Filled.VisibilityOff, "Hidden chats", if (hidden.isEmpty()) "None. Press and hold a chat to hide it" else "${hidden.size} hidden from Gallery and Music") {
                Nav.go(Screen.Hidden)
            }

            SectionLabel("Storage")
            ActionRow(
                Icons.Filled.Storage,
                "Telegram cache",
                (if (cache >= 0) "${Fmt.size(cache)} used" else "Measuring…") + " · keeps up to $limit GB, oldest files go first",
            ) { limitDialog = true }
            ActionRow(Icons.Filled.DeleteOutline, "Clear the cache", "Frees the space. Pictures and videos download again when opened") {
                scope.launch {
                    Tg.trimCache(clearAll = true)
                    cache = Tg.cacheSize()
                    toast(ctx, "Cache cleared")
                }
            }
            ActionRow(
                Icons.Filled.Download,
                "Saved files",
                if (saving.running) "Saving ${saving.done + 1} of ${saving.total}…" else "Saved files go to Pictures, Movies, Music and Download, in CloudRoll folders",
            ) {}

            SectionLabel("Updates")
            ActionRow(
                Icons.Filled.SystemUpdate,
                if (checking) "Checking…" else "Check for updates",
                "You have CloudRoll ${BuildConfig.VERSION_NAME}. It also checks every time it opens.",
            ) {
                if (checking) return@ActionRow
                checking = true
                scope.launch {
                    var r = Updater.check()
                    if (r == null && Updater.githubFailed) {
                        r = com.cvlvky.cloudroll.update.UpdateMirror.check()
                        if (r != null) Updater.available.value = r
                    }
                    checking = false
                    when {
                        r != null -> Updater.dismissed.value = false
                        Updater.githubFailed -> toast(ctx, "GitHub couldn't be reached, and your Telegram copy has nothing newer")
                        else -> toast(ctx, "You have the newest version")
                    }
                }
            }
            SwitchRow(
                Icons.Filled.CloudSync,
                "Keep a copy of updates in Telegram",
                "Each version puts a copy of itself in your private \"${com.cvlvky.cloudroll.update.UpdateMirror.TITLE}\" channel (on Wi-Fi). When GitHub can't be reached, updates come from there",
                updateMirror,
            ) { Prefs.updateMirror.value = it }

            SectionLabel("About")
            ActionRow(Icons.Filled.Key, "Telegram API key", "api_id ${Prefs.apiId.value}. To use another, sign out first") {}
            ActionRow(Icons.Filled.Code, "CloudRoll on GitHub", "github.com/${BuildConfig.REPO}") { openUrl(ctx, "https://github.com/${BuildConfig.REPO}") }
            ActionRow(
                Icons.Filled.Info,
                "About",
                "CloudRoll ${BuildConfig.VERSION_NAME}. An unofficial app that uses the Telegram API. It is not made by Telegram.",
            ) {}
            Text(
                "Your photos, chats and sign-in stay between this phone and Telegram. CloudRoll has no server of its own.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    if (audioDialog) {
        val codes = listOf("") + VIDEO_LANGS.keys.filter { it.isNotEmpty() }
        ChoiceDialog("Sound language", codes.map { VIDEO_LANGS[it] ?: it }, codes.indexOf(audioLang).coerceAtLeast(0), onDismiss = { audioDialog = false }) {
            Prefs.audioLang.value = codes[it]
            audioDialog = false
        }
    }
    if (subDialog) {
        val codes = listOf("") + VIDEO_LANGS.keys.filter { it.isNotEmpty() }
        val names = listOf("Only when the video says") + codes.drop(1).map { VIDEO_LANGS[it] ?: it }
        ChoiceDialog("Subtitles", names, codes.indexOf(subLang).coerceAtLeast(0), onDismiss = { subDialog = false }) {
            Prefs.subLang.value = codes[it]
            subDialog = false
        }
    }
    if (subSizeDialog) {
        ChoiceDialog("Subtitle size", SUB_SIZES, subSize.coerceIn(0, SUB_SIZES.lastIndex), onDismiss = { subSizeDialog = false }) {
            Prefs.subSize.value = it
            subSizeDialog = false
        }
    }
    if (stepDialog) {
        val steps = listOf(5, 10, 15, 30)
        ChoiceDialog("Double tap skips", steps.map { "$it seconds" }, steps.indexOf(seekStep).coerceAtLeast(0), onDismiss = { stepDialog = false }) {
            Prefs.seekStep.value = steps[it]
            stepDialog = false
        }
    }
    if (confirmPhotoText) {
        AlertDialog(
            onDismissRequest = { confirmPhotoText = false },
            title = { Text("Delete photo search data?") },
            text = { Text("The words and things read in your photos are removed from this phone. If search inside photos stays on, it reads them again.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmPhotoText = false
                    com.cvlvky.cloudroll.photos.PhotoText.deleteAll()
                    toast(ctx, "Photo search data deleted")
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmPhotoText = false }) { Text("Cancel") } },
        )
    }
    if (themeDialog) {
        ChoiceDialog("Theme", listOf("Same as the phone", "Light", "Dark"), theme, onDismiss = { themeDialog = false }) {
            Prefs.theme.value = it
            themeDialog = false
        }
    }
    if (accentDialog) {
        ChoiceDialog("Accent colour", accentNames, accentIndex.coerceIn(0, accentNames.lastIndex), onDismiss = { accentDialog = false }) {
            Prefs.accent.value = it
            accentDialog = false
        }
    }
    if (limitDialog) {
        val options = listOf(1, 2, 5, 10, 20)
        ChoiceDialog("Keep up to", options.map { "$it GB" }, options.indexOf(limit).coerceAtLeast(0), onDismiss = { limitDialog = false }) {
            Prefs.cacheLimitGb.value = options[it]
            limitDialog = false
            scope.launch {
                Tg.trimCache()
                cache = Tg.cacheSize()
            }
        }
    }
    keyDialog?.let { which ->
        KeyDialog(
            title = if (which == "tmdb") "TMDB key" else "OMDb key",
            hint = if (which == "tmdb") "themoviedb.org → Settings → API: the API Key (v3) or the API Read Access Token" else "omdbapi.com → API Key (free)",
            initial = if (which == "tmdb") Prefs.tmdbKey.value else Prefs.omdbKey.value,
            link = if (which == "tmdb") "https://www.themoviedb.org/settings/api" else "https://www.omdbapi.com/apikey.aspx",
            onDismiss = { keyDialog = null },
        ) { v ->
            if (which == "tmdb") Prefs.tmdbKey.value = v else Prefs.omdbKey.value = v
            com.cvlvky.cloudroll.movies.Tmdb.clearCache()
            MovieRows.clear()
            keyDialog = null
        }
    }
    if (langDialog) {
        val all = com.cvlvky.cloudroll.movies.MOVIE_LANGS
        AlertDialog(
            onDismissRequest = { langDialog = false },
            title = { Text("Film languages") },
            text = {
                val chosen = langsSet.toList().ifEmpty { listOf("ml", "ta", "en") }
                Column {
                    all.forEach { (code, name) ->
                        val on = code in chosen
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val now = chosen.toMutableSet()
                                if (on) {
                                    if (now.size > 1) now.remove(code)
                                } else {
                                    now.add(code)
                                }
                                Prefs.movieLangs.value = now
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(checked = on, onCheckedChange = null)
                            Text(name)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { langDialog = false }) { Text("Done") } },
        )
    }
    if (regionDialog) {
        val codes = com.cvlvky.cloudroll.movies.MOVIE_REGIONS.keys.toList()
        ChoiceDialog("Streaming country", codes.map { com.cvlvky.cloudroll.movies.MOVIE_REGIONS[it] ?: it }, codes.indexOf(region).coerceAtLeast(0), onDismiss = { regionDialog = false }) {
            Prefs.movieRegion.value = codes[it]
            MovieRows.clear()
            regionDialog = false
        }
    }
    if (gridDialog) {
        val options = (2..7).toList()
        ChoiceDialog("Photos in a row", options.map { "$it" }, options.indexOf(grid).coerceAtLeast(0), onDismiss = { gridDialog = false }) {
            Prefs.gridColumns.value = options[it]
            gridDialog = false
        }
    }
    if (confirmRebuild) {
        AlertDialog(
            onDismissRequest = { confirmRebuild = false },
            title = { Text("Rebuild the gallery index?") },
            text = { Text("CloudRoll forgets its list of your photos and videos and builds it again from Telegram. Nothing is deleted from Telegram or your phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRebuild = false
                    com.cvlvky.cloudroll.gallery.IndexSync.rebuild()
                    com.cvlvky.cloudroll.gallery.TileCache.clear()
                    toast(ctx, "Rebuilding the index")
                }) { Text("Rebuild") }
            },
            dismissButton = { TextButton(onClick = { confirmRebuild = false }) { Text("Cancel") } },
        )
    }
    if (confirmFaces) {
        AlertDialog(
            onDismissRequest = { confirmFaces = false },
            title = { Text("Delete face data?") },
            text = { Text("Every face, person and name CloudRoll found goes. Your photos stay. If People is on, it starts looking again from the beginning.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmFaces = false
                    com.cvlvky.cloudroll.faces.FaceScan.deleteAll()
                    toast(ctx, "Face data deleted")
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmFaces = false }) { Text("Cancel") } },
        )
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Sign out?") },
            text = {
                Text(
                    "CloudRoll signs out of Telegram on this phone. Your backup channel and everything in Telegram stay as they are." +
                        if (Prefs.savedBackup.value) {
                            " Your Saved folders come back from their backup file when you sign in again."
                        } else {
                            " Your Saved folders are kept only on this phone and will be removed."
                        },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    Nav.clear()
                    Feeds.clear()
                    ChatFeeds.clear()
                    Tg.logOut()
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ChoiceDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, o ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(i) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = i == selected, onClick = { onPick(i) })
                        Text(o)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun KeyDialog(title: String, hint: String, initial: String, link: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val ctx = LocalContext.current
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Text(hint, style = MaterialTheme.typography.bodySmall)
                androidx.compose.material3.OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.trim() },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { openUrl(ctx, link) }) { Text("Get a free key") }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(value) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** How far one swipe goes. Reads the preference itself, so the row works wherever it is drawn. */
@Composable
private fun GestureSensitivityRow() {
    var open by remember { mutableStateOf(false) }
    val sensitivity by Prefs.gestureSensitivity.flow.collectAsState()
    ActionRow(
        Icons.Filled.Swipe,
        "Swipe sensitivity",
        GESTURE_LEVELS.getOrElse(sensitivity.coerceIn(0, GESTURE_LEVELS.lastIndex)) { "Normal" } +
            ". How far a swipe moves brightness, volume and the seek bar",
    ) { open = true }
    if (open) {
        ChoiceDialog(
            "Swipe sensitivity",
            GESTURE_LEVELS,
            sensitivity.coerceIn(0, GESTURE_LEVELS.lastIndex),
            onDismiss = { open = false },
        ) {
            Prefs.gestureSensitivity.value = it
            open = false
        }
    }
}

private val GESTURE_LEVELS = listOf("Gentle", "Normal", "Quick")

/** Settings → Video player (also drawn in tests). */
@Composable
fun VideoSettings(
    audioLang: String,
    subLang: String,
    subSize: Int,
    gestures: Boolean,
    seekStep: Int,
    autoRotate: Boolean,
    backgroundAudio: Boolean,
    ffmpeg: Boolean,
    onAudio: () -> Unit,
    onSub: () -> Unit,
    onSubSize: () -> Unit,
    onStep: () -> Unit,
) {
    SectionLabel("Video player")
    ActionRow(Icons.Filled.RecordVoiceOver, "Sound language", (VIDEO_LANGS[audioLang] ?: audioLang).ifBlank { "As the video chooses" } + ". For films with several sound tracks", onAudio)
    ActionRow(
        Icons.Filled.Subtitles,
        "Subtitles",
        if (subLang.isBlank()) "Only when the video says to show them" else "Turn on ${VIDEO_LANGS[subLang] ?: subLang} subtitles when a video has them",
        onSub,
    )
    ActionRow(Icons.Filled.FormatSize, "Subtitle size", SUB_SIZES.getOrElse(subSize) { "Normal" }, onSubSize)
    SwitchRow(
        Icons.Filled.Swipe,
        "Swipes and taps on the video",
        "Swipe up or down on the left for brightness and on the right for volume, double-tap the sides to skip, hold for 2×, pinch to fill the screen, swipe sideways to seek when the phone is sideways",
        gestures,
    ) { Prefs.videoGestures.value = it }
    ActionRow(Icons.Filled.FastForward, "Double tap skips", "$seekStep seconds", onStep)
    GestureSensitivityRow()
    SwitchRow(Icons.Filled.ScreenRotation, "Turn the screen for films", "Films and episodes made sideways turn the phone sideways by themselves", autoRotate) {
        Prefs.autoRotate.value = it
    }
    SwitchRow(
        Icons.Filled.Headphones,
        "Keep the sound playing in the background",
        "When the screen turns off or you leave the app, a video's sound carries on in the music player (good for video songs)",
        backgroundAudio,
    ) { Prefs.backgroundAudio.value = it }
    ActionRow(
        Icons.Filled.SurroundSound,
        "Dolby, DTS and TrueHD sound",
        if (ffmpeg) "Built in: films with these sound formats play with sound on this phone" else "Played by the phone's own decoders (this build has no extra sound decoder)",
    ) {}
}

/** Settings → Search inside photos (also drawn in tests). */
@Composable
fun PhotoSearchSettings(on: Boolean, line: String, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    SectionLabel("Search inside photos")
    SwitchRow(
        Icons.Filled.ImageSearch,
        "Find photos by what's in them",
        "Reads the words in your photos (signboards, receipts, documents) and what they show (car, food, building), on this phone, so Gallery's search finds them. " +
            "Your chats, groups and Saved Messages; on Wi-Fi, while the app is open or the phone charges. Needs Google Play services.",
        on,
        onToggle,
    )
    if (on) {
        Text(
            line,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 4.dp),
        )
    }
    ActionRow(Icons.Filled.DeleteSweep, "Delete photo search data", "Removes the words and things read in your photos from this phone", onDelete)
}

/** Languages offered for sound and subtitles ("" = as the video chooses). */
val VIDEO_LANGS: Map<String, String> = linkedMapOf(
    "" to "As the video chooses",
    "ta" to "Tamil",
    "ml" to "Malayalam",
    "en" to "English",
    "hi" to "Hindi",
    "te" to "Telugu",
    "kn" to "Kannada",
    "ar" to "Arabic",
)

val SUB_SIZES = listOf("Small", "Normal", "Large", "Extra large")
