# Essentials module

Lets an agent look up a player's homes, mail, mute and jail status, list warps, kits and jails, and set or delete
homes and warps, send mail and move the spawn point.

[EssentialsX](https://modrinth.com/plugin/essentialsx) bundles everyday server features: homes, warps, kits, mail, mutes, jails,
nicknames and spawn points. Install `mmcp-essentials.jar` (module id `essentials`) next to it; the plugin name it
checks for is `Essentials`. The spawn actions also need EssentialsSpawn. The settings are in
`plugins/MMCP-Essentials/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `essentials_query` | READ | Reads homes, warps, kits, mail, spawn, jails and player info |
| `essentials_edit` | WRITE | Sets and deletes homes and warps, sends mail, sets spawn |

| `essentials_query` action | Arguments | Returns |
|---|---|---|
| `user` | `player` | Nickname, AFK, vanished, god mode, mute (until, reason), jail (which, until), home names, last and logout locations, last login and logout, mail counts |
| `homes` | `player` | Home names and locations |
| `warps`, `warp` | `name` for `warp` | Warp names, or one warp's location |
| `kits`, `kit` | `name` for `kit` | Kit names, or one kit's items and delay |
| `mail` | `player` | Messages |
| `spawn` | `group?` | EssentialsSpawn's spawn point (default group from the settings) |
| `jails` | | Jail names |

Nicknames, mute reasons and mail are written by players, so they come back as untrusted text.

| `essentials_edit` action | Arguments | Effect |
|---|---|---|
| `set_home` | `player`, `name`, `location` | |
| `del_home` | `player`, `name` | Returns the removed location |
| `set_warp` | `name`, `location` | |
| `del_warp` | `name` | Returns the removed location |
| `send_mail` | `player`, `message` | Mail from the configured sender name |
| `set_spawn` | `location`, `group?` | EssentialsSpawn's spawn point |

`location` is `{x, y, z, world?, yaw?, pitch?}`; without `world` it is the main world.

## Example

```json
{"action": "set_warp", "name": "market", "location": {"x": 120, "y": 65, "z": -340, "world": "world", "yaw": 90}}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `mail.sender-name` | `MMCP` | text | Sender shown on mail from `send_mail`; empty means `MMCP` |
| `mail.max-length` | 500 | 1 to 10000 | Longest mail message |
| `spawn.default-group` | `default` | text | Group used by `spawn` and `set_spawn` without `group` |

## Notes

In an in-game `/agent` task below ADMIN, home changes and reading mail only work on the asking player's own homes
and mail.
