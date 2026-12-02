# Denizen module

Lets an agent look up any Denizen command, tag, event or mechanism, check a script for mistakes before it goes
live, and read or set player and server flags. At ADMIN it can also write script files and run tasks or single
command lines.

[Denizen](https://denizenscript.com/) is a scripting engine: scripts in `.dsc` files define tasks, world events,
custom commands, items and NPC behaviour. Install `mmcp-denizen.jar` (module id `denizen`) next to it; Citizens is
used when present (for `npc` in `denizen_run`). On startup the module checks the Denizen internals it relies on
(debug capture, queue output, the `/ex` runner), and MMCP lists it as `INCOMPATIBLE` if an update moved them. The
settings are in `plugins/MMCP-Denizen/config.yml`.

The module comes with four skills (`denizen-write-a-script`, `denizen-commands-and-events`,
`denizen-npc-interaction`, `denizen-debugging`) and a docs pack of about 3,300 pages: Denizen's reference (commands,
tags, events, mechanisms, objects, language pages) and the Beginner's Guide.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `denizen_meta` | READ | Looks up commands, tags, events, mechanisms, objects, language pages and assignment actions |
| `denizen_script_check` | READ | `{content, path?, include_minor?}`: checks a script without loading it |
| `denizen_script` | ADMIN | Lists, reads, writes, removes and restores script files (remove and restore are two-step) |
| `denizen_run` | ADMIN, two-step, long-running | Runs a task script or one command line now: `task` or `line`, plus `path?`, `definitions?`, `player?`, `npc?`, `wait_seconds?` |
| `denizen_query` | READ | `list` or `get {flag}` flags of a player (`player?`) or the server |
| `denizen_edit` | WRITE | `set {flag, value, expire_seconds?}` or `remove {flag}` on a player (`player?`) or the server |

### `denizen_meta` actions

Every action takes `query`. Each result has a URI for its full page in the docs pack (`docs_get` or
`resources/read`).

| Action | Example query | Returns |
|---|---|---|
| `command` | `narrate` | Syntax, argument counts, description, usage examples, related tags |
| `tag` | `<player.inventory.size>` | Each part of the tag with its return type, and the last part's documentation; a bare name lists every object that has it |
| `event` | `on player breaks block with:stone` | Which documented events the line matches, their switches, context tags and determinations |
| `mechanism` | `PlayerTag.health` or `health` | The mechanism's documentation |
| `object` | `PlayerTag` | The object type's documentation |
| `language` | `script containers` | The language page |
| `action` | `on click` | Assignment script actions |
| `search` | any text, with `type?` and `limit?` | A name-first search over everything |

### The script checker

`denizen_script_check` checks YAML layout and indentation, container types and their keys, unknown or deprecated
commands, argument counts, tag bases and parts, event lines and switches, assignment actions, mechanism names,
undefined `<[definitions]>`, script names another loaded file already uses, and `run` and `inject` targets.
Findings are line-numbered and graded `error` (Denizen will refuse or misread it), `warning` (very likely a
mistake) or `minor` (style). `ok: true` means no errors. When the text will replace an existing file, pass that
file as `path` so its own scripts aren't reported as duplicates.

### `denizen_script` actions

Paths are relative to `plugins/Denizen/scripts/mmcp/`, for example `greeter.dsc` or `shop/greeter.dsc`: letters,
digits, `_` and `-`, ending in `.dsc`.

| Action | Effect |
|---|---|
| `list` | The files and the scripts each defines |
| `get` | The file's text |
| `write` | Runs the checker first and refuses on errors unless `force: true`. Backs up the old file, writes, reloads all scripts and returns Denizen's load errors |
| `remove` | Two-step; backed up first |
| `restore` | Two-step: puts files from a `backup` back (`path` limits it to one file) and reloads. Files that didn't exist when the backup was taken are deleted |
| `backups` | Earlier backups |

## Example

```json
{"action": "search", "query": "inventory", "type": "command", "limit": 5}
```

```json
{"action": "set", "flag": "quest.stage", "player": "Steve", "value": "2", "expire_seconds": 86400}
```

## Settings

| Key | Default | Meaning |
|---|---|---|
| `scripts.max-bytes` | 262144 | Largest script read, written or checked (256 KB) |
| `scripts.lock-wait-seconds` | 30 | How long a write, remove or restore waits for another one to finish |
| `scripts.warnings-listed` | 20 | Checker warnings listed in a write result |
| `checker.max-findings` | 200 | Findings listed in one result (errors first) |
| `checker.max-tag-depth` | 32 | How deep tags inside tag parameters are followed |
| `debug.max-lines` / `debug.max-line-length` | 300 / 1000 | Captured debug output per reload or run |
| `debug.reload-warnings-listed` / `reload-other-errors-listed` | 20 / 10 | Reload warnings and other files' errors listed |
| `run.default-wait-seconds` / `run.max-wait-seconds` | 5 / 30 | How long `denizen_run` waits for its queue |
| `run.max-definitions` | 32 | Definitions passed to a task |
| `run.max-line-length` | 2000 | Longest single command line |
| `meta.search-default-limit` / `meta.search-max-limit` | 10 / 50 | Search results |
| `meta.event-matches`, `meta.mechanisms`, `meta.tags-named` | 5, 10, 25 | How many matches are listed |
| `flags.max-value-length` | 4000 | Longest flag value |
| `flags.max-expire-seconds` | 315360000 | Longest flag expiry (ten years) |

## Notes

The module writes only under `plugins/Denizen/scripts/mmcp/`. Script names are global across all files.

Scripts run with server power, so `denizen_script write` and `restore` are refused when MMCP's command policy
doesn't allow `ex` as a stored line (`commands.stored-lines`, `commands.allowlist`). `denizen_run` counts as
running `/ex`, so the command policy and the caller's role must allow that too.

`denizen_run` returns the queue's debug output only when Denizen's global debug is on and the script doesn't set
`debug: false`. A queue that waits keeps running after `wait_seconds`.

The reference and the docs pack are generated at build time from the Denizen, Denizen-Core and Beginner's Guide
sources pinned by commit in the module's `docs.lock`. That text is MIT-licensed, and its licences ship in the jar.
Nothing is fetched while the server runs. If the installed Denizen build differs from the pinned one, tool results
and the log carry a `version_warning`.

`denizen_edit` stores flag values as plain text. In an in-game `/agent` task below ADMIN, player flags can only be
changed on the asking player; server flags have no such limit.
