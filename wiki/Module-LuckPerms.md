# LuckPerms module

Lets an agent look up a player's groups, permissions, prefix and meta, test whether a player has a permission, and
grant or remove permissions, parent groups, prefixes, suffixes and meta. The WRITE tool refuses anything that would
escalate privileges.

[LuckPerms](https://modrinth.com/plugin/luckperms) stores which permission nodes users and groups have, group inheritance, ranks
along tracks, and prefixes, suffixes and meta. Install `mmcp-luckperms.jar` (module id `luckperms`) next to it. The
module is compiled against LuckPerms API 5.5. The settings are in `plugins/MMCP-LuckPerms/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `luckperms_query` | READ | Reads users, groups, tracks and effective permissions |
| `luckperms_edit` | WRITE | Grants or removes permissions, parents, prefixes, suffixes and meta on one player or group; creates groups |
| `luckperms_delete` | DESTRUCTIVE | `{group}`: deletes a group. Two-step; the preview gives its member count |

`player` is a name LuckPerms knows, or a UUID. `context` is an object such as
`{"server": "lobby", "world": "world_nether"}`.

| `luckperms_query` action | Arguments | Returns |
|---|---|---|
| `user` | `player`, `include_inherited?` | Primary group, parents, direct permissions, prefix, suffix, meta; optionally the resolved inherited permissions |
| `group` | `group` | Weight, display name, parents, permissions, prefix, suffix, meta |
| `groups` | | All groups with weights |
| `tracks` | | All tracks and their groups |
| `check` | `player`, `permission`, `context?` | The effective result for that player: true, false or undefined |
| `search` | `permission` | Users and groups holding exactly that node |

Lists are capped per section by `limit` (see the settings).

Every `luckperms_edit` action except `create_group` needs exactly one target, `player` or `group`.

| `luckperms_edit` action | Arguments |
|---|---|
| `add_permission`, `remove_permission` | `permission`, `value?` (default true; false is an explicit deny), `duration_seconds?`, `context?` |
| `add_parent`, `remove_parent` | `parent_group`, `duration_seconds?`, `context?` |
| `set_prefix`, `set_suffix` | `text`, `priority?` (default 100), `duration_seconds?`, `context?` |
| `remove_prefix`, `remove_suffix` | `priority?` (all of that kind when omitted) |
| `set_meta` | `key`, `meta_value`, `duration_seconds?`, `context?` |
| `unset_meta` | `key` |
| `create_group` | `group` (1 to 36 of `a-z 0-9 _ -`), `weight?`, `display_name?` |

`duration_seconds` makes the node temporary.

## Example

Give a player flight for an hour:

```json
{"action": "add_permission", "player": "Steve", "permission": "essentials.fly", "duration_seconds": 3600}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `timeouts.request-ms` | 10000 | 1000 to 300000 | Wait for LuckPerms to load a user or save a change |
| `query.default-limit` | 100 | 1 to 10000 | Nodes listed per section without a `limit` |
| `query.max-limit` | 500 | 1 to 10000 | Most nodes per section |
| `guard.protected-prefixes` | `[luckperms., mmcp.]` | list | Nodes starting with one of these are refused |
| `guard.escalating-nodes` | op, deop, stop, reload, execute, function, sudo and command block nodes (see the file) | list | Exact nodes that are refused |

## Notes

`luckperms_edit` won't grant wildcards (`*`, `x.*`), regex nodes (`r=...`), shorthand nodes (`a.{b,c}`), nodes
under `guard.protected-prefixes` or in `guard.escalating-nodes`, or a parent group that holds any of them. The
checks ignore case. Changes like that need ADMIN, through MMCP's `command_run` with `/lp`.

In an in-game `/agent` task below ADMIN, changes to a user only work on the asking player's own permissions.
