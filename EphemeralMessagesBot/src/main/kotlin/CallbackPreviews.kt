import dev.inmo.tgbotapi.bot.TelegramBot
import dev.inmo.tgbotapi.extensions.api.answers.answer
import dev.inmo.tgbotapi.extensions.api.send.media.*
import dev.inmo.tgbotapi.extensions.api.send.send
import dev.inmo.tgbotapi.extensions.api.send.sendContact
import dev.inmo.tgbotapi.extensions.api.send.sendStaticLocation
import dev.inmo.tgbotapi.extensions.api.send.sendVenue
import dev.inmo.tgbotapi.extensions.behaviour_builder.BehaviourContext
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onCommand
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onDataCallbackQuery
import dev.inmo.tgbotapi.extensions.utils.fromUserMessageOrNull
import dev.inmo.tgbotapi.extensions.utils.types.buttons.dataButton
import dev.inmo.tgbotapi.extensions.utils.types.buttons.flatInlineKeyboard
import dev.inmo.tgbotapi.types.UserId
import dev.inmo.tgbotapi.types.message.abstracts.ContentMessage
import dev.inmo.tgbotapi.types.message.content.*
import dev.inmo.tgbotapi.types.queries.callback.DataCallbackQuery
import dev.inmo.tgbotapi.types.queries.callback.InaccessibleMessageDataCallbackQuery
import dev.inmo.tgbotapi.types.queries.callback.InlineMessageIdDataCallbackQuery
import dev.inmo.tgbotapi.types.queries.callback.MessageDataCallbackQuery
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private typealias SendPreview = suspend TelegramBot.(DataCallbackQuery) -> Unit

private fun previewFor(content: MessageContent): SendPreview? = when (content) {
    is TextContent -> { query -> send(query.id, content.text) }
    is ContactContent -> { query -> sendContact(query.id, content.contact) }
    is StaticLocationContent -> { query -> sendStaticLocation(query.id, content.location) }
    is VenueContent -> { query -> sendVenue(query.id, content.venue) }
    is AnimationContent -> { query -> sendAnimation(query.id, content.media.fileId, spoilered = content.spoilered) }
    is AudioContent -> { query -> sendAudio(query.id, content.media.fileId) }
    is DocumentContent -> { query -> sendDocument(query.id, content.media.fileId) }
    is LivePhotoContent -> { query -> sendLivePhoto(query.id, content.media, spoilered = content.spoilered) }
    is PhotoContent -> { query -> sendPhoto(query.id, content.media.fileId, spoilered = content.spoilered) }
    is StickerContent -> { query -> sendSticker(query.id, content.media.fileId) }
    is VideoContent -> { query -> sendVideo(query.id, content.media.fileId, spoilered = content.spoilered) }
    is VideoNoteContent -> { query -> sendVideoNote(query.id, content.media.fileId) }
    is VoiceContent -> { query -> sendVoice(query.id, content.media.fileId) }
    else -> null
}

private data class Preview(val buttonData: String, val send: SendPreview, val created: TimeMark)

// Inline-mode callbacks carry no source message. Keep the latest selection for each requester.
private class PendingPreviews {
    private val byUser = LinkedHashMap<UserId, Preview>()

    @Synchronized
    fun store(user: UserId, send: SendPreview): String {
        byUser.remove(user)
        if (byUser.size >= 64) byUser.remove(byUser.keys.first())
        val buttonData = "preview:${UUID.randomUUID()}"
        byUser[user] = Preview(buttonData, send, TimeSource.Monotonic.markNow())
        return buttonData
    }

    @Synchronized
    fun take(query: DataCallbackQuery): SendPreview? {
        val preview = byUser[query.from.id] ?: return null
        if (preview.buttonData != query.data) return null
        byUser.remove(query.from.id)
        return preview.send.takeIf { preview.created.elapsedNow() < 5.minutes }
    }
}

internal fun BehaviourContext.registerCallbackPreviews() {
    val previews = PendingPreviews()
    onCommand("ephemeral_preview") { command ->
        val userId = command.fromUserMessageOrNull()?.user?.id ?: return@onCommand
        val source = command.replyTo as? ContentMessage<*>
        if (source == null || source.fromUserMessageOrNull()?.user?.id != userId || source.hasProtectedContent) {
            send(command.chat.id, "Send a message, then reply to your own unprotected message with /ephemeral_preview.")
            return@onCommand
        }
        val action = previewFor(source.content)
        if (action == null) {
            send(command.chat.id, "Choose text, a contact, a static location, a venue or a single media file.")
            return@onCommand
        }
        val buttonData = previews.store(userId, action)
        send(command.chat.id, "Tap to receive a private preview of your selected message.", replyMarkup = flatInlineKeyboard {
            dataButton("Show my preview", buttonData)
        })
    }

    onDataCallbackQuery(initialFilter = { it.data.startsWith("preview:") }) { query ->
        val action = previews.take(query)
        if (action == null) {
            answer(query, "Reply to your own message with /ephemeral_preview for a fresh button.")
            return@onDataCallbackQuery
        }
        val source = when (query) {
            is MessageDataCallbackQuery -> "accessible message"
            is InaccessibleMessageDataCallbackQuery -> "inaccessible message"
            is InlineMessageIdDataCallbackQuery -> "inline message ID"
        }
        try {
            action(query)
        } finally {
            answer(query, "Callback source: $source")
        }
    }
}
