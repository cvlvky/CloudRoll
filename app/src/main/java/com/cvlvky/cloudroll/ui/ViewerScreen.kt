package com.cvlvky.cloudroll.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.ExifInterface
import android.net.Uri
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil3.request.ImageRequest
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.movies.TgMovies
import com.cvlvky.cloudroll.movies.TitleParser
import com.cvlvky.cloudroll.player.ActiveVideo
import com.cvlvky.cloudroll.player.CastSupport
import com.cvlvky.cloudroll.tg.MediaFilter
import com.cvlvky.cloudroll.tg.Repo
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.TgMedia
import com.cvlvky.cloudroll.transfer.SaveEngine
import com.cvlvky.cloudroll.util.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import java.io.File
import kotlin.math.abs

/**
 * Full-screen photos and videos: swipe between them, pinch to zoom (big photos stay sharp through
 * sub-sampling), swipe down to close. Videos stream as they download and remember where you stopped.
 */
@Composable
fun ViewerScreen(listId: Int, start: Int) {
    val list = remember(listId) { ViewerLists.get(listId) }
    val playAll = remember(listId) { ViewerLists.playsAll(listId) }
    if (list.isEmpty()) {
        LaunchedEffect(Unit) { Nav.back() }
        return
    }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = ctx as? Activity
    val pager = rememberPagerState(initialPage = start.coerceIn(0, list.lastIndex)) { list.size }
    var chrome by remember { mutableStateOf(true) }
    var info by remember { mutableStateOf<TgMedia?>(null) }
    var subtitlesFor by remember { mutableStateOf<TgMedia?>(null) }
    var tracksOpen by remember { mutableStateOf(false) }
    var sendFor by remember { mutableStateOf<TgMedia?>(null) }
    var slideshow by remember { mutableStateOf(false) }
    var zoomed by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val inPip by ActiveVideo.inPip
    val locked by ActiveVideo.locked
    val starred by Prefs.starred.flow.collectAsState()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    DisposableEffect(activity) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        ViewerBars.open++
        onDispose {
            // Screens overlap while they slide: the bars come back only when the last viewer closes.
            if (--ViewerBars.open <= 0) {
                ViewerBars.open = 0
                controller?.show(WindowInsetsCompat.Type.systemBars())
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                // Brightness changed by swiping on a video goes back to the phone's own.
                window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
                ActiveVideo.fit.intValue = 0
                ActiveVideo.locked.value = false
            }
        }
    }
    LaunchedEffect(pager.currentPage) { zoomed = false }
    LaunchedEffect(slideshow, pager.currentPage) {
        if (!slideshow) return@LaunchedEffect
        chrome = false
        delay(4_000)
        if (pager.currentPage < list.lastIndex) pager.animateScrollToPage(pager.currentPage + 1) else slideshow = false
    }

    val current = list[pager.currentPage]
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = (1f - abs(dragY) / 1400f).coerceIn(0.15f, 1f)))
            .draggable(
                orientation = Orientation.Vertical,
                enabled = !zoomed && !current.isVideo && !inPip,
                state = rememberDraggableState { d -> dragY += d },
                onDragStopped = { v ->
                    if (abs(dragY) > 280f || abs(v) > 2600f) Nav.back() else dragY = 0f
                },
            ),
    ) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().graphicsLayer { translationY = dragY },
            beyondViewportPageCount = 1,
            // Sideways, a swipe on a video seeks; locked, nothing moves.
            userScrollEnabled = !zoomed && !inPip && !(current.isVideo && (landscape || locked)),
            key = { list[it].key },
        ) { page ->
            val m = list[page]
            if (m.isVideo) {
                VideoPage(
                    m,
                    active = pager.currentPage == page,
                    showControls = !inPip,
                    onControls = { chrome = it },
                    onEnded = {
                        // Video songs and episodes play one after another.
                        if (playAll && pager.currentPage == page && page < list.lastIndex) scope.launch { pager.animateScrollToPage(page + 1) }
                    },
                    next = list.getOrNull(page + 1)?.takeIf { it.isVideo },
                    playAll = playAll,
                )
            } else {
                PhotoPage(
                    m,
                    onTap = {
                        slideshow = false
                        chrome = !chrome
                    },
                    onZoom = { z -> if (pager.currentPage == page) zoomed = z },
                )
            }
        }
        if (chrome && !inPip && !locked) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .statusBarsPadding()
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { Nav.back() }) { Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(Tg.chatTitle(current.chatId), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${Fmt.dateTime(current.date)}" +
                            (if (current.format.isNotEmpty()) "  ·  " + com.cvlvky.cloudroll.gallery.Formats.badge(current.format) + " " + Fmt.size(current.size) else "") +
                            (if (list.size > 1) "  ·  ${pager.currentPage + 1} of ${list.size}" else ""),
                        color = Color.White.copy(alpha = 0.75f),
                        maxLines = 1,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                val isStarred = current.key in starred
                if (current.isVideo) {
                    VideoTopActions(
                        current,
                        starred = isStarred,
                        onTracks = { tracksOpen = true },
                        onSend = { sendFor = current },
                        onInfo = { info = current },
                    )
                } else {
                    IconButton(onClick = { Prefs.toggleStarred(current.key) }) {
                        Icon(if (isStarred) Icons.Filled.Star else Icons.Filled.StarBorder, "Star", tint = if (isStarred) Color(0xFFFFC107) else Color.White)
                    }
                    if (list.size > 1) {
                        IconButton(onClick = { slideshow = !slideshow }) {
                            Icon(if (slideshow) Icons.Filled.Pause else Icons.Filled.Slideshow, "Slideshow", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { info = current }) { Icon(Icons.Filled.Info, "Details", tint = Color.White) }
                }
            }
            if (!current.isVideo) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .navigationBarsPadding()
                        .padding(6.dp),
                ) {
                    PeopleInPhoto(current)
                    if (current.caption.isNotBlank()) {
                        Text(current.caption, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(8.dp))
                    }
                    PhotoActions(current, onSend = { sendFor = current })
                }
            }
        }
    }
    info?.let { m -> InfoDialog(m) { info = null } }
    subtitlesFor?.let { m -> SubtitleDialog(m) { subtitlesFor = null } }
    if (tracksOpen) {
        val p = ActiveVideo.player
        if (p == null) {
            tracksOpen = false
        } else {
            TrackSheet(
                p,
                onFindFiles = {
                    tracksOpen = false
                    subtitlesFor = current
                },
                onDismiss = { tracksOpen = false },
            )
        }
    }
    sendFor?.let { m -> SendSheet(1, load = { listOf(m) }, onDismiss = { sendFor = null }) }
}

/** Buttons for a video: Cast, sound and subtitles, how it fills the screen, lock, and the rest in a menu. */
@Composable
private fun VideoTopActions(m: TgMedia, starred: Boolean, onTracks: () -> Unit, onSend: () -> Unit, onInfo: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val castReady by CastSupport.ready
    val fit by ActiveVideo.fit
    val background by Prefs.backgroundAudio.flow.collectAsState()
    var menu by remember { mutableStateOf(false) }
    if (castReady) {
        CompositionLocalProvider(LocalContentColor provides Color.White) { CastButton() }
    }
    IconButton(onClick = onTracks) { Icon(Icons.Filled.Subtitles, "Sound and subtitles", tint = Color.White) }
    IconButton(onClick = {
        val nextFit = (fit + 1) % 3
        ActiveVideo.fit.intValue = nextFit
        toast(ctx, listOf("Fit the screen", "Fill the screen (edges cut)", "Stretch to the screen")[nextFit])
    }) {
        Icon(
            when (fit) {
                1 -> Icons.Filled.Fullscreen
                2 -> Icons.Filled.AspectRatio
                else -> Icons.Filled.FitScreen
            },
            "Fit or fill the screen",
            tint = Color.White,
        )
    }
    IconButton(onClick = {
        ActiveVideo.locked.value = true
        toast(ctx, "Screen locked. Tap the video, then Unlock.")
    }) { Icon(Icons.Filled.Lock, "Lock the screen", tint = Color.White) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = Color.White) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (starred) "Remove star" else "Star") },
                leadingIcon = { Icon(if (starred) Icons.Filled.Star else Icons.Filled.StarBorder, null) },
                onClick = {
                    menu = false
                    Prefs.toggleStarred(m.key)
                },
            )
            DropdownMenuItem(
                text = { Text("Keep the sound playing in the background") },
                leadingIcon = { Checkbox(checked = background, onCheckedChange = null) },
                onClick = { Prefs.backgroundAudio.value = !background },
            )
            DropdownMenuItem(text = { Text("Save to phone") }, leadingIcon = { Icon(Icons.Filled.Download, null) }, onClick = {
                menu = false
                if (!m.canSave) {
                    toast(ctx, "This chat does not allow saving")
                } else {
                    SaveEngine.enqueue(ctx, listOf(m), Tg.chatTitle(m.chatId))
                    toast(ctx, "Saving to your phone")
                }
            })
            DropdownMenuItem(text = { Text("Send to a chat") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Send, null) }, onClick = {
                menu = false
                if (m.canSave) onSend() else toast(ctx, "This chat does not allow forwarding")
            })
            DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = {
                menu = false
                if (!m.canSave) {
                    toast(ctx, "This chat does not allow sharing")
                } else {
                    scope.launch {
                        toast(ctx, "Getting the file…")
                        val p = Tg.localPath(m.file, 16)
                        if (p != null) shareFile(ctx, p, m.mime) else toast(ctx, "Download failed")
                    }
                }
            })
            DropdownMenuItem(text = { Text("Open the chat") }, leadingIcon = { Icon(Icons.Filled.Chat, null) }, onClick = {
                menu = false
                Nav.go(Screen.ChatMedia(m.chatId))
            })
            DropdownMenuItem(text = { Text("Open in Telegram") }, leadingIcon = { Icon(Icons.Filled.OpenInNew, null) }, onClick = {
                menu = false
                scope.launch {
                    val link = Repo.messageLink(m.chatId, m.messageId) ?: Repo.chatLink(m.chatId)
                    if (link != null) openUrl(ctx, link) else toast(ctx, "Telegram has no link for this message")
                }
            })
            DropdownMenuItem(text = { Text("Details") }, leadingIcon = { Icon(Icons.Filled.Info, null) }, onClick = {
                menu = false
                onInfo()
            })
        }
    }
}

/** Media3's Cast button, which finds TVs on the Wi-Fi. */
@OptIn(UnstableApi::class)
@Composable
private fun CastButton() {
    androidx.media3.cast.MediaRouteButton()
}

/** The people found in this photo; tap one for all their photos. */
@Composable
private fun PeopleInPhoto(m: TgMedia) {
    val on by Prefs.faceGroups.flow.collectAsState()
    val version by com.cvlvky.cloudroll.faces.FaceScan.version.collectAsState()
    val people by produceState(emptyList<com.cvlvky.cloudroll.faces.Person>(), m.key, on, version) {
        value = if (!on || !com.cvlvky.cloudroll.faces.FaceDb.ready) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { runCatching { com.cvlvky.cloudroll.faces.FaceDb.peopleIn(m.chatId, m.messageId) }.getOrDefault(emptyList()) }
        }
    }
    PeopleChipRow(people) { Nav.go(Screen.Person(it.id)) }
}

/** People as chips with their faces (also drawn in tests). */
@Composable
fun PeopleChipRow(people: List<com.cvlvky.cloudroll.faces.Person>, onOpen: (com.cvlvky.cloudroll.faces.Person) -> Unit) {
    if (people.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        people.forEach { p ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable { onOpen(p) }
                    .padding(start = 2.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val cover = if (p.cover > 0) runCatching { com.cvlvky.cloudroll.faces.FaceScan.coverFile(p.cover) }.getOrNull()?.takeIf { it.exists() } else null
                PersonAvatar(p.name, cover, 28.dp)
                Text(
                    "  " + p.name.ifBlank { "Someone" },
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Save, share, edit, send, the chat, and a menu with the rest, for a photo. */
@Composable
internal fun PhotoActions(current: TgMedia, onSend: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var more by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        ViewerAction(Icons.Filled.Download, "Save") {
            if (!current.canSave) {
                toast(ctx, "This chat does not allow saving")
            } else {
                SaveEngine.enqueue(ctx, listOf(current), Tg.chatTitle(current.chatId))
                toast(ctx, "Saving to your phone")
            }
        }
        ViewerAction(Icons.Filled.Share, "Share") {
            if (!current.canSave) {
                toast(ctx, "This chat does not allow sharing")
            } else {
                scope.launch {
                    toast(ctx, "Getting the file…")
                    val p = Tg.localPath(current.file, 16)
                    if (p != null) shareFile(ctx, p, current.mime) else toast(ctx, "Download failed")
                }
            }
        }
        ViewerAction(Icons.Filled.Edit, "Edit") {
            if (!current.canSave) toast(ctx, "This chat does not allow saving or editing") else Nav.go(Screen.Edit(current.chatId, current.messageId))
        }
        ViewerAction(Icons.AutoMirrored.Filled.Send, "Send") {
            if (current.canSave) onSend() else toast(ctx, "This chat does not allow forwarding")
        }
        ViewerAction(Icons.Filled.Chat, "Chat") { Nav.go(Screen.ChatMedia(current.chatId)) }
        Box {
            ViewerAction(Icons.Filled.MoreHoriz, "More") { more = true }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                DropdownMenuItem(text = { Text("Set as wallpaper or contact photo") }, leadingIcon = { Icon(Icons.Filled.Wallpaper, null) }, onClick = {
                    more = false
                    scope.launch {
                        val p = Tg.localPath(current.file, 16)
                        if (p != null) setAs(ctx, p, current.mime) else toast(ctx, "Download failed")
                    }
                })
                DropdownMenuItem(text = { Text("Open in Telegram") }, leadingIcon = { Icon(Icons.Filled.OpenInNew, null) }, onClick = {
                    more = false
                    scope.launch {
                        val link = Repo.messageLink(current.chatId, current.messageId) ?: Repo.chatLink(current.chatId)
                        if (link != null) openUrl(ctx, link) else toast(ctx, "Telegram has no link for this message")
                    }
                })
            }
        }
    }
}

@Composable
private fun ViewerAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick) { Icon(icon, label, tint = Color.White) }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

/** "Set as": wallpaper, contact photo, or whatever the phone offers. */
private fun setAs(ctx: android.content.Context, path: String, mime: String) {
    try {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", File(path))
        val i = Intent(Intent.ACTION_ATTACH_DATA)
            .setDataAndType(uri, mime)
            .putExtra("mimeType", mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Set as").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        toast(ctx, "Nothing on this phone can use it")
    }
}

@Composable
private fun PhotoPage(m: TgMedia, onTap: () -> Unit, onZoom: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var path by remember(m.key) { mutableStateOf(readyPath(m.file)) }
    var failed by remember(m.key) { mutableStateOf(false) }
    val progress by Tg.fileFlow(m.file.id).collectAsState()
    LaunchedEffect(m.key) {
        if (path == null) {
            Tg.startDownload(m.file.id, priority = 24)
            path = Tg.localPath(m.file, 24)
            if (path == null) failed = true
        }
    }
    var undecodable by remember(m.key) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val p = path
        if (p != null && undecodable) {
            // A format no decoder on this phone reads (TIFF, PSD, some RAW): show the preview and offer another app.
            TdImage(m.thumb, m.mini, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 120.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "This ${com.cvlvky.cloudroll.gallery.Formats.badge(m.format).ifBlank { "picture" }} can't be shown here.",
                    color = Color.White,
                )
                TextButton(onClick = { openFile(ctx, p, m.mime) }) { Text("Open with another app") }
            }
        } else if (p != null) {
            val state = rememberZoomableImageState(rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = 8f)))
            val isZoomed = (state.zoomableState.zoomFraction ?: 0f) > 0.02f
            LaunchedEffect(isZoomed) { onZoom(isZoomed) }
            ZoomableAsyncImage(
                model = ImageRequest.Builder(ctx)
                    .data(File(p))
                    .listener(onError = { _, _ -> undecodable = true })
                    .build(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                state = state,
                onClick = { onTap() },
            )
        } else {
            TdImage(m.thumb, m.mini, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            if (failed) {
                Text("Could not load this picture", color = Color.White)
            } else {
                val f = progress
                val total = f?.let { if (it.size > 0) it.size else it.expectedSize } ?: 0L
                val done = f?.local?.downloadedSize ?: 0L
                if (total > 0 && done > 0) {
                    CircularProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, color = Color.White)
                } else {
                    CircularProgressIndicator(color = Color.White)
                }
            }
        }
    }
}

/** How many viewers are on screen (two for a moment while one slides out and another in). */
private object ViewerBars {
    var open = 0
}

/** Subtitle files posted in the same chat, best name match first. */
@Composable
private fun SubtitleDialog(m: TgMedia, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember(m.key) { mutableStateOf<List<TgMedia>?>(null) }
    LaunchedEffect(m.key) {
        val exts = setOf("srt", "vtt", "ass", "ssa")
        val found = exts.flatMap { q ->
            runCatching { Repo.searchChat(m.chatId, MediaFilter.FILES, q, "").items }.getOrDefault(emptyList())
        }.filter { it.fileName.substringAfterLast('.', "").lowercase() in exts }.distinctBy { it.key }
        val base = TgMovies.parsedOf(m)?.title ?: m.displayName
        list = found.sortedByDescending { TitleParser.similarity(TitleParser.parse(it.fileName)?.title ?: it.fileName, base) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Subtitles from this chat") },
        text = {
            val l = list
            when {
                l == null -> Loading()
                l.isEmpty() -> Text("No .srt, .vtt or .ass file was posted in this chat. Subtitles inside the video file are under the player's subtitle button.")
                else -> LazyColumn {
                    items(l, key = { it.key }) { s ->
                        Text(
                            s.fileName,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        val path = Tg.localPath(s.file, 24)
                                        val player = ActiveVideo.player
                                        if (path == null || player == null) {
                                            toast(ctx, "Couldn't load that subtitle")
                                        } else {
                                            applySubtitle(player, path, s.fileName.substringAfterLast('.', "srt").lowercase())
                                            toast(ctx, "Subtitles on")
                                        }
                                        onDismiss()
                                    }
                                }
                                .padding(vertical = 10.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@OptIn(UnstableApi::class)
private fun applySubtitle(player: ExoPlayer, path: String, ext: String) {
    val mime = when (ext) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        else -> MimeTypes.APPLICATION_SUBRIP
    }
    val current = player.currentMediaItem ?: return
    val position = player.currentPosition
    val sub = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(path)))
        .setMimeType(mime)
        .setLanguage("und")
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
    player.setMediaItem(current.buildUpon().setSubtitleConfigurations(listOf(sub)).build(), position)
    player.prepare()
    player.play()
}

/** Details of a photo or video, with the camera and place for original photos. */
@Composable
private fun InfoDialog(m: TgMedia, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var exif by remember(m.key) { mutableStateOf<List<String>>(emptyList()) }
    var place by remember(m.key) { mutableStateOf<DoubleArray?>(null) }
    LaunchedEffect(m.key) {
        val p = readyPath(m.file) ?: return@LaunchedEffect
        if (!m.isImage) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                val e = ExifInterface(p)
                val camera = listOfNotNull(e.getAttribute(ExifInterface.TAG_MAKE), e.getAttribute(ExifInterface.TAG_MODEL)).joinToString(" ").trim()
                val lines = listOfNotNull(
                    camera.takeIf { it.isNotBlank() }?.let { "Camera: $it" },
                    e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { "Taken: $it" },
                    e.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { "Aperture: f/$it" },
                    e.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let { t -> "Shutter: " + if (t < 1) "1/${(1 / t).toInt()} s" else "$t s" },
                    e.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { "ISO $it" },
                )
                val ll = FloatArray(2)
                val geo = if (e.getLatLong(ll)) doubleArrayOf(ll[0].toDouble(), ll[1].toDouble()) else null
                exif = lines
                place = geo
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            val geo = place
            if (geo != null) {
                TextButton(onClick = { openUrl(ctx, "geo:${geo[0]},${geo[1]}?q=${geo[0]},${geo[1]}") }) { Text("Show place") }
            }
        },
        title = { Text(m.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Chat: ${Tg.chatTitle(m.chatId)}")
                Text("Sent: ${Fmt.dateTime(m.date)}")
                Text("Size: ${Fmt.size(m.size)}")
                if (m.width > 0) Text("Dimensions: ${m.width} × ${m.height}")
                if (m.duration > 0) Text("Length: ${Fmt.duration(m.duration)}")
                if (m.fileName.isNotBlank()) Text("File: ${m.fileName}")
                if (m.format.isNotEmpty()) Text("Format: ${com.cvlvky.cloudroll.gallery.Formats.badge(m.format)}${if (m.format in com.cvlvky.cloudroll.gallery.Formats.RAW_EXTS) " (camera RAW, ${m.format.uppercase()})" else ""} · sent as a file, full quality")
                exif.forEach { Text(it) }
                if (!m.canSave) Text("Saving and sharing are turned off in this chat.")
                if (m.caption.isNotBlank()) Text(m.caption, maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
        },
    )
}
