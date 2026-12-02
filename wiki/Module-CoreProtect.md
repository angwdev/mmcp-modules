# CoreProtect module

Lets an agent find out who broke, placed or took what around a spot and when, search chat, commands, signs, logins
and name changes, and roll back or restore logged changes within a set radius. It also makes MMCP's own block
changes show up in CoreProtect, so they can be looked up and rolled back like anyone else's.

[CoreProtect](https://modrinth.com/plugin/coreprotect) logs block changes, container transactions, item movements, chat, commands
and sessions to a database, and can roll changes back. Install `mmcp-coreprotect.jar` (module id `coreprotect`) next
to it. The module needs CoreProtect API v13 or newer, with the API enabled in CoreProtect's config; otherwise
MMCP lists the module as `INCOMPATIBLE`. The settings are in `plugins/MMCP-CoreProtect/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `coreprotect_query` | READ | Looks up who changed what and when |
| `coreprotect_rollback` | DESTRUCTIVE, long-running | Rolls back or restores logged changes around a point. Two-step: the preview counts the matching changes and says by whom |

Both tools share these filters: `world?`, `x`, `y`, `z`, `radius` (0 is that exact block), `users`,
`exclude_users`, `blocks` and `exclude_blocks`.

Every `coreprotect_query` action looks back `time_seconds` from now (one day by default). Results are paged with
`limit` and `page`, newest first.

| `coreprotect_query` action | Arguments | Returns |
|---|---|---|
| `block` | `x`, `y`, `z`, `radius?`, `users?`, `blocks?`, `block_actions?` (break, place, interaction) | Block history |
| `container` | `x`, `y`, `z`, `radius?`, `users?` | Items added to and removed from containers |
| `item` | `users?`, `item_actions?` (drop, pickup, throw, ...) | Item movements |
| `chat`, `command` | `users?`, `text_starts?` (prefixes of at least 3 characters) | Messages (untrusted text) |
| `sign` | `x`, `y`, `z`, `radius?` | Sign edits (untrusted text) |
| `session` | `users` | Logins and logouts (no IP addresses) |
| `username` | `users` | A player's name history |

`coreprotect_rollback` takes `mode` (`rollback` or `restore`), `time_seconds`, `x`, `y`, `z` and `radius`, all
required, plus the optional filters. Actors that aren't players start with `#`: for example `#tnt`, `#fire`, or
`#mmcp` for MMCP's own edits.

## Example

Who broke blocks within five blocks of a chest in the last hour:

```json
{"action": "block", "x": 120, "y": 64, "z": -30, "radius": 5, "time_seconds": 3600, "block_actions": ["break"]}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `limits.max-time-seconds` | 2592000 (30 days) | 60 to 315360000 | How far back a lookup, rollback or restore may reach |
| `limits.max-radius` | 100 | 1 to 10000 | Largest radius; rollbacks always need one, so this caps how much one rollback touches |
| `lookup.default-time-seconds` | 86400 | 1 to max-time-seconds | Lookup window without `time_seconds` |
| `lookup.default-page-size` | 50 | 1 to max-page-size | Rows per page without `limit` |
| `lookup.max-page-size` | 500 | 1 to 10000 | Most rows per page |
| `lookup.timeout-ms` | 30000 | 1000 to 600000 | Wait for CoreProtect's database |
| `rollback.preview-rows` | 5000 | 100 to 1000000 | Most changes the preview counts; above it the count shows `+` |
| `rollback.timeout-ms` | 120000 | 1000 to 3600000 | Wait for a rollback; a longer one keeps running and the result says it may still complete |

## Notes

A rollback always needs a point and a radius. There is no server-wide rollback through this module.

MMCP's bulk block edits and the agent body's container use fire no normal Bukkit events, so CoreProtect wouldn't
see them. The module registers a block logger with MMCP that writes these changes to CoreProtect under MMCP's actor
name. `mmcp_catalog` shows `block_logger: active`.
