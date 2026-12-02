---
name: citizens-npc-design
description: Use when asked to make an NPC look or behave nicely - skin, outfit, pose, name tag, floating text, speech, or looking at players.
arguments:
  - name: npc_id
    description: The NPC to style
    required: false
---

# Make an NPC look good

Work through what was asked; each step is one `npc_edit` call. Read the NPC first with
`npc_query {action: "get", id}`.

1. **Body.** `type` for the creature. Player NPCs take a `skin` by player name, or `texture` +
   `signature` for a custom skin.
2. **Outfit.** `equip` per slot (`hand`, `off_hand`, `helmet`, `chestplate`, `leggings`, `boots`).
   Dyed leather or a player head in `helmet` gives character.
3. **Stance.** `pose`: `sit` for a tavern keeper, `sneak`, `sleep`, or `stand`. Put it on a block centre
   (x and z ending in .5) and face it with `yaw` when spawning or teleporting.
4. **Attention.** `look_close {enabled: true}` turns its head toward nearby players.
5. **Name and signs.** `holograms {lines}` puts lines above the name, e.g. a role: `["<gray>Blacksmith"]`.
   `nameplate {visible: "hover"}` shows the name only when looked at. Colour and style tags work; click and hover
   tags, and any other `<`, are refused.
6. **Voice.** `text {lines, talk_close: true, range: 4}` greets passers-by; without `talk_close` it talks
   when clicked. `random: true` varies the lines, and `speech_bubbles: true` shows them above its head.
7. **Stay put.** `protected {enabled: true}` and `collision {enabled: false}` keep players from pushing or
   hurting it. `gravity {enabled: false}` lets it float.

Then read it back and describe the result in a sentence or two.

Reference: `mmcp://docs/citizens/npcs`.
