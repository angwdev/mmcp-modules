# Backups and restore

Before every change, the module saves Citizens' current state and copies `plugins/Citizens/saves.yml`
(the NPCs) and `plugins/Citizens/shops.yml` (their shops) into `plugins/MMCP/backups/citizens/<backup>/`.
Every result names that backup as `backup`. A snapshot identical to the previous one is not stored
again, and the newest `backups.keep` snapshots (MMCP's config.yml, default 50) are kept.

`npc_query {action: "backups"}` lists them, newest first, with the call that made each.

## Restoring one NPC

`npc_restore {backup, id}` puts that NPC back as it was in the backup: the same id and UUID, its place,
traits, skin, text, waypoints, click commands and shop. Whatever the NPC is now is backed up first, so
a restore can itself be undone.

- To undo a change, restore from the backup that change returned.
- To bring back a removed NPC, use the backup `npc_remove` returned.
- To undo a creation, restore the new NPC's id from the backup `npc_create` returned. The NPC did not
  exist then, so restoring removes it.

Restore is DESTRUCTIVE and two-step: the preview shows what the backup holds and what it replaces.

A backup can hold click commands, and shop actions that run commands or grant permissions (made in
game). Restoring stores them again, so for such a backup `npc_restore` needs an ADMIN token, and every
command line must pass MMCP's command policy as it is now, as in `npc_commands`. The preview lists the
lines (`command_lines`, `shop_actions`) and, under `would_be_refused`, the ones that stop the restore.
A backup without them restores with a DESTRUCTIVE token as before.
