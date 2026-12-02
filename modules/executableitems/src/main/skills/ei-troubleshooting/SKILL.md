---
name: ei-troubleshooting
description: Use when an ExecutableItems item does not work, an ei_* tool refuses a change, or someone asks why an item's ability does nothing.
arguments:
  - name: id
    description: The item id
    required: false
---

# Troubleshoot an ExecutableItems item

1. **Read it**: `ei_query {action: "get", id}`.
   - `loaded: false`: ExecutableItems did not load the file. Look at `load_errors` from the last change, or edit the
     field it complains about.
   - Each activator shows its `trigger`, `slots`, cooldown and every line with `kind`: `mini_command`, `directive`,
     `console_command` or `bad_syntax`, plus a `reason`.
2. **Common causes when an ability does nothing**:
   - The item is in the wrong place: `slots` defaults to the main hand; armour needs `head`/`chest`/`legs`/`feet`.
   - A line in the wrong list: a player mini-command in `block_commands` is not a block command, so SCore runs it on the
     console, where it fails. Move it to `player_commands`.
   - A list the trigger does not offer (entity lines on `PLAYER_RIGHT_CLICK`): use `PLAYER_HIT_ENTITY` or
     `PLAYER_CLICK_ON_ENTITY`.
   - A cooldown, `uses_per_activation` with `usage` used up, or `cancel_event` stopping the normal action.
   - Wrong syntax for a mini-command: compare with its template in `ei_query {action: "schema", section: "mini_commands", contains: <name>}`.
3. **Refusals**:
   - `FORBIDDEN` from `ei_activator`: a line is not allowlisted at the WRITE tier, or the activator already holds such
     lines (`read_only_because`). An operator can use `ei_activator_commands`.
   - `INVALID_ARGUMENT` with `load_errors`: ExecutableItems itself rejects the values. Fix them; `force: true` only if
     the error is known to be harmless.
   - `UNSUPPORTED`: a premium trigger on the free plugin, or a second activator on the free plugin.
4. **Undo**: every result has a `backup`; `ei_restore {backup}` puts the files back (two-step).

Reference: `mmcp://docs/executableitems/index`.
