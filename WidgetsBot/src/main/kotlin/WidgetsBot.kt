import dev.inmo.kslog.common.KSLog
import dev.inmo.kslog.common.LogLevel
import dev.inmo.kslog.common.defaultMessageFormatter
import dev.inmo.kslog.common.setDefaultKSLog
import dev.inmo.tgbotapi.bot.TelegramBot
import dev.inmo.tgbotapi.bot.exceptions.MessageIsNotModifiedException
import dev.inmo.tgbotapi.extensions.api.answers.answerInlineQuery
import dev.inmo.tgbotapi.extensions.api.answers.answerWidgetQuery
import dev.inmo.tgbotapi.extensions.api.edit.caption.editMessageCaption
import dev.inmo.tgbotapi.extensions.api.edit.widgets.editMessageWidgetData
import dev.inmo.tgbotapi.extensions.api.edit.widgets.editSharedWidgetData
import dev.inmo.tgbotapi.extensions.api.send.reply
import dev.inmo.tgbotapi.extensions.api.send.sendSharedWidget
import dev.inmo.tgbotapi.extensions.api.send.sendWidget
import dev.inmo.tgbotapi.extensions.behaviour_builder.telegramBotWithBehaviourAndLongPolling
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onAnyInlineQuery
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onCommand
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onSharedWidgetQuery
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onWidgetQuery
import dev.inmo.tgbotapi.extensions.utils.contentMessageOrNull
import dev.inmo.tgbotapi.extensions.utils.fromUserMessageOrNull
import dev.inmo.tgbotapi.extensions.utils.widgetContentOrNull
import dev.inmo.tgbotapi.types.InlineQueries.InlineQueryResult.InlineQueryResultArticle
import dev.inmo.tgbotapi.types.InlineQueries.InputMessageContent.InputSharedWidgetMessageContent
import dev.inmo.tgbotapi.types.InlineQueries.InputMessageContent.InputWidgetMessageContent
import dev.inmo.tgbotapi.types.InlineQueryId
import dev.inmo.tgbotapi.types.ReplyInfo
import dev.inmo.tgbotapi.types.UserId
import dev.inmo.tgbotapi.types.chat.ChatType
import dev.inmo.tgbotapi.types.widgets.Widget
import dev.inmo.tgbotapi.types.widgets.WidgetId
import dev.inmo.tgbotapi.types.widgets.WidgetQuery
import dev.inmo.tgbotapi.types.widgets.WidgetQuerySource
import dev.inmo.tgbotapi.types.widgets.WidgetQueryType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

private suspend fun TelegramBot.handleWidgetQuery(query: WidgetQuerySource) {
    when (val type = query.type) {
        is WidgetQueryType.Data -> when (query.data) {
            "roll" -> rollDie(query)
            "wallet-card" -> answerWidgetQuery(query, type.walletCard?.let { card ->
                "Your profile wallet is ${card.address.value}. Balance in the smallest units: ${card.amount}."
            } ?: "No wallet card accompanied the request.")
            else -> answerWidgetQuery(query, "Unknown widget action.")
        }
        is WidgetQueryType.SignData -> answerWidgetQuery(
            query, "Received ${type.signData.length} characters of signature data from wallet ${type.wallet.address.value}."
        )
        is WidgetQueryType.SentTransaction -> answerWidgetQuery(
            query, "Wallet ${type.wallet.address.value} reported message hash ${type.msgHash}."
        )
    }
}

private suspend fun TelegramBot.rollDie(query: WidgetQuerySource) {
    val roll = Random.nextInt(1, 7).toString()
    answerWidgetQuery(query, "You rolled $roll.")

    val widgetId = query.widgetId
    val original = query as? WidgetQuery
    val inlineMessageId = original?.inlineMessageId
    val chat = original?.chat
    val messageId = original?.messageId
    try {
        when {
            widgetId != null -> editSharedWidgetData(widgetId, publicData = roll, cacheTime = 5)
            inlineMessageId != null -> editMessageWidgetData(inlineMessageId, chatData = roll)
            chat != null && messageId != null -> editMessageWidgetData(chat, messageId, chatData = roll)
        }
    } catch (_: MessageIsNotModifiedException) {
        // Two consecutive rolls can have the same value. The widget already shows it.
    }
}

suspend fun main(vararg args: String) {
    val botToken = requireNotNull(args.firstOrNull()) { "Pass the bot token as the first argument." }
    val isTestServer = "testServer" in args
    if ("debug" in args) {
        setDefaultKSLog(
            KSLog { level: LogLevel, tag: String?, message: Any, throwable: Throwable? ->
                println(defaultMessageFormatter(level, tag, message, throwable))
            }
        )
    }
    val dieHtml = checkNotNull(Thread.currentThread().contextClassLoader.getResource("die.html")).readText()
    val messageDie = InputWidgetMessageContent(
        html = dieHtml,
        chatData = "No rolls yet",
        allowQueries = true,
        text = "Roll this die to update its last roll in this message."
    )
    val inlineDie = InlineQueryResultArticle(
        id = InlineQueryId("die"),
        title = "Roll a die",
        inputMessageContent = messageDie
    )
    val lastSharedDieByUser = ConcurrentHashMap<UserId, WidgetId>()

    telegramBotWithBehaviourAndLongPolling(
        botToken,
        CoroutineScope(Dispatchers.IO),
        testServer = isTestServer
    ) {
        onCommand("start") {
            reply(it, "Use /widget for one die, /sharedwidget for two linked dice, or reply to a widget with /widgetinfo.")
        }
        onCommand("widget") { message ->
            sendWidget(message.chat, messageDie)
        }
        onCommand("sharedwidget") { message ->
            val first = sendWidget(
                message.chat,
                html = dieHtml,
                publicData = "No rolls yet",
                allowQueries = true,
                isShared = true,
                text = "This die shares its last roll with every copy."
            )
            val widgetId = checkNotNull(first.content.widget.id) { "Telegram did not return a shared widget ID." }
            sendSharedWidget(message.chat, widgetId, text = "Roll here and watch the other message update.")
            editMessageCaption(first, "Both dice are ready. Roll either copy to update the shared result.")
            message.fromUserMessageOrNull()?.user?.id?.let { userId -> lastSharedDieByUser[userId] = widgetId }
        }
        onCommand("widgetinfo") { message ->
            val widget = when (val source = message.replyInfo) {
                is ReplyInfo.Internal -> source.message.contentMessageOrNull()?.content?.widgetContentOrNull()?.widget
                is ReplyInfo.External.Content -> source.content as? Widget
                else -> null
            }
            val description = if (widget == null) {
                "Reply to a widget message with /widgetinfo."
            } else {
                "Widget ID: ${widget.id?.string ?: "no shared ID"}. Size: ${widget.width ?: "auto"} × ${widget.height ?: "auto"}."
            }
            reply(message, description)
        }
        onAnyInlineQuery { query ->
            val results = if (isTestServer && query.chatType != ChatType.Channel) {
                buildList {
                    add(inlineDie)
                    lastSharedDieByUser[query.from.id]?.let { id ->
                        add(InlineQueryResultArticle(
                            id = InlineQueryId("shared-die"),
                            title = "Roll your shared die",
                            inputMessageContent = InputSharedWidgetMessageContent(
                                widgetId = id, text = "This die shares the last roll with your original."
                            )
                        ))
                    }
                }
            } else {
                emptyList()
            }
            answerInlineQuery(query, results, cachedTime = 0, isPersonal = true)
        }

        onWidgetQuery { handleWidgetQuery(it) }
        onSharedWidgetQuery { handleWidgetQuery(it) }
    }.second.join()
}
