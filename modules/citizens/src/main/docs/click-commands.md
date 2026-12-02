# Click commands

Official page: <https://wiki.citizensnpcs.co/NPC_Commands>.

A click command is a command line stored on an NPC. Citizens runs it when a player clicks the NPC with
the right hand (or left, or either). `<p>` in the line becomes the clicking player's name, `<id>` the
NPC's id and `<player_uuid>` the player's UUID.

Placeholders that become free text are refused: `<npc>` (the NPC's name), `<owner>`, `<random_npc>`,
`<world>`, `<random_world_player>` and PlaceholderAPI's `%...%` (other than `%player%`). Citizens fills
them in when a player clicks, long after the line was checked, and a name such as `op Steve` would then
be the command that runs.

## Who runs it

| `as` | Runs as | Power |
|---|---|---|
| `player` | the clicking player | only what that player may do |
| `op` | the clicking player, made operator for that one command | everything |
| `server` | the console | everything |

## Why the tool is ADMIN

A stored command runs later, every time someone clicks, with the power above. A WRITE-tier client
could otherwise plant `op <p>` behind a friendly-looking NPC. So `npc_commands`:

1. is ADMIN tier: live servers capped at WRITE do not offer it;
2. checks every line against MMCP's command policy (`commands:` in MMCP's config.yml) when it is added;
3. for `op` and `server` lines, also requires the command to be on `commands.allowlist`, whatever the
   policy mode;
4. is two-step: the first call answers with what would run, as whom, on which click, and a
   `confirm_token`.

Examples:

- A warp NPC: `{action: "add", id: 3, command: "warp spawn", as: "player"}`. Players need the warp
  permission themselves.
- A daily reward: `{action: "add", id: 3, command: "give <p> bread 3", as: "server", cooldown_seconds: 86400}`.
  This needs `give` on the allowlist.

`npc_query get` lists an NPC's click commands with their `command_id`, and `remove` takes that id.
