import dev.inmo.micro_utils.coroutines.subscribeLoggingDropExceptions
import dev.inmo.tgbotapi.extensions.api.bot.getMe
import dev.inmo.tgbotapi.extensions.api.bot.setMySettings
import dev.inmo.tgbotapi.extensions.api.chat.get.getChat
import dev.inmo.tgbotapi.extensions.api.send.reply
import dev.inmo.tgbotapi.extensions.behaviour_builder.telegramBotWithBehaviourAndLongPolling
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onContentMessage
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onMentionWithAnyContent
import dev.inmo.tgbotapi.extensions.utils.extensions.raw.sender_chat
import dev.inmo.tgbotapi.extensions.utils.extensions.raw.text
import dev.inmo.tgbotapi.extensions.utils.formatting.linkMarkdownV2
import dev.inmo.tgbotapi.extensions.utils.formatting.textMentionMarkdownV2
import dev.inmo.tgbotapi.extensions.utils.ifFromChannelGroupContentMessage
import dev.inmo.tgbotapi.types.chat.*
import dev.inmo.tgbotapi.types.message.MarkdownV2
import dev.inmo.tgbotapi.utils.PreviewFeature
import dev.inmo.tgbotapi.utils.extensions.escapeMarkdownV2Common
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Starts HelloBot with long polling and logs every received update.
 *
 * Content messages are handled when their text contains the bot's full
 * username. The reply varies for private, group, channel, and business chats.
 *
 * @param args the bot token followed by the optional `groupPrivacy` flag
 * @throws NoSuchElementException when no bot token is supplied
 */
@OptIn(PreviewFeature::class)
suspend fun main(vararg args: String) {
    val botToken = args.first()

    telegramBotWithBehaviourAndLongPolling(botToken, CoroutineScope(Dispatchers.IO)) {
        if ("groupPrivacy" in args) {
            setMySettings(canJoinGroups = true, canReadAllGroupMessages = false)
        }
        val me = getMe()
        val usernames = listOfNotNull(me.username) + me.activeUsernames
        onContentMessage(
            initialFilter = { message ->
                usernames.any { message.text?.contains(it.full, ignoreCase = true) == true }
            }
        ) { message ->
            val answerText = when (val chat = message.chat) {
                is PreviewChannelChat -> {
                    val sender = message.sender_chat
                    val answer = "Hi everybody in this channel \"${chat.title}\"" + if (sender != null) {
                        " and you, " + when (sender) {
                            is BusinessChat -> "business chat (wat) ${sender.original}"
                            is PrivateChat -> "${sender.lastName} ${sender.firstName}"
                            is GroupChat -> "group ${sender.title}"
                            is ChannelChat ->  "channel ${sender.title}"
                            is UnknownChatType -> "wat chat (${sender})"
                        }
                    } else {
                        ""
                    }
                    reply(message, answer.escapeMarkdownV2Common(), MarkdownV2)
                    return@onContentMessage
                }
                is PreviewPrivateChat -> {
                    reply(message, "Hi, " + "${chat.firstName} ${chat.lastName}".textMentionMarkdownV2(chat.id), MarkdownV2)
                    return@onContentMessage
                }
                is PreviewGroupChat -> {
                    message.ifFromChannelGroupContentMessage<Unit> {
                        val answer = "Hi, ${it.senderChat.title}"
                        reply(message, answer, MarkdownV2)
                        return@onContentMessage
                    }
                    "Oh, hi, " + when (chat) {
                        is SupergroupChat -> (chat.username ?.username ?: getChat(chat).inviteLink) ?.let {
                            chat.title.linkMarkdownV2(it)
                        } ?: chat.title
                        else -> bot.getChat(chat).inviteLink ?.let {
                            chat.title.linkMarkdownV2(it)
                        } ?: chat.title
                    }
                }
                is PreviewBusinessChat -> {
                    reply(message, "Hi, " + "${chat.original.firstName} ${chat.original.lastName} (as business chat :) )".textMentionMarkdownV2(chat.original.id), MarkdownV2)
                    return@onContentMessage
                }
                is UnknownChatType -> "Unknown :(".escapeMarkdownV2Common()
            }
            reply(
                message,
                answerText,
                MarkdownV2
            )
        }
        allUpdatesFlow.subscribeLoggingDropExceptions(this) { println(it) }
    }.second.join()
}
