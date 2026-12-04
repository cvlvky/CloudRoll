package com.cvlvky.cloudroll.tg

import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessagePhoto
import dev.g000sha256.tdl.dto.InputPhoto
import dev.g000sha256.tdl.dto.TextEntity

/** How sending went: how many went, and how many couldn't (chats that don't allow forwarding). */
data class SendOutcome(val sent: Int, val failed: Int, val error: String? = null)

/** Sending to your chats: forwarding photos and videos, and sending an edited photo. */
object TgSend {

    /**
     * Forwards [items] to [toChatId], a hundred at a time per chat. With [asCopy] they arrive without
     * "Forwarded from". Items from chats that don't allow saving can't be forwarded and are counted
     * as failed.
     */
    suspend fun forward(items: List<TgMedia>, toChatId: Long, asCopy: Boolean): SendOutcome {
        val c = Tg.client ?: return SendOutcome(0, items.size, "Not connected to Telegram")
        val allowed = items.filter { it.canSave }
        var sent = 0
        var failed = items.size - allowed.size
        var error: String? = null
        for ((fromChat, list) in allowed.groupBy { it.chatId }) {
            // Telegram keeps the order of the ids it is given.
            for (chunk in list.sortedBy { it.messageId }.chunked(100)) {
                val r = c.forwardMessages(
                    chatId = toChatId,
                    fromChatId = fromChat,
                    messageIds = chunk.map { it.messageId }.toLongArray(),
                    options = null,
                    sendCopy = asCopy,
                    removeCaption = false,
                )
                when (r) {
                    is TdlResult.Success -> sent += chunk.size
                    is TdlResult.Failure -> {
                        failed += chunk.size
                        error = Tg.humanize(r.message)
                    }
                }
            }
        }
        return SendOutcome(sent, failed, error)
    }

    /** Sends a photo file from the phone to [chatId] (an edited photo). */
    suspend fun sendPhoto(chatId: Long, path: String, width: Int, height: Int, caption: String = ""): SendOutcome {
        val c = Tg.client ?: return SendOutcome(0, 1, "Not connected to Telegram")
        val content = InputMessagePhoto(
            photo = InputPhoto(
                photo = InputFileLocal(path = path),
                thumbnail = null,
                video = null,
                addedStickerFileIds = IntArray(0),
                width = width,
                height = height,
            ),
            caption = if (caption.isBlank()) null else FormattedText(text = caption, entities = emptyArray<TextEntity>()),
            showCaptionAboveMedia = false,
            selfDestructType = null,
            hasSpoiler = false,
        )
        return when (val r = c.sendMessage(chatId = chatId, inputMessageContent = content)) {
            is TdlResult.Success -> SendOutcome(1, 0)
            is TdlResult.Failure -> SendOutcome(0, 1, Tg.humanize(r.message))
        }
    }

    /** Saved Messages' chat id (your own chat), made on first use. */
    suspend fun savedMessagesChat(): Long? {
        val c = Tg.client ?: return null
        val me = Tg.me.value?.id ?: return null
        return (c.createPrivateChat(userId = me, force = false) as? TdlResult.Success)?.result?.id
    }
}
