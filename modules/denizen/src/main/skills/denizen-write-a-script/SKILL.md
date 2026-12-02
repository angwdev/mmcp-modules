---
name: denizen-write-a-script
description: Use when asked to write, change or fix a Denizen script (.dsc), or to make something happen in game with Denizen (a task, a world event, a custom command, an item or NPC behaviour).
arguments:
  - name: goal
    description: What the script should do, in plain words
    required: false
  - name: path
    description: File under plugins/Denizen/scripts/mmcp/ to write (e.g. shop/greeter.dsc)
    required: false
---

# Write a Denizen script

Denizen scripts are YAML: a script name at column 1, `type:` under it, then the keys that type needs.
Commands are `- command args` lines. Tags such as `<player.name>` read values. Every name below comes
from `denizen_meta`; never write a command, tag or event line from memory.

1. **Pick the container type.** `task` (run on demand), `world` (react to events), `command` (a new
   `/command`), `item`, `assignment` (NPC behaviour, see `denizen-npc-interaction`), `procedure`,
   `data`. `denizen_meta language "<type> script containers"` gives the exact keys.
2. **Look everything up.**
   - Commands: `denizen_meta {action: command, query: narrate}` gives syntax and argument counts.
   - Tags: `denizen_meta {action: tag, query: "<player.location.world.name>"}` traces each part. A part
     marked `unknown` is wrong.
   - Events: `denizen_meta {action: event, query: "on player breaks block with:diamond_pickaxe"}` says
     whether the line matches and which switches and `<context.*>` tags exist.
   - Unsure what exists: `denizen_meta {action: search, query: "..."}`, or `docs_search` for the guide.
3. **Draft it** with 4-space indentation, no tabs, one script per purpose, and names that are long and
   unique (prefix them, e.g. `mmcp_shop_greeting`): script names are global across all files.
   - Quote text with spaces: `- narrate "Hello <player.name>"`.
   - Definitions: `- define count 3`, read with `<[count]>`. Flags store data between runs
     (`- flag player visits:++`, `<player.flag[visits]>`).
4. **Check it:** `denizen_script_check {content, path}`. Fix every `error`; read every `warning` (most
   are real mistakes: unknown tag parts, undefined definitions, wrong switches). Repeat until `ok`.
5. **Write it:** `denizen_script {action: write, path, content}`. Read `load.errors_here` and
   `not_loaded`. If `load.debug_enabled` is false, say that load errors could not be seen.
6. **Test it:** for a task, `denizen_run {task, player?, definitions?}` (two-step: preview, then the same
   call with `confirm_token`). For a world script, describe how to trigger it in game, or run its steps
   as a test task. Read `output`; fix and write again.
7. **Report:** the file path, the scripts it defines, how to use them, and the `backup` id
   (`denizen_script action=restore` undoes the write).

Never use `- execute as_server`, `op`, permission changes or file/web commands unless the user asked
for exactly that. Scripts run with full server power.

References: `mmcp://docs/denizen/guide/first-steps/task-script`,
`mmcp://docs/denizen/guide/first-steps/world-script`,
`mmcp://docs/denizen/guide/troubleshooting/common-mistakes`.
