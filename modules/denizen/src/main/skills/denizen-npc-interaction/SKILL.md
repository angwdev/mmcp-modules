---
name: denizen-npc-interaction
description: Use when asked to make a Citizens NPC react to players with Denizen (talk when clicked, answer chat, give a quest, greet people who come close).
arguments:
  - name: npc_id
    description: The Citizens NPC to script (npc_query lists them)
    required: false
  - name: behaviour
    description: What the NPC should do, in plain words
    required: false
---

# Script an NPC with Denizen

An `assignment` script attaches to an NPC and answers its actions (`on click`, `on chat`, `on enter
proximity`, ...). An `interact` script holds steps for conversations and quests. Read the guide's NPC
chapters first: `mmcp://docs/denizen/guide/npcs/assignment-scripts` and
`mmcp://docs/denizen/guide/npcs/interact-scripts`.

1. **Find the NPC.** `npc_query {action: list}` (Citizens module) gives the id. Create one with
   `npc_create` if needed.
2. **Look up the actions and triggers.** `denizen_meta {action: search, query: click, type: action}`;
   `denizen_meta {action: action, query: "on click"}`. Interact scripts use triggers (click, chat,
   proximity, damage): `denizen_meta language "interact script containers"`.
3. **Draft** an assignment script, for example:

   ```yaml
   mmcp_baker_assignment:
       type: assignment
       actions:
           on assignment:
           - trigger name:click state:true
           - trigger name:chat state:true
       interact scripts:
       - mmcp_baker_interact
   ```

   and the interact script with `steps:` → `1:` → `click trigger:` → `script:`. Use `<player>` for the
   player and `<npc>` for the NPC; `- chat "..."` makes the NPC speak.
4. **Check, then write** as in `denizen-write-a-script` (`denizen_script_check`, then
   `denizen_script write`).
5. **Assign it** to the NPC: `denizen_run {line: "assignment set script:mmcp_baker_assignment to:<npc>", npc: <id>}`
   (two-step). Assignment survives restarts; Citizens saves it.
6. **Test:** ask the user to click the NPC, or run the interact steps' commands as a test task with
   `denizen_run {task, npc, player}`.

Quests: keep progress in flags on the player (`- flag player mmcp_baker_quest:started`), check them
with `<player.flag[mmcp_baker_quest]>`, and reward with `- give bread quantity:5`. Do not give money,
ranks or permissions unless the server owner asked.
