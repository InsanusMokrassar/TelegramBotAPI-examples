import dev.inmo.kslog.common.*
import dev.inmo.micro_utils.coroutines.subscribeLoggingDropExceptions
import dev.inmo.micro_utils.coroutines.subscribeSafelyWithoutExceptions
import dev.inmo.micro_utils.ktor.server.createKtorServer
import dev.inmo.tgbotapi.extensions.api.answers.answerInlineQuery
import dev.inmo.tgbotapi.extensions.api.bot.getMe
import dev.inmo.tgbotapi.extensions.api.bot.setMyCommands
import dev.inmo.tgbotapi.extensions.api.savePreparedKeyboardButton
import dev.inmo.tgbotapi.extensions.api.send.reply
import dev.inmo.tgbotapi.extensions.api.send.send
import dev.inmo.tgbotapi.extensions.api.set.setUserEmojiStatus
import dev.inmo.tgbotapi.extensions.api.telegramBot
import dev.inmo.tgbotapi.extensions.behaviour_builder.buildBehaviourWithLongPolling
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onBaseInlineQuery
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onCommand
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onUnhandledCommand
import dev.inmo.tgbotapi.extensions.behaviour_builder.triggers_handling.onWriteAccessAllowed
import dev.inmo.tgbotapi.types.message.ChatEvents.forum.WriteAccessAllowed
import dev.inmo.tgbotapi.extensions.utils.types.buttons.inlineKeyboard
import dev.inmo.tgbotapi.extensions.utils.types.buttons.replyKeyboard
import dev.inmo.tgbotapi.extensions.utils.types.buttons.webAppButton
import dev.inmo.tgbotapi.requests.answers.InlineQueryResultsButton
import dev.inmo.tgbotapi.types.*
import dev.inmo.tgbotapi.types.InlineQueries.InlineQueryResult.InlineQueryResultArticle
import dev.inmo.tgbotapi.types.InlineQueries.InputMessageContent.InputTextMessageContent
import dev.inmo.tgbotapi.types.buttons.KeyboardButtonRequestManagedBot
import dev.inmo.tgbotapi.types.buttons.PreparedKeyboardButton
import dev.inmo.tgbotapi.types.buttons.PreparedKeyboardButtonId
import dev.inmo.tgbotapi.types.buttons.reply.requestManagedBotReplyButton
import dev.inmo.tgbotapi.types.webapps.WebAppInfo
import dev.inmo.tgbotapi.utils.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.http.content.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Starts the static Web App server and long-polling bot.
 *
 * The first element of [args] must be the bot token and the second the public Web
 * App URL used in Telegram buttons. The optional third element is parsed as the
 * listening port and defaults to `8080`. Exact `debug` and `testServer` values
 * enable diagnostic logging and Telegram's test environment, respectively.
 * Production JS output is served when present, otherwise development output.
 */
@OptIn(PreviewFeature::class)
suspend fun main(vararg args: String) {
    val telegramBotAPIUrlsKeeper = TelegramAPIUrlsKeeper(
        args.first(),
        testServer = args.any { it == "testServer" }
    )
    val isDebug = args.any { it == "debug" }

    if (isDebug) {
        setDefaultKSLog(
            KSLog { level: LogLevel, tag: String?, message: Any, throwable: Throwable? ->
                println(defaultMessageFormatter(level, tag, message, throwable))
            }
        )
    }
    val initiationLogger = KSLog("Initialization")

    val bot = telegramBot(telegramBotAPIUrlsKeeper)
    val usersToButtonsMap = mutableMapOf<UserId, PreparedKeyboardButtonId>()
    createKtorServer(
        "0.0.0.0",
        args.getOrNull(2) ?.toIntOrNull() ?: 8080
    ) {
        routing {
            val baseJsFolder = File("WebApp/build/dist/js/")
            val prodSubFolder = File(baseJsFolder, "productionExecutable")
            val devSubFolder = File(baseJsFolder, "developmentExecutable")

            val staticFolder = when {
                prodSubFolder.exists() -> {
                    initiationLogger.i("Folder for static is ${prodSubFolder.absolutePath}")
                    prodSubFolder
                }
                devSubFolder.exists() -> {
                    initiationLogger.i("Folder for static is ${devSubFolder.absolutePath}")
                    devSubFolder
                }
                else -> error("""
                    Unable to detect any folder with static. Current working directory: ${File("").absolutePath}.
                    Searched paths:
                    * ${prodSubFolder.absolutePath}
                    * ${devSubFolder.absolutePath}
                """.trimIndent())
            }

            staticFiles("", staticFolder) {
                default("${staticFolder.absolutePath}${File.separator}index.html")
            }
            post("inline") {
                val requestBody = call.receiveText()
                val queryId = call.parameters[webAppQueryIdField] ?.let(::InlineQueryId) ?: error("$webAppQueryIdField should be presented")

                bot.answerInlineQuery(queryId, listOf(InlineQueryResultArticle(queryId, "Result", InputTextMessageContent(requestBody))))
                call.respond(HttpStatusCode.OK)
            }
            post("check") {
                val requestBody = call.receiveText()
                val webAppCheckData = Json.decodeFromString(WebAppDataWrapper.serializer(), requestBody)

                val isSafe = telegramBotAPIUrlsKeeper.checkWebAppData(webAppCheckData.data, webAppCheckData.hash)

                call.respond(HttpStatusCode.OK, isSafe.toString())
            }
            post("setCustomEmoji") {
                val requestBody = call.receiveText()
                val webAppCheckData = Json.decodeFromString(WebAppDataWrapper.serializer(), requestBody)

                val isSafe = telegramBotAPIUrlsKeeper.checkWebAppData(webAppCheckData.data, webAppCheckData.hash)
                val rawUserId = call.parameters[userIdField] ?.toLongOrNull() ?.let(::RawChatId) ?: error("$userIdField should be presented as long value")

                val set = if (isSafe) {
                    runCatching {
                        bot.setUserEmojiStatus(
                            UserId(rawUserId),
                            CustomEmojiIdToSet
                        )
                    }.getOrElse { false }
                } else {
                    false
                }

                call.respond(HttpStatusCode.OK, set.toString())
            }
            post("getPreparedKeyboardButtonId") {
                val requestBody = call.receiveText()
                val webAppCheckData = Json.decodeFromString(WebAppDataWrapper.serializer(), requestBody)

                val isSafe = telegramBotAPIUrlsKeeper.checkWebAppData(webAppCheckData.data, webAppCheckData.hash)
                val rawUserId = call.parameters[userIdField] ?.toLongOrNull() ?.let(::RawChatId) ?: error("$userIdField should be presented as long value")

                if (isSafe) {
                    val buttonId = usersToButtonsMap[UserId(rawUserId)]
                    if (buttonId == null) {
                        call.respond(HttpStatusCode.NoContent)
                    } else {
                        call.respond(HttpStatusCode.OK, buttonId.string)
                    }
                } else {
                    call.respond(HttpStatusCode.Forbidden)
                }
            }
        }
    }.start(false)

    bot.buildBehaviourWithLongPolling(
        defaultExceptionsHandler = { it.printStackTrace() }
    ) {
        onCommand("reply_markup") {
            reply(
                it,
                "Button",
                replyMarkup = replyKeyboard(resizeKeyboard = true, oneTimeKeyboard = true) {
                    row {
                        webAppButton("Open WebApp", WebAppInfo(args[1]))
                    }
                }

            )
        }
        onCommand("inline") {
            reply(
                it,
                "Button",
                replyMarkup = inlineKeyboard {
                    row {
                        webAppButton("Open WebApp", WebAppInfo(args[1]))
                    }
                },
                linkPreviewOptions = LinkPreviewOptions.Small(
                    args[1],
                    showAboveText = false
                )
            )
        }
        onCommand("attachment_menu") {
            reply(
                it,
                "Button",
                replyMarkup = inlineKeyboard {
                    row {
                        webAppButton("Open WebApp", WebAppInfo(args[1]))
                    }
                },
                linkPreviewOptions = LinkPreviewOptions.Large(
                    args[1],
                    showAboveText = true
                )
            )
        }
        onCommand("prepareKeyboard") {
            val preparedKeyboardButton = savePreparedKeyboardButton(
                userId = it.chat.id.toChatId(),
                button = requestManagedBotReplyButton(
                    text = "Saved sample button",
                    requestManagedBot = KeyboardButtonRequestManagedBot(
                        requestId = preparedSampleKeyboardRequestId,
                        suggestedName = "Saved sample button bot",
                        suggestedUsername = Username.prepare("saved_sample_button_bot")
                    )
                )
            )
            usersToButtonsMap[it.chat.id.toChatId()] = preparedKeyboardButton.id
        }
        onBaseInlineQuery {
            answerInlineQuery(
                it,
                button = InlineQueryResultsButton.invoke(
                    "Open webApp",
                    WebAppInfo(args[1])
                )
            )
        }
        onUnhandledCommand {
            reply(
                it,
                buildEntities {
                    +"Use " + botCommand("inline") + " to get inline web app button\n"
                    +"Use " + botCommand("reply_markup") + " to get reply markup web app button\n"
                }
            )
        }
        onWriteAccessAllowed { message ->
            when (val event = message.chatEvent) {
                is WriteAccessAllowed.FromWebAppLink -> send(message.chat, "Write access granted through ${event.webAppName}.")
                WriteAccessAllowed.FromAttachmentMenu -> send(message.chat, "Write access granted through the attachment menu.")
                else -> Unit
            }
        }
        setMyCommands(
            BotCommand("reply_markup", "Use to get reply markup keyboard with web app trigger"),
            BotCommand("inline", "Use to get inline keyboard with web app trigger"),
        )
        allUpdatesFlow.subscribeLoggingDropExceptions(this) {
            println(it)
        }
        println(getMe())
    }.join()
}
