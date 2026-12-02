---
name: ei-consumable
description: Use when asked to make a consumable or limited-use custom item with ExecutableItems (a potion, snack, scroll, charm or token that does something when used and is used up).
arguments:
  - name: idea
    description: What the item is and what using it should do
    required: false
---

# Make a consumable item

1. **Choose how it is used.** Food or potion materials (`APPLE`, `POTION`, `HONEY_BOTTLE`) with trigger
   `PLAYER_CONSUME`; anything else (paper, nether star) with `PLAYER_RIGHT_CLICK`.
2. **Create it**: `ei_item {action: "create", id, material, name, lore, usage: N}`. `usage` is the number of uses
   (1 for a single-use item). For a right-click item set `disable_stack: false` so copies stack.
3. **Add the effect**: `ei_activator {action: "add", id, trigger, player_commands: [...], uses_per_activation: 1}`.
   `uses_per_activation: 1` spends one use per activation; the item disappears when it reaches zero.
   - Healing: `REGAIN_HEALTH` (up to 40 by default), `REGAIN_FOOD` and `REGAIN_SATURATION` (up to 20 by default),
     `REMOVE_BURN`, `OXYGEN`. The server's caps are in `ei_query {action: "schema", section: "mini_commands"}` (`write_caps`).
   - Feedback: `SEND_MESSAGE`, `ACTIONBAR`, `PARTICLE`, `TOTEM_ANIMATION`.
   - For a right-click consumable add `cancel_event: true` so the click does nothing else, and a short `cooldown_seconds`.
4. **Check** the reply: the activator should show `write_tier_editable: true` and the item `loaded: true`.
5. **Give** samples with `ei_give` if asked, and report the id and the `backup`.

Potion effects (speed, regeneration), XP, money or other items as rewards are console commands or mini-commands
outside the WRITE allowlist: they need an operator (`ei_activator_commands`, ADMIN). Say so rather than leaving the item half done.

Reference: `mmcp://docs/executableitems/items`.
