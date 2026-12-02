---
name: mypet-skilltrees
description: Use when someone asks what a MyPet skilltree gives, which trees fit a pet, or wants to switch a pet's tree.
arguments:
  - name: type
    description: Pet type, e.g. Wolf
    required: false
---

# Skilltrees

A pet's skilltree decides which skills it gets as it levels: behaviour modes, damage, a backpack, ride,
pickup and so on. A pet without a tree has no skills.

1. `mypet_query {action: "skilltrees", type}` lists the trees for that pet type, in MyPet's order, with
   `required_level` and `max_level`. `automatic_assignment: true` means MyPet picks a tree on its own.
2. `mypet_query {player}` shows the pet's current `skilltree` and active `skills`.
3. To change it: `mypet_edit {action: "skilltree", player, pet, skilltree}` (operator; not from an
   `/agent` task). A tree for another pet type is refused with the list that fits.
4. Players choose their own tree in game with MyPet's `/petchooseskilltree`; point them there when
   they ask themselves.

Skilltree descriptions come from the server's MyPet config. The wiki explains the skills:
<https://wiki.mypet-plugin.com>.
