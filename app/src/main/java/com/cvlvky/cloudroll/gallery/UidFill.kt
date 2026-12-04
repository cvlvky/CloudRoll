package com.cvlvky.cloudroll.gallery

import android.util.Log
import com.cvlvky.cloudroll.tg.Tg
import com.cvlvky.cloudroll.tg.toMedia
import dev.g000sha256.tdl.TdlResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * "Show each photo once" needs Telegram's id of each file. Photos and videos indexed before this
 * version have none yet: this fills them in, a hundred messages at a time, while Gallery is open.
 */
object UidFill {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** Photos and videos still to look at; 0 when done. */
    private val _left = MutableStateFlow(0)
    val left: StateFlow<Int> = _left

    fun start() {
        if (job?.isActive == true || !GalleryDb.ready) return
        job = scope.launch {
            try {
                while (currentCoroutineContext().isActive) {
                    if (!IndexSync.usable()) {
                        delay(5_000)
                        continue
                    }
                    _left.value = GalleryDb.countWithoutUid()
                    val batch = GalleryDb.withoutUid(300)
                    if (batch.isEmpty()) break
                    for ((chat, ids) in batch.groupBy({ it.first }, { it.second })) {
                        for (part in ids.chunked(100)) {
                            val c = Tg.client ?: return@launch
                            val uids = HashMap<Long, String>()
                            when (val r = c.getMessages(chatId = chat, messageIds = part.toLongArray())) {
                                is TdlResult.Success -> part.forEachIndexed { i, id ->
                                    val media = r.result.messages.getOrNull(i)?.toMedia()
                                    // A message with no file gets a mark of its own, so it never matches another.
                                    uids[id] = media?.file?.remote?.uniqueId?.ifBlank { null } ?: "none:$chat:$id"
                                }
                                is TdlResult.Failure -> {
                                    if (r.code == 400 || r.code == 404) {
                                        // The chat is gone: nothing to compare these with.
                                        part.forEach { uids[it] = "none:$chat:$it" }
                                    } else {
                                        // Telegram busy: these are tried again after a rest.
                                        delay(20_000)
                                    }
                                }
                            }
                            GalleryDb.setUids(chat, uids)
                            delay(250)
                        }
                    }
                    IndexSync.bump()
                }
            } catch (e: Exception) {
                Log.w("UidFill", "Filling file ids failed", e)
            } finally {
                _left.value = runCatching { GalleryDb.countWithoutUid() }.getOrDefault(0)
            }
        }
    }

    fun stop() {
        job?.cancel()
    }
}
