---
name: citizens-troubleshooting
description: Use when a Citizens NPC is missing, invisible, not saving, has no skin, will not open its shop, or despawns.
arguments:
  - name: npc_id
    description: The NPC with the problem
    required: false
---

# Fix a Citizens NPC

Start with `npc_query {action: "list", name_contains}` or `npc_query {action: "get", id}`.

| Symptom | Check | Fix |
|---|---|---|
| Not in the list | It may be an MMCP agent body (those are not listed) or was removed. | `npc_query {action: "backups"}`, then `npc_restore` from the backup before the removal. |
| Listed but `spawned: false` | Its chunk unloaded, or it was despawned. | `npc_edit {action: "spawn", id}`; `location` if it has none. |
| Invisible to players | `nameplate` and `type`; player NPCs need skin data from Mojang. | Teleport it, or `spawn` again. Ask the player to rejoin. |
| Steve or Alex skin | Skin fetch failed or the name has no skin. | `skin` again with a real player name, or use `texture` + `signature`. |
| Shop does not open | `npc_shop get`: `open_on_right_click`, `view_permission`, any items? | `npc_shop {action: "set", open_on_right_click: true}`; add items. An empty shop says "Empty shop". |
| Money price does nothing | `npc_shop get` shows `economy: false`. | Vault and an economy plugin are needed; price in items or levels. |
| Changes lost after a reload | Something changed it outside MMCP and Citizens had not saved. | MMCP saves after every change; restore from a backup if needed. |
| Walks off or stands still | `waypoints` in `npc_query get`. | `npc_edit {action: "waypoints", mode: "none"}`, or new points. |
| Players push it around | `protected`, `collidable`. | `protected {enabled: true}`, `collision {enabled: false}`. |

Click commands that do nothing: the player may lack the permission (`as: player`) or the cooldown is
running. Changing commands needs `npc_commands`, an ADMIN tool.

Reference: `mmcp://docs/citizens/index`; Citizens' own FAQ: <https://wiki.citizensnpcs.co/Frequently_Asked_Questions>.
