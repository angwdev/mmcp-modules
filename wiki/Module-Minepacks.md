# Minepacks module

Lets an agent see what is in a player's backpack, online or offline, and empty it after showing what would be
lost.

[Minepacks](https://www.spigotmc.org/resources/19286/) gives each player a backpack, an extra inventory the plugin
stores. Install `mmcp-minepacks.jar` (module id `minepacks`) next to it. The settings are in
`plugins/MMCP-Minepacks/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `minepacks_query` | READ | `{player}`: the contents of a player's backpack, online or offline |
| `minepacks_clear` | DESTRUCTIVE | `{player}`: empties a backpack. Two-step: the preview lists what would be deleted |

## Example

```json
{"player": "Steve"}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `timeouts.load-ms` | 10000 | 1000 to 120000 | Wait for Minepacks to load a backpack (an offline player's comes from its database) |

## Notes

MMCP doesn't back up a backpack before clearing it, so read the preview before you confirm.

In an in-game `/agent` task below ADMIN, `minepacks_clear` only empties the asking player's own backpack.
