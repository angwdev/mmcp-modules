# DecentHolograms module

Lets an agent list and read holograms, put up new ones, move them, rewrite their lines and delete them. Changes are
saved to DecentHolograms' own files.

[DecentHolograms](https://github.com/DecentSoftware-eu/DecentHolograms) shows floating text, item icons or player
heads at a location, optionally across several pages. Install `mmcp-decentholograms.jar` (module id
`decentholograms`) next to it. The settings are in `plugins/MMCP-DecentHolograms/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `decentholograms_query` | READ | `list`: names and locations. `get {name}`: location, pages and their lines (untrusted text) |
| `decentholograms_edit` | WRITE | Creates, moves, edits and deletes holograms |

| `decentholograms_edit` action | Arguments | Effect |
|---|---|---|
| `create` | `name`, `location`, `lines[]` | New hologram |
| `move` | `name`, `location` | |
| `set_lines` | `name`, `lines[]`, `page?` (default 0) | Replaces a page's lines |
| `delete` | `name` | Returns its lines and location so it can be recreated |

`location` is `{x, y, z, world?}`; without `world` it is the main world. Names are 1 to 64 letters, digits, `_` or
`-`. Lines are plain text with `&` colour codes, `#ICON: <item>` or `#HEAD: <player>`.

## Example

```json
{"action": "create", "name": "spawn_info", "location": {"x": 0.5, "y": 72, "z": 0.5, "world": "world"},
 "lines": ["&6Welcome to the server", "&7Type /rules before you build"]}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `lines.max-lines` | 32 | 1 to 1000 | Most lines written to one page |
| `lines.max-length` | 512 | 1 to 10000 | Longest line |

## Notes

Click actions on holograms run commands, so the module won't set them, and it refuses lines that would run a
command. Do that at ADMIN with `command_run` and `/dh`.
