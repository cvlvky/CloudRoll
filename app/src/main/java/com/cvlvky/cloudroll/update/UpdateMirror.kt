package com.cvlvky.cloudroll.update

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.cvlvky.cloudroll.BuildConfig
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.tg.Auth
import com.cvlvky.cloudroll.tg.Tg
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.dto.ChatMemberStatusCreator
import dev.g000sha256.tdl.dto.ChatTypeSupergroup
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.SearchMessagesFilterDocument
import dev.g000sha256.tdl.dto.TextEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Updates that don't depend only on GitHub: each version of CloudRoll keeps a copy of itself in a
 * private channel of yours, "CloudRoll Updates" (made the first time, like the backup channel).
 * When GitHub can't be reached, the update check looks there instead. Android only installs an
 * update signed with the same key as the app, so a copy can't be swapped for something else.
 */
object UpdateMirror {
    private const val TAG = "UpdateMirror"
    const val TITLE = "CloudRoll Updates"
    private val NAME = Regex("^CloudRoll-(\\d+)\\.(\\d+)\\.(\\d+)\\.apk$", RegexOption.IGNORE_CASE)

    /** A newer CloudRoll found in the channel. */
    data class Found(val build: Int, val version: String, val fileId: Int, val size: Long)

    /** The build number in a file name like "CloudRoll-1.0.26.apk", or null. */
    fun buildOf(fileName: String): Int? = NAME.find(fileName.trim())?.groupValues?.get(3)?.toIntOrNull()

    private fun versionOf(fileName: String): String? = NAME.find(fileName.trim())?.let { "${it.groupValues[1]}.${it.groupValues[2]}.${it.groupValues[3]}" }

    private fun onWifi(ctx: Context): Boolean = try {
        ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false
    } catch (e: Exception) {
        false
    }

    /** The channel's chat id: remembered, found again by name (a new phone), or made now when [make]. */
    private suspend fun channel(c: TdlClient, make: Boolean): Long? {
        val saved = Prefs.updateChatId.value
        if (saved != 0L && c.getChat(chatId = saved) is TdlResult.Success) return saved
        // Found again by its name, among channels you created.
        val found = (c.searchChats(query = TITLE, limit = 20) as? TdlResult.Success)?.result?.chatIds ?: LongArray(0)
        for (id in found) {
            val chat = (c.getChat(chatId = id) as? TdlResult.Success)?.result ?: continue
            val type = chat.type as? ChatTypeSupergroup ?: continue
            if (!type.isChannel || chat.title != TITLE) continue
            val sg = (c.getSupergroup(supergroupId = type.supergroupId) as? TdlResult.Success)?.result ?: continue
            if (sg.status is ChatMemberStatusCreator) {
                Prefs.updateChatId.value = id
                return id
            }
        }
        if (!make) return null
        val chat = c.createNewSupergroupChat(
            title = TITLE,
            isForum = false,
            isChannel = true,
            description = "Copies of the CloudRoll app, kept by CloudRoll so it can update when GitHub can't be reached.",
            location = null,
            messageAutoDeleteTime = 0,
            forImport = false,
        ).let { (it as? TdlResult.Success)?.result } ?: return null
        Prefs.updateChatId.value = chat.id
        return chat.id
    }

    /** The CloudRoll copies in the channel, newest build first. */
    private suspend fun copies(c: TdlClient, chatId: Long): List<Found> {
        val r = c.searchChatMessages(
            chatId = chatId,
            topicId = null,
            query = "CloudRoll",
            senderId = null,
            fromMessageId = 0L,
            offset = 0,
            limit = 30,
            filter = SearchMessagesFilterDocument(),
        )
        val messages = (r as? TdlResult.Success)?.result?.messages ?: return emptyList()
        return messages.mapNotNull { m ->
            val d = (m.content as? MessageDocument)?.document ?: return@mapNotNull null
            val build = buildOf(d.fileName) ?: return@mapNotNull null
            val version = versionOf(d.fileName) ?: return@mapNotNull null
            Found(build, version, d.document.id, if (d.document.size > 0) d.document.size else d.document.expectedSize)
        }.sortedByDescending { it.build }
    }

    /**
     * Once per version, on Wi-Fi: puts a copy of the CloudRoll that is running now into the channel
     * (skipped when the channel already has it).
     */
    suspend fun keepThisVersion(ctx: Context) {
        if (!Prefs.updateMirror.value || Prefs.updateMirrored.value == BuildConfig.VERSION_CODE) return
        if (BuildConfig.DEBUG) return
        delay(120_000)
        if (Tg.auth.value != Auth.Ready || !onWifi(ctx)) return
        val c = Tg.client ?: return
        try {
            val chat = channel(c, make = true) ?: return
            if (copies(c, chat).any { it.build == BuildConfig.VERSION_CODE }) {
                Prefs.updateMirrored.value = BuildConfig.VERSION_CODE
                return
            }
            val name = "CloudRoll-${BuildConfig.VERSION_NAME}.apk"
            val dir = File(ctx.filesDir, "mirror").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val copy = File(dir, name)
            withContext(Dispatchers.IO) { File(ctx.applicationInfo.sourceDir).copyTo(copy, overwrite = true) }
            val content = InputMessageDocument(
                document = InputDocument(document = InputFileLocal(path = copy.path), thumbnail = null, disableContentTypeDetection = true),
                caption = FormattedText(
                    text = "CloudRoll ${BuildConfig.VERSION_NAME}. Kept by the app so it can update when GitHub can't be reached. To install by hand, open the file.",
                    entities = emptyArray<TextEntity>(),
                ),
            )
            val sent = (c.sendMessage(chatId = chat, inputMessageContent = content) as? TdlResult.Success)?.result ?: return
            // The file uploads in the background; it is done when Telegram confirms the message.
            val result = withTimeoutOrNull(30 * 60_000L) { Tg.sendResults.first { it.oldMessageId == sent.id } }
            if (result != null && result.error == null) Prefs.updateMirrored.value = BuildConfig.VERSION_CODE
            copy.delete()
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't keep a copy of this version", e)
        }
    }

    /** GitHub couldn't be reached: a newer CloudRoll from the channel, if there is one. */
    suspend fun check(): Release? {
        if (!Prefs.updateMirror.value || Tg.auth.value != Auth.Ready) return null
        val c = Tg.client ?: return null
        return try {
            val chat = channel(c, make = false) ?: return null
            val best = copies(c, chat).firstOrNull() ?: return null
            if (best.build <= BuildConfig.VERSION_CODE) return null
            Release(
                build = best.build,
                version = best.version,
                notes = listOf("From your CloudRoll Updates channel in Telegram (GitHub couldn't be reached)."),
                url = "",
                size = best.size,
                sha256 = null,
                tgFileId = best.fileId,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't look in the update channel", e)
            null
        }
    }

    /** Downloads a copy from the channel, reporting progress like a GitHub download. */
    suspend fun download(ctx: Context, rel: Release, progress: (Int) -> Unit): File? {
        val c = Tg.client ?: return null
        Tg.startDownload(rel.tgFileId, priority = 32) ?: return null
        val flow = Tg.fileFlow(rel.tgFileId)
        val done = withTimeoutOrNull(30 * 60_000L) {
            var f = flow.value
            while (f == null || !f.local.isDownloadingCompleted) {
                if (f != null) {
                    val total = if (f.size > 0) f.size else f.expectedSize
                    if (total > 0) progress((f.local.downloadedSize * 100 / total).toInt().coerceIn(0, 100))
                    if (!f.local.isDownloadingActive) Tg.startDownload(rel.tgFileId, priority = 32)
                }
                delay(500)
                f = flow.value
            }
            f
        }
        val path = done?.local?.path?.takeIf { it.isNotEmpty() } ?: return null
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "CloudRoll-${rel.version}.apk")
        return withContext(Dispatchers.IO) {
            runCatching { File(path).copyTo(out, overwrite = true) }.getOrNull()
        }.also { if (it != null) runCatching { c.deleteFile(fileId = rel.tgFileId) } }
    }
}
