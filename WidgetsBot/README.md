# WidgetsBot

WidgetsBot sends an interactive die inside a Telegram message. Tap **Roll a die** to get a private answer with your result. The bot also saves the number in the widget so anyone viewing that message can see the last roll.

## Run

Create a bot with BotFather and open its private chat in a Telegram client that supports widgets. From the repository root, run the long-polling bot with its token. [BotFather](https://t.me/BotFather)

```bash
./gradlew :WidgetsBot:run --args="<BOT_TOKEN>"
```

The optional `debug` argument enables diagnostic logging. Telegram documents a production rollout in private bot chats. Production widget messages have protected content and cannot be forwarded. Groups, forwarding and inline widget results require a widget-capable test client and a test-server account and bot token. Add `testServer` after the token. [Test account setup](https://core.telegram.org/bots/features#creating-a-bot-in-the-test-environment) · [Widget availability](https://core.telegram.org/bots/widgets#availability)

## Try the widgets

| Command | What to try |
| --- | --- |
| `/start` | Show the widget commands. |
| `/widget` | Send a die and tap it. Send a second one to see that each message keeps its own last roll in `chatData`. |
| `/sharedwidget` | Send two messages showing the same die. Tap either one and watch both last-roll values change to match. On the test server, forward one and roll it from the forward. |
| `/widgetinfo` | Reply to a widget message with this command to see its shared ID (if present) and dimensions. To inspect an external reply, use Telegram's **Reply in Another Chat** on an unprotected test-server widget and send the command in a chat with the bot. |

`sendWidget` creates the shared die with `isShared = true` and `allowQueries = true`. The bot passes the returned `widget.id` to `sendSharedWidget`. Once the second message exists, the bot calls `editMessageCaption` with the original typed `WidgetContent` message to mark both dice ready.

For a same-chat reply, `/widgetinfo` reads `WidgetContent.widget` from the source message. For a cross-chat reply, the Bot API can supply the widget directly as the content of `ReplyInfo.External`. The command displays metadata in either case.

In test groups, `can_send_other_messages` covers widgets in the default `ChatPermissions` and in an individual `ChatMemberRestricted` restriction. To try an individual permission, use the **Send other messages** toggle in [RightsChangerBot](../RightsChangerBot/README.md). Telegram rejects `copyMessage` for a widget and skips widget messages in `copyMessages`. To resend a shared die created by this bot, use the saved widget ID as in `/sharedwidget`. [Chat permissions](https://core.telegram.org/bots/api#chatpermissions) · [Copying messages](https://core.telegram.org/bots/api#copymessages)

## Kotlin send and reply overloads

Inside a command handler, either widget input can be sent to a chat or used to reply to the command.
Here `widget` is an `InputWidgetMessageContent` and `shared` is an `InputSharedWidgetMessageContent`
constructed from the ID returned by Telegram.

```kotlin
send(command.chat.id, widget)
reply(command, widget)
send(command.chat.id, shared)
reply(command, shared)
```

## Inline results

Enable inline mode with BotFather's `/setinline` on the test server. In a private chat or group, type `@your_bot_username` followed by a space. **Roll a die** creates an independent die with `InputWidgetMessageContent`. First run `/sharedwidget` as an identified user to also get **Roll your shared die**. That result uses `InputSharedWidgetMessageContent` with the ID returned for your last shared die. The bot keeps one ID per user in memory until restart and requests a personal, uncached inline answer. [Telegram inline setup](https://core.telegram.org/bots/inline) · [Inline widgets](https://core.telegram.org/bots/widgets#inline-mode-widgets)

## Button requests

A tap in a bot-sent or inline message reaches `onWidgetQuery`. A tap in a forward of the shared die reaches `onSharedWidgetQuery`. The bot calls `answerWidgetQuery` for the tapping viewer, then writes the roll with `editMessageWidgetData` using either the chat and message IDs or the inline message ID. For a shared die it calls `editSharedWidgetData` with the widget ID. Open copies call `watchPublicData()` to refresh on Telegram's polling interval. The example requests a five-second interval when saving a shared roll. [Telegram widget guide](https://core.telegram.org/bots/widgets#requests-to-the-bot)

Wallet-capable clients show two additional buttons. **Show my wallet card** sends a `Data` query with `{ wallet: true }`. The bot reads the optional `walletCard` and returns the profile address and balance to the tapping viewer. Telegram can create a profile wallet when a user requests a wallet card. **Sign sample text** asks the wallet to sign the literal text `WidgetsBot sample signature`. The `SignData` handler acknowledges the signing wallet address and the size of the signature data.

The same handler accepts `SentTransaction` notifications from a transaction-enabled widget owned by the bot. It returns the reporting wallet address and message hash. The die's buttons do not initiate transfers. Signature acknowledgements and transaction notifications do not authenticate a user or confirm settlement. An application making those decisions must verify the signature and key ownership or check the transaction outcome on-chain. [Wallet requests](https://core.telegram.org/bots/widgets#payments-with-the-wallet)
