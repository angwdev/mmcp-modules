---
name: mypet-walk
description: Use when the agent body should walk with, escort, fetch or find a player's MyPet pet.
arguments:
  - name: player
    description: The pet's owner
    required: true
---

# Walk with a pet

1. `mypet_query {player}` and pick the pet. It must be `status: Here`; otherwise `mypet_command call`
   first (the owner must be online and not flying).
2. `agent_follow {name, entity: <entity.uuid>, distance: 3}` keeps the body with it, and teleports it
   to catch up if the pet is called across the map. To walk there once, `agent_goto {name, x, y, z}`
   with the pet's `entity` position.
3. In `agent_observe` a pet shows up in `nearby_entities` with `pet: {owner, name, type, level}`. Use
   that to recognise it; don't guess from the mob type.
4. Never attack a pet. The body refuses to hit any pet unless the task came from its owner, and even
   then only do it when the owner asks plainly.
5. To bring a pet to someone, call it to its owner (`mypet_command call`), then have the body lead
   the owner, not the pet: pets follow their owner, not the body.

Reference: `mmcp://docs/mypet/agent`.
