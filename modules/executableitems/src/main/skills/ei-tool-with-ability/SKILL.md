---
name: ei-tool-with-ability
description: Use when asked for a custom tool with ExecutableItems (a pickaxe, axe, shovel or hoe with extra stats or an ability such as a dash, a magnet, or mining an area).
arguments:
  - name: idea
    description: The tool and its ability in plain words
    required: false
---

# Make a tool with an ability

1. **Create the tool**: `ei_item {action: "create", id, material: "DIAMOND_PICKAXE", name, lore,
   enchantments: {"efficiency": 5, "unbreaking": 3}, durability?, unbreakable?}`.
2. **Pick the trigger**: `PLAYER_BLOCK_BREAK` (after each block; `block_commands` act on that block),
   `PLAYER_RIGHT_CLICK` (an active ability), or `LOOP` with `loop_ticks` (a passive effect while held; premium).
3. **Add what the WRITE tier allows**: `PICKUP_MAGNET` (pull nearby drops), `PARTICLE`, `ACTIONBAR` messages,
   `DASH`, `MODIFY_DURABILITY`, `SET_ITEM_COOLDOWN`, `EICOOLDOWN`, `ADD_ENCHANTMENT`. Example:
   `ei_activator {action: "add", id, trigger: "PLAYER_RIGHT_CLICK", player_commands: ["PICKUP_MAGNET"], cooldown_seconds: 10}`.
4. **Area mining, smelting, farming** (`MINEINCUBE`, `VEIN_BREAKER`, `SMELT`, `FARMINCUBE`) change the world around the
   player. Put them in `block_commands` on `PLAYER_BLOCK_BREAK`, e.g. `MINEINCUBE 1 true true` (radius, drop items,
   fire break events: keep that `true` so protection plugins can refuse blocks in claims). Check the syntax in
   `ei_query {action: "schema", section: "mini_commands", list: "block", contains: "MINE"}`. Keep the radius small.
5. **Check** the reply (`loaded`, `load_errors`), give it with `ei_give` if asked, and report the id and `backup`.

Reference: `mmcp://docs/executableitems/mini-commands`.
