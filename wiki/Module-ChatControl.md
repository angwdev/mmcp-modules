# ChatControl module

Lets an agent check whether ChatControl's rules would block or rewrite a message, see if chat is muted or a player
is still a newcomer, and post into a channel. It also lets players talk to the in-game agent through a ChatControl
channel.

[ChatControl](https://modrinth.com/plugin/chatcontrol) by MineAcademy handles chat channels, filters, anti-spam
rules, mutes and newcomers. Install `mmcp-chatcontrol.jar` (module id `chatcontrol`) next to it. The settings are in
`plugins/MMCP-ChatControl/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `chatcontrol_query` | READ | Chat state and rule checks |
| `chatcontrol_edit` | WRITE | `send {channel, message}`: posts into a channel as the console. For plain broadcasts, MMCP's `chat_send` is simpler |

| `chatcontrol_query` action | Arguments | Returns |
|---|---|---|
| `status` | | Whether chat is globally muted |
| `channel` | `channel` | Whether the channel is installed |
| `newcomer` | `player` | Whether ChatControl treats the player as a newcomer |
| `check` | `player`, `message` | Whether ChatControl's rules would block or rewrite this message from that player. Nothing is sent |

`chatcontrol_edit` refuses messages with click actions; those need ADMIN.

## Example

```json
{"action": "check", "player": "Steve", "message": "buy cheap diamonds at example.net"}
```

## The agent's chat channel

MMCP can let players talk to the in-game agent through a chat channel (`agent.chat` in MMCP's config). With this
module, lines a player writes in that ChatControl channel go to the agent as if typed after `/agent`, once
ChatControl's own rules (anti-spam, filters) have run. If a rule hid the message, the agent ignores it. With
`agent.chat.private: true` in MMCP's config (the default), other players don't see the lines.

ChatControl puts players back into the channels they were in when they log in, in the same mode. Someone who logs
in still writing in the agent channel would send every chat line to the agent, so the module tells them how to
leave it (`agent-chat.remind-on-join`, next release).

If the channel doesn't exist in ChatControl yet, the module logs a line on startup. Add the channel to
ChatControl's channel list (see ChatControl's
[channel documentation](https://mineacademy.org/docs/chatcontrol/channels)) and reload ChatControl. MMCP's
in-game agent guide (`docs/AGENT.md` in the [mmcp repository](https://github.com/angwdev/mmcp)) has a ready channel
definition and the permissions players need. `/mmcp modules` and `mmcp_catalog` show `agent_chat` and whether the
channel is installed.

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `messages.max-length` | 500 | 1 to 10000 | Longest message `send` sends and `check` tests |
| `agent-chat.remind-on-join` (next release) | true | | Remind players who log in still writing in the agent channel |

## Notes

Tools that name a player fail with `BUSY` until ChatControl has loaded that player's data. Retry shortly.
