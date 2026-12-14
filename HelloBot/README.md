# HelloBot

HelloBot is a small long-polling example that greets the chat or sender when a
message addresses the bot by username.

## Trigger and replies

The bot greets messages whose text contains its primary username or an active alias
returned by `getMe`. The match includes the leading `@` and ignores case.

- In a private chat, it replies with a MarkdownV2 text mention of the user.
- In a group or supergroup, it greets the group and links its title to a public
  username or invite link when one is available.
- For a message sent to a group on behalf of a channel, it greets the sender
  channel instead.
- In a channel, it greets the channel and includes the sender chat when Telegram
  supplies one.
- In a business chat, it mentions the underlying private-chat user.

Every received update is also printed to standard output for demonstration and
debugging.

## Setup

1. Create a bot with BotFather and keep its token private.
2. Add the bot to each chat where it should respond. Explicit username mentions
   work with Telegram's normal group privacy mode.
3. For channel posts, make the bot a channel administrator and allow it to post
   messages. Admin access may also make a private group invite link available;
   otherwise the group reply falls back to an unlinked title.

## Run

From the repository root, pass the token as the first positional argument:

```bash
./gradlew :HelloBot:run --args="BOT_TOKEN"
```

Pass `groupPrivacy` after the token to allow users to add the bot to groups and enable
Telegram's group privacy mode. The example calls `setMySettings(canJoinGroups = true,
canReadAllGroupMessages = false)`. Telegram saves both settings. Running with only the
token reads the bot's existing profile and starts long polling.

## Choosing bot settings

Each call to `setMySettings` updates the supplied parameters. Arguments from several rows can be
combined in the same call. [Telegram bot settings](https://core.telegram.org/bots/api#setmysettings)

| Capability | Kotlin arguments to `setMySettings` |
| --- | --- |
| Let users add the bot to groups with privacy mode enabled | `canJoinGroups = true, canReadAllGroupMessages = false` |
| Enable inline search, set its prompt, and skip the location prompt | `supportsInlineQueries = true, inlineQueryPlaceholder = "Search articles", needsInlineQueryLocation = false` |
| Receive about one in ten chosen inline results | `inlineFeedbackShareDenominator = InlineFeedbackShareDenominator.OneInTen` |
| Show topics in the private chat sidebar and let users create topics | `hasTopicsEnabled = true, hasTopicSidebar = true, allowsUsersToCreateTopics = true` |
| Select how button callbacks identify a message | `callbackQueryMode = CallbackQueryMode.Auto` |
| Accept business connections | `canConnectToBusiness = true` |
| Allow creation of bots managed by this bot | `canManageBots = true` |
| Accept queries from chats the bot has not joined | `supportsGuestQueries = true` |
| Allow assigning the bot to process join requests | `supportsJoinRequestQueries = true` |
| Allow messages between bots | `canCommunicateWithBots = true` |
