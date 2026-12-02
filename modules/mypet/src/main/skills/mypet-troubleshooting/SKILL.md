---
name: mypet-troubleshooting
description: Use when a MyPet pet will not come, vanished, is missing from the list, or a mypet_* tool refused.
arguments:
  - name: player
    description: The pet's owner
    required: true
---

# Fix a MyPet problem

Start with `mypet_query {player}`.

| Symptom | Check | Fix |
|---|---|---|
| `call` says `NoSpace` | The owner stands in a tight spot. | Move to open ground, call again. |
| `Flying` / `Spectator` / `OwnerDead` | The owner's state. | Land, change game mode, respawn; then call. |
| `Dead` | `respawn_seconds`. | Wait. An operator can use MyPet's `/petadmin respawn`. |
| `WrongWorldGroup` | `world_group` of the player and of the pet. | Pets live in world groups; go back, or `select` a pet of this group. |
| `NotAllowed` / `Canceled` | A region, arena or plugin forbids pets here. | Leave that area. |
| `Peaceful` | Difficulty is peaceful and the pet is a hostile mob. | Not fixable by the pet tools. |
| Pet not listed | `stored_pets_error`? It may be in the database only; or it was removed. | `mypet_query {action: "backups"}`, then `mypet_restore`. |
| `behavior` refused | `behavior_modes`. | The tree or level does not give that mode yet. |
| FORBIDDEN in an `/agent` task | It is someone else's pet, or an operator action. | Only the asking player's own pets; XP, levels, heal, feed need an operator. |
| Body will not attack it | It is a pet. | By design; only the owner's own task may. |

`TIMEOUT_MAY_COMPLETE` means MyPet's database was busy saving (the wait is `database.timeout-seconds`
in the module's config.yml, default 5): wait a few seconds and read again before retrying a change.

Reference: `mmcp://docs/mypet/index`; MyPet's wiki: <https://wiki.mypet-plugin.com>.
