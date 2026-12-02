---
name: citizens-guard
description: Use when asked to make a guard NPC that protects an area, attacks monsters or patrols a route.
arguments:
  - name: area
    description: Where it should stand or patrol
    required: false
---

# Set up a guard NPC

1. Check that Sentinel is installed: `mmcp_catalog` lists the `sentinel` module, and the citizens module's
   `status.sentinel` is true. Without it, say so: Citizens alone cannot fight.
2. Create it: `npc_create {name, location, template: "guard"}` (a `player` type with a `skin` reads well
   as a guard).
3. Arm it: `npc_edit {action: "equip", id, slot: "hand", item: "minecraft:iron_sword"}`, and armour in
   `helmet`, `chestplate`, `leggings`, `boots`.
4. Set what it fights with `sentinel_edit` (see its description): monsters are the usual choice.
   Do not set players as targets unless the server owner asked for it in so many words.
5. A patrol: `npc_edit {action: "waypoints", id, mode: "linear", points: [...]}`. Points at most 128
   blocks apart by default (`waypoints.max-leg` in the module's config.yml), in the guard's world. Or `mode: "wander"` with `x_range` to roam.
6. Read back with `npc_query {action: "get", id}` and `sentinel_query`, and report.

Reference: `mmcp://docs/citizens/npcs`; Sentinel's own docs: <https://wiki.citizensnpcs.co/Sentinel>.
