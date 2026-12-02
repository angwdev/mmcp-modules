# Activators: abilities

An activator is stored under `activators.<id>` in the item file. `ei_activator` sets:

- **trigger**: what fires it. `ei_query action=schema section=triggers` lists every trigger the server's
  ExecutableItems knows, which are premium, and which offer extra command lists.
- **player_commands**: lines run for the player who triggered it. Triggers with a target add **target_commands**
  (a hit or clicked player), **entity_commands** (a mob), **block_commands** (a block) or **target_item_commands**.
  A list a trigger does not offer is refused, since it would never run.
- **cooldown_seconds** and **cooldown_message**; **uses_per_activation**; **cancel_event** (for example a pickaxe that
  should not break the block it clicks); **slots** (where the item must be: `main_hand` by default, `off_hand`,
  armour slots, or slot numbers 0-40, as text or as numbers: `["main_hand", "5"]`); **loop_ticks** for a LOOP
  trigger (at least 10 ticks).

Lines run top to bottom. `DELAY <seconds>` and `DELAYTICK <ticks>` wait before the following lines.
`LOOP START: <n>` ... `LOOP END` repeats a block (n up to 100), `RANDOM RUN: <n>` ... `RANDOM END` runs n random
lines of a block. Blocks may not nest.

## Read-only activators

At the WRITE tier, `ei_activator` only edits or removes an activator whose every line is allowlisted. Many existing
items run console commands (`execute ...`, `give ...`, `playsound ...`); `ei_query get` marks those
activators `write_tier_editable: false` with the reasons (`read_only_because`: MMCP's `reason`, and the line's `text`
or the `key` as untrusted text). An activator is also read-only when it has a command list MMCP does not model, or
when one of its conditions runs console commands on failure (a key ending in `Cmds`, such as `ifSneakingCmds`). They
can be changed with `ei_activator_commands` (ADMIN) or in ExecutableItems' editor.

## Free and premium

The free ExecutableItems allows one activator per item and 500 items, and some triggers (LOOP among them) are premium.
`ei_query list` reports whether the server runs premium.

Official pages: [activators](https://ssomar-developement.github.io/Wiki/docs/executableitems/configurations/activator-configuration/activators-features).
