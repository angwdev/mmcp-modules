---
name: denizen-commands-and-events
description: Use when asked for a new slash command made with Denizen, or for something that should happen automatically when players do something (join, break blocks, die, chat) or at a time of day.
arguments:
  - name: trigger
    description: The command name, or the event that should start it
    required: false
---

# Custom commands and world events

## A new `/command`

1. `denizen_meta language "command script containers"`: the keys are `name`, `description`, `usage`,
   `permission`, `script`, optionally `aliases` and `tab completions`.
2. Arguments arrive as `<context.args>` (a list): `<context.args.get[1]>` is the first,
   `<context.args.size>` how many. Check the count before using them.
3. Give it a permission (`permission: mmcp.warp`) unless everyone should have it, and say which
   permission plugin grants it (`luckperms_edit` can).
4. The `usage` key starts with `/<name>`. Example:

   ```yaml
   mmcp_spawnhere_command:
       type: command
       name: spawnhere
       description: Tells you how far spawn is.
       usage: /spawnhere
       permission: mmcp.spawnhere
       script:
       - narrate "Spawn is <player.location.distance[<player.world.spawn_location>].round> blocks away."
   ```

## Reacting to events

1. Find the event: `denizen_meta {action: search, query: "breaks", type: event}`, then confirm the exact
   line with `denizen_meta {action: event, query: "on player breaks block"}`.
2. Narrow it with switches instead of `if`: `with:<item>`, `in:<area>`, `flagged:<flag>`. The event's
   page lists them; `unknown_switches` in the answer means a switch does not exist there.
3. `on` runs before the event happens (it can `- determine cancelled`); `after` runs once it happened.
4. `<context.*>` tags differ per event: use only those the event lists.
5. Time-based: `on system time hourly`, `on delta time minutely`. Keep work small; it runs often.

## Flags as storage

`- flag player visits:++` / `- flag server mmcp_counter:<[value]>` / `- flag <player> cooldown expire:1m`.
Read with `<player.flag[visits]>`; check with `<player.has_flag[visits]>`. MMCP's `denizen_query` and
`denizen_edit` read and set flags directly.

Then check, write and test as in `denizen-write-a-script`.
