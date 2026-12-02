# ExecutableItems in MMCP

ExecutableItems (by Ssomar, on the SCore library) adds custom items: an item with its own name, lore, material and
stats, plus **activators**. An activator is a trigger (right-click, hitting a player, breaking a block, a timer) and
the command lines that run when it fires. This module lets an MCP client create and change those items safely.

Official documentation: [ExecutableItems wiki](https://ssomar-developement.github.io/Wiki/docs/executableitems). These pages are written in our own words;
the official text is not licensed for copying.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `ei_query` | READ | `list` items, `get` one item (fields, activators with every line classified), `schema` (fields, triggers, mini-commands, ExecutableItems' own keys from the installed plugin) |
| `ei_item` | WRITE | `create`, `edit`, `clone` appearance and stats: name, lore, material, glow, enchantments, attributes, usage... |
| `ei_activator` | WRITE | add, edit, remove activators made only of allowlisted mini-commands |
| `ei_activator_commands` | ADMIN, two-step | set one command list to any lines that pass MMCP's command policy |
| `ei_give` | WRITE | give an item to an online player or an agent body |
| `ei_remove`, `ei_restore` | DESTRUCTIVE, two-step | delete an item (backed up first); put files back from a backup |

`executableitems_query` and `executableitems_edit` still work for one release and call the new tools.

## Where items live

Each item is one file, `plugins/ExecutableItems/items/<folder>/<id>.yml`; the file name is the id, and it must be
unique across all folders. Items MMCP creates go to `items/mmcp/` (`items.folder` in the module's config.yml). Edits
change an item's own file wherever it is.
ExecutableItems rewrites a file each time it loads it (it fills in defaults and renames old keys), so a result always
shows the item as read back after the reload.

## Settings

The module's limits are in `plugins/MMCP-ExecutableItems/config.yml` and apply on `/mmcp reload`: item limits
(`items.*`), activator limits (`activators.*`), the size of command lists and the delay and loop limits
(`mini-commands.*`), the WRITE allowlist (`write-allowlist.*`) and its damage and healing caps (`write-caps.*`), the
most items `ei_give` hands out (`give.max-amount`, default 256), and list sizes (`query.*`, `restore.*`). The numbers
on these pages are the defaults. `ei_query action=schema` shows the values in force.

See also: [items](items), [activators](activators), [mini-commands and tiers](mini-commands), [backups](backups).
