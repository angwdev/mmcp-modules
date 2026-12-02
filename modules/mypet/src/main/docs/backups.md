# Backups

`mypet_remove` writes the pet's full record before it deletes anything: MyPet's own snapshot of the
pet (UUID, owner, type, name, world group, XP, health, saturation, respawn timer, skilltree, every
skill's state such as the backpack contents, and MyPet's extra data such as equipment). It is a small
compressed NBT file kept under `plugins/MMCP/backups/mypet/<id>/` like other MMCP backups (the newest
`backups.keep` are kept).

Removing does not drop the backpack or gear on the ground (MyPet's `/petadmin remove` may, depending on
its config): they stay in the backup, so restoring gives them back once instead of twice.

`mypet_restore {backup}`:
- The owner must be online (MyPet only loads an online player's pets).
- A pet with the same UUID must not exist; restore never overwrites a pet.
- The pet comes back **stored**. `mypet_command {action: "select", pet}` brings it out.
- A skilltree that no longer exists on the server leaves the pet without one.

`mypet_query {action: "backups"}` lists the backups, newest first.
