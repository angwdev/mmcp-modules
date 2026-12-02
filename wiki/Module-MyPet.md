# MyPet module

Lets an agent see a player's pets, call, park, rename or switch a pet's behaviour the way its owner could, make
operator edits such as healing, feeding, XP and levels, and remove a pet with a full backup so it can be restored
later. It also keeps MMCP's agent body away from other players' pets.

[MyPet](https://mypet-plugin.com/) gives players tameable pets that level up, learn skills from skilltrees and can
carry a backpack. Install `mmcp-mypet.jar` (module id `mypet`) next to it. MyPet must be ready and have its
database; otherwise MMCP lists the module as `INCOMPATIBLE`. The settings are in `plugins/MMCP-MyPet/config.yml`.

The module comes with four skills (`mypet-care`, `mypet-skilltrees`, `mypet-walk`, `mypet-troubleshooting`) and a
four-page docs pack about pets, the agent body and pets, and backups, written in this project's own words with
links to the [MyPet wiki](https://wiki.mypet-plugin.com).

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `mypet_query` | READ | `action`: `pets` (the default; an online player's pets), `skilltrees`, `types` or `backups`. Takes `player`, `type`, `skilltree` |
| `mypet_command` | WRITE | What an owner can do with `/pet` commands |
| `mypet_edit` | WRITE | Operator edits to an online player's pet |
| `mypet_remove` | DESTRUCTIVE | `{player, pet}`: deletes a pet for good, with a full backup. Two-step |
| `mypet_restore` | DESTRUCTIVE | `{backup}`: gives a removed pet back from its backup. Two-step |

`pet` is a pet UUID or name. `mypet_command` and `mypet_edit` default to the selected pet and work on active pets
only (apart from `select`).

| `mypet_command` action | Arguments | Effect |
|---|---|---|
| `call` | `player`, `pet?` | Bring the pet to the owner; the result says why not, for example no space, flying or dead |
| `send_away` | `player`, `pet?` | Put it away |
| `stay`, `follow` | `player`, `pet?` | Sit, or stop sitting |
| `behavior` | `player`, `pet?`, `mode` | Normal, Friendly, Aggressive, Raid, Farm or Duel, if the pet's skilltree allows it |
| `select` | `player`, `pet` | Make a stored pet the active one |
| `rename` | `player`, `pet?`, `name` | MiniMessage colours allowed |

From an in-game task, any `behavior` mode other than Normal also needs the owner to hold
`MyPet.extended.behavior.<mode>`.

| `mypet_edit` action | Arguments |
|---|---|
| `rename` | `name` |
| `add_xp` | `xp` |
| `set_level` | `level` (1 to MyPet's level cap) |
| `heal` | (full health) |
| `feed` | (full saturation) |
| `skilltree` | `skilltree`, one that applies to the pet's type |

Every `mypet_edit` action also takes `player` and `pet?`.

## Example

```json
{"action": "behavior", "player": "Steve", "mode": "Friendly"}
```

## Settings

| Key | Default | Meaning |
|---|---|---|
| `database.timeout-seconds` | 5 | How long a call waits for MyPet's database; a call that runs out of time says so, and the change may still happen |
| `agent-tasks.edit-actions` | `[rename]` | `mypet_edit` actions an in-game `/agent` task below ADMIN may use, on the asking player's own pets |
| `names.max-length` | 256 | Longest pet name including colour tags |
| `edit.max-add-xp` | 1000000000 | Most XP one `add_xp` gives |
| `edit.max-level` | 10000 | Highest level `set_level` takes (MyPet's own cap applies too) |
| `query.backups-listed` | 50 | Backups listed |
| `query.summary-type-names` | 6 | The skilltree summary names a tree's pet types when there are at most this many |
| `restore.max-snapshot-bytes` | 1048576 | Largest pet snapshot `mypet_restore` reads |

## Notes

In an in-game `/agent` task below ADMIN, `mypet_command`, `mypet_edit`, `mypet_remove` and `mypet_restore` act only
on the asking player's own pets, and `mypet_edit` only allows the actions in `agent-tasks.edit-actions`. MCP
clients and ADMIN tasks aren't limited.

The module tells MMCP's agent body which entities are pets. The body may hit a pet only in its owner's own task (or
for an ADMIN caller), and may use (right-click) another player's pet only for an MCP client or ADMIN. Changing or
removing a pet through MMCP's generic entity tools needs ADMIN; use `mypet_command`, `mypet_edit` or `mypet_remove`
instead.

`mypet_remove` works like MyPet's admin remove, but it doesn't drop the backpack or gear; it keeps the pet's full
record. `mypet_restore` brings the pet back with the same UUID, name, level, skilltree, backpack and gear, so items
can't be duplicated. The owner must be online, and the pet comes back stored. Restore is refused while a pet with
that UUID still exists.

Pet calls, send-aways, level-ups, status changes, creation and removal are published on MMCP's event bus as
`mypet.called`, `mypet.sent_away`, `mypet.level_up`, `mypet.status`, `mypet.created` and `mypet.removed`.
`mypet_query pets` gives an active pet's entity UUID and position, which the agent body's `agent_follow` and
`agent_goto` take.
