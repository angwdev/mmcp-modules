# ExecutableItems module

Lets an agent design custom items (look, stats, enchantments, attributes), give them abilities that fire on a right
click, a hit or a timer, hand them to players or agent bodies, and roll items back from backups, all without anyone
hand-writing YAML. Abilities built from vetted SCore mini-commands are WRITE; command lines that run with server
power stay ADMIN.

[ExecutableItems](https://modrinth.com/plugin/executableitems) defines custom items in YAML
files: appearance, stats, and activators, which are triggers (right click, hitting an entity, a timer and more)
with lists of SCore mini-commands or console commands to run. It needs its library [SCore](https://modrinth.com/plugin/score) ([documentation](https://splugins.net/docs/executableitems/information-ei)). Install
`mmcp-executableitems.jar` (module id `executableitems`) when both are running; Citizens is used when present, for
giving items to agent bodies. The module is compiled against ExecutableItems Premium and reads the triggers and
feature keys from the installed SCore. On the free edition, the module allows one activator per item and refuses
premium-only triggers. The settings are in `plugins/MMCP-ExecutableItems/config.yml`.

The module comes with four skills (`ei-custom-weapon`, `ei-tool-with-ability`, `ei-consumable`,
`ei-troubleshooting`) and a five-page docs pack (an index, items, activators, mini-commands, backups), written in
this project's own words with links to the official wiki.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `ei_query` | READ | `list` items (`contains`, `folder`, `limit`), `get {id}` one item in full (`raw` for the YAML), or `schema` (`section`, `list`) |
| `ei_item` | WRITE | `create`, `edit` or `clone` (`from`) an item's appearance and stats: `material`, `name`, `lore`, `glow`, `unbreakable`, `usage`, `durability`, `enchantments`, `attributes`, `custom_model_data`, `item_model`, `hide` and more, plus `force` |
| `ei_activator` | WRITE | `add`, `edit` or `remove` an activator (trigger plus lines), using allowlisted mini-commands only: `activator`, `trigger`, `name`, `player_commands` and the other command lists, `cooldown_seconds`, `cooldown_message`, `uses_per_activation`, `cancel_event`, `slots`, `loop_ticks`, `force` |
| `ei_activator_commands` | ADMIN, two-step | `{id, activator, list, lines[]}`: replaces one command list of an activator with any lines, console commands included |
| `ei_give` | WRITE | `{id, to, amount?}`: gives an item to an online player or an MMCP agent body |
| `ei_remove` | DESTRUCTIVE | `{id}`: deletes an item and its file. Two-step |
| `ei_restore` | DESTRUCTIVE | `{backup?, id?}`: puts item files back from a backup. Two-step. Without arguments it lists recent backups |

Two deprecated aliases still work for older clients: `executableitems_query` (READ, use `ei_query`) and
`executableitems_edit` (WRITE, use `ei_give`).

| `ei_query schema` section | Lists |
|---|---|
| `fields` | What `ei_item` and `ei_activator` accept |
| `triggers` | Activator triggers on this server, which are premium, and which extra command lists each offers |
| `mini_commands` | SCore's mini-commands per list with their template and tier (allowed at WRITE, or ADMIN only) |
| `keys` | ExecutableItems' own feature keys with descriptions and premium flags, read from the installed SCore |

## What WRITE may store

`ei_activator` accepts only mini-commands on MMCP's allowlist, plus the `DELAY`, `DELAYTICK`, `LOOP` and `RANDOM`
directives. The allowlist covers messages, particles, animations, dashes and launches, capped damage and healing,
item cosmetics and small utilities (cooldowns, magnets, opening a workbench and the like). A "caution group" adds
teleports, spawning, lightning, explosions, enchantments, attributes, area mining and farming, smelting and a few
perks; `write-allowlist.caution-group` turns it off. `ei_query schema section=mini_commands` shows the exact list
on your server.

Console commands and other mini-commands (money, dropping or stealing items, placing blocks and so on) need
`ei_activator_commands`. An activator that already holds such lines is read-only for `ei_activator`, and
`ei_query get` says why.

`ei_activator_commands` checks every line against MMCP's command policy for stored lines. With MMCP's default
`commands.stored-lines: same-as-run`, console commands get the same check as `command_run`; with
`stored-lines: allowlist` their command must be on `commands.allowlist`. `SUDO` and `SUDO_OP` lines, `CHAT` text
starting with `/`, and the setblock that block mini-commands may run are checked the same way. Mini-commands that
run nested lines pass only when every word of the nested part passes. Lines that SCore would split or rewrite
(`+++`, `//`, `FOR`, `ACTIONBAR ON` and similar) are refused.

## Example

A sword, then an ability on it:

```json
{"action": "create", "id": "frost_sword", "material": "DIAMOND_SWORD", "name": "&bFrost Sword",
 "lore": ["&7Chills what it hits"], "enchantments": {"sharpness": 3}, "unbreakable": true, "hide": ["enchantments"]}
```

```json
{"action": "add", "id": "frost_sword", "trigger": "PLAYER_RIGHT_CLICK", "name": "&bFrost burst",
 "player_commands": ["SEND_MESSAGE &bThe blade hums...", "DELAYTICK 20", "SEND_MESSAGE &bWhoosh!"],
 "cooldown_seconds": 10}
```

Trigger names come from the installed SCore; `ei_query schema section=triggers` lists them.

## Settings

| Key | Default | Meaning |
|---|---|---|
| `items.folder` | `mmcp` | Folder under ExecutableItems' `items/` where new items are written |
| `items.max-name-length`, `max-lore-lines`, `max-lore-line-length` | 256, 32, 256 | Item text limits |
| `items.max-enchantments`, `max-enchantment-level` | 32, 255 | Enchantment limits |
| `items.max-attributes`, `max-attribute-amount` | 16, 1024 | Attribute modifier limits |
| `items.max-usage`, `max-durability` | 1000000, 1000000 | Uses and custom durability |
| `activators.max-per-item` | 16 | Activators per item |
| `activators.max-name-length` | 128 | Activator label length |
| `activators.max-cooldown-seconds` | 86400 | Longest cooldown |
| `activators.max-cooldown-message-length` | 256 | Longest cooldown message |
| `activators.default-cooldown-message`, `default-name` | see file | Used when a call gives none |
| `activators.max-uses-per-activation` | 64 | Largest `uses_per_activation` |
| `activators.min-loop-ticks`, `max-loop-ticks` | 10, 72000 | Interval range of a LOOP activator |
| `mini-commands.max-lines`, `max-line-length` | 64, 512 | Size of one command list |
| `mini-commands.max-classify-length` | 8192 | Longer lines in an item file show as bad syntax and make the activator read-only |
| `mini-commands.max-delay-ticks`, `max-loop` | 72000, 100 | `DELAY`/`DELAYTICK` and `LOOP START` limits at WRITE |
| `write-allowlist.caution-group` | true | Whether the caution group is allowed at WRITE |
| `write-allowlist.add`, `write-allowlist.remove` | `[]` | Mini-command names to add to or take off the WRITE allowlist |
| `write-caps.damage`, `heal`, `food`, `burn-seconds` | 40, 40, 20, 30 | Largest amounts in hurting and healing mini-commands at WRITE |
| `give.max-amount` | 256 | Most items one `ei_give` gives |
| `give.agent-registry` | `mmcp-agents` | Citizens registry where MMCP keeps agent bodies; change it only if MMCP's changes |
| `query.max-limit`, `list-default`, `schema-default` | 500, 100, 60 | Paging |
| `restore.backups-listed` | 30 | Backups listed by `ei_restore` without arguments |

## Notes

Every change backs up the item files first. `ei_restore {backup}` restores every file of a backup, or one item's
with `id`. `ei_restore {id}` uses the newest backup holding that item, skipping backups a restore took. An item
created after the backup is deleted again. The current files are backed up first, and the confirmation is refused
if a newer backup appeared since the preview. Restoring doesn't re-check command lines, so a backup can bring back
lines that only ADMIN could store.

ExecutableItems checks every change. A change that causes new load errors is refused unless `force: true`, and
results show the item as ExecutableItems reloaded it.

An item whose conditions run console commands can be edited only at ADMIN. `clone` copies appearance and stats but
not activators or those console commands; `not_cloned` lists what it left out. An item name may not contain `+++`
or `<+`, because SCore puts the name into command lines.

Deleting an item makes copies already in inventories stop working as custom items. `ei_give` reports what doesn't
fit instead of dropping it.

There is no owner rule in this module: an in-game `/agent` task with WRITE can give items to any online player or
agent body.
