# TAB module

Lets an agent read how a player's tab list entry and name tag are formatted and change them for now: header and
footer, tab list prefix, name and suffix, name tag prefix and suffix, or hiding the name tag.

[TAB](https://modrinth.com/plugin/tab-was-taken) formats the player list (header, footer, names) and the name tags above
players' heads. Install `mmcp-tab.jar` (module id `tab`) next to it. The module works through TAB's API, whose
changes are temporary. The settings are in `plugins/MMCP-TAB/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `tab_query` | READ | Which TAB features are enabled. With `player?` (online): their tab list prefix, name and suffix and name tag prefix and suffix, both overrides and the configured originals |
| `tab_edit` | WRITE | Temporary formatting changes |

| `tab_edit` action | Arguments |
|---|---|
| `header_footer` | `player?` (everyone if omitted), `header`, `footer` |
| `tab_name` | `player`, `prefix?`, `name?`, `suffix?` |
| `nametag` | `player`, `prefix?`, `suffix?` |
| `hide_nametag`, `show_nametag` | `player` |
| `reset` | `player`: clears the overrides |

Text uses TAB's formatting (`&` colours, `%placeholders%`).

## Example

```json
{"action": "tab_name", "player": "Steve", "prefix": "&6[Builder] ", "suffix": " &7(afk)"}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `limits.max-header-footer-length` | 1000 | 1 to 10000 | Longest header or footer |
| `limits.max-name-part-length` | 256 | 1 to 10000 | Longest prefix, name or suffix |

## Notes

Changes through TAB's API don't persist: a TAB reload, a restart or the player reconnecting undoes them, and
`mmcp_catalog` reports this gap. For permanent changes, use TAB's commands (`tab player <name> ...`) through
`command_run` (ADMIN).

An action whose TAB feature is turned off in TAB's config fails with `UNSUPPORTED`. A player TAB hasn't loaded yet
gives `BUSY`; retry shortly.

In an in-game `/agent` task below ADMIN, every action works only on the asking player. That includes
`header_footer`: without `player` it would change everyone's header, so such a task must name its own
player (next release; v0.2.0 let it change everyone's).
