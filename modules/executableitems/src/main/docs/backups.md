# Backups and restore

Before any change, the item's file is copied to `plugins/MMCP/backups/executableitems/<backup id>/`; every result
names its `backup`. For a new item the backup records that the file did not exist.

- `ei_restore {backup}` puts back every item file in that backup and reloads those items. An item the backup recorded
  as missing (created afterwards) is deleted again.
- `ei_restore {id}` uses the newest backup holding that item. The preview names the backup it chose; if a newer
  backup of the item appears before the confirmation, the confirmation is refused and a new preview is needed.
- `ei_restore` with no arguments lists recent backups.
- The files a restore replaces are backed up first (label `before ei_restore <backup id>`), so a restore can be
  undone: name that backup by its id. `ei_restore {id}` never picks such a backup by itself, so repeating it does not
  undo the restore.
- If a file cannot be put back, the restore stops there: the files already restored are reloaded, and the error's
  details list what was restored and what was not.

`ei_remove` backs the file up and then deletes the item: ExecutableItems' own delete removes the file as well. Copies of
the item already in inventories stop working as custom items until it is restored.

MMCP keeps the newest `backups.keep` backups per module (MMCP's config.yml).
