---
name: ei-custom-weapon
description: Use when asked to make a custom weapon with ExecutableItems (a sword, axe, bow or wand with its own name, stats or special attack, e.g. "a frost sword that slows what it hits").
arguments:
  - name: idea
    description: The weapon in plain words (look, stats, what its ability does)
    required: false
  - name: give_to
    description: A player or agent body to give it to afterwards
    required: false
---

# Make a custom weapon

1. **Pick an id** (letters, digits, `_`, `-`; unique) and check it is free: `ei_query {action: "list", contains: <id>}`.
2. **Create the item**: `ei_item {action: "create", id, material, name, lore, enchantments?, attributes?, unbreakable?}`.
   - Damage beyond the material's own: an attribute such as
     `{"attribute": "GENERIC_ATTACK_DAMAGE", "amount": 3, "slot": "HAND"}`. Keep it reasonable (a netherite sword deals 8).
   - Describe the ability in the lore so players know what it does.
3. **Add the ability** with `ei_activator {action: "add", id, trigger, ...}`:
   - On hit: trigger `PLAYER_HIT_ENTITY` with `entity_commands` (mobs) and/or `PLAYER_HIT_PLAYER` with `target_commands`
     (players; that is PvP, ask if unsure). Each needs its own activator.
   - On right-click: `PLAYER_RIGHT_CLICK` with `player_commands`, e.g. `DASH`, `LAUNCH projectile:ARROW`.
   - Add `cooldown_seconds` to anything strong.
   - Only allowlisted mini-commands work here (`ei_query {action: "schema", section: "mini_commands"}`): `DAMAGE` (up to 40 by default; `write_caps` in that reply),
     `PARTICLE`, `BURN`, `STUN_ENABLE`, `GLOWING`, `JUMP`, `SEND_MESSAGE`, `ACTIONBAR`, `DELAYTICK`... Check the syntax in the
     template column; many take `key:value` settings.
4. **Read the result** (`item` in the reply; `ei_query get` later). Each activator line shows how SCore will treat it.
   If `loaded` is false or there are `load_errors`, fix and edit again.
5. **Give it** if asked: `ei_give {id, to}`.
6. Tell the user the id, what it does, and the `backup` id (`ei_restore` undoes changes).

Potion effects such as slowness, sounds (`playsound`) or anything with a console command need an operator: say so, and
offer the closest allowlisted effect instead (for "frost": `PARTICLE particle:SNOWFLAKE` plus `STUN_ENABLE`/`DELAY`/
`STUN_DISABLE`, or `DAMAGE`).

References: `mmcp://docs/executableitems/activators`, `mmcp://docs/executableitems/mini-commands`.
