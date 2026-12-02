# WorldGuard module

Lets an agent look up the regions at a spot or a player's regions, explain who may build there and why, create
regions, set flags, and add or remove owners and members. It also gives MMCP a protection check, so the in-game
agent body can't grief inside regions where it isn't allowed.

[WorldGuard](https://modrinth.com/plugin/worldguard) protects areas of a world (regions) and controls what happens
inside them through flags (building, PvP, entry, greeting messages and many more), with owners and members who are
exempt from some rules. Install `mmcp-worldguard.jar` (module id `worldguard`) next to it. The module is compiled
against the WorldGuard 7.0 API. The settings are in `plugins/MMCP-WorldGuard/config.yml` (`config-version: 2` in
the next release).

Features marked "(next release)" are in the source tree but not in a published release yet. In the next release
every change is backed up first and can be undone with `worldguard_restore`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `worldguard_query` | READ | Reads regions, flags, owners and who may do what where |
| `worldguard_edit` | WRITE | Creates and edits regions, flags and members; WorldGuard saves the change right away |
| `worldguard_remove` | DESTRUCTIVE | `{region, world?}`: removes a region. Its children stay, with no parent. Two-step |
| `worldguard_restore` (next release) | DESTRUCTIVE | `{backup}`: restores a region from a backup, which undoes an edit, a create or a remove. Two-step |

`world` defaults to the main world. In the next release, `at`, `can` and `test` called with a `player` use that
player's world. Text flag values (greeting, farewell, deny messages) come back marked as untrusted text.

| `worldguard_query` action | Arguments | Returns |
|---|---|---|
| `list` | `prefix?`, `limit?`; next release: `player?`, `x`, `y`, `z`, `radius?` | Region ids, priority and bounds. Next release: `player` keeps only regions they own or are a member of; `x`, `y`, `z` lists regions within `radius`, nearest first |
| `get` | `region` | Shape, bounds, priority, parent, owners, members, flags. Next release: the whole parent chain and the children |
| `at` | `x`, `y`, `z`; next release: or `player` | Regions at the block, highest priority first, and whether a non-member may build. Next release: the player's role in each and the flags in effect there |
| `can` (next release) | `x`, `y`, `z` or `player`, `check?` | Whether the player (or the agent body; without one, a non-member) may `build`, `break`, `place`, `use`, `container`, `pvp`, `animals`, `entity`, `vehicle`, `entry` or `exit` there. Each "no" names the deciding flag and region, or says the player isn't a member |
| `test` | `flag`, `x`, `y`, `z` (next release: or `player`) | The effective value of any flag there; next release: and which regions set it |
| `flags` (next release) | `prefix?` | Flag names grouped by value type, with the value syntax for each |
| `backups` (next release) | `region?` | Backups taken before edits, for `worldguard_restore` |

In the next release, the `player` for `at`, `can` and `test` must be online (or a spawned NPC). `list` near
`x`, `y`, `z` searches a cube of `radius` blocks each way and needs all three coordinates.

### `worldguard_edit` actions

| Action | Arguments | Effect |
|---|---|---|
| `create` | `region`, shape, `priority?`; next release: `parent?`, `player?`, `group?` (who become owners) | New region |
| `redefine` | `region`, shape | New bounds; owners, members, flags, priority and parent are kept |
| `add_owner`, `remove_owner`, `add_member`, `remove_member` | `region`, `player`; next release: `group`, and several comma-separated names | Players by name (they must have joined before) or UUID; `group` is a permission group. Next release: online NPCs such as the agent body work too |
| `set_flag` | `region`, `flag`, `value?`; next release: `applies_to?`, or `flags: {name: value or null}` for several at once | The value in WorldGuard's `/rg flag` syntax (`deny`, `Welcome!`); no value clears the flag. Next release: `x,y,z` for a teleport location. `applies_to`: members, owners, nonmembers, nonowners, all, none |
| `set_priority` | `region`, `priority` | |
| `set_parent` | `region`, `parent?` | Omit `parent` to clear it |

In the current release a region is a cuboid given by `min` and `max` corners (`{x, y, z}`), and its height is
exactly what the corners say. The next release clamps heights to the world and adds more shapes:

| Shape | Arguments |
|---|---|
| Cuboid by corners | `min`, `max` |
| Cuboid around a point | `center` (`{x, y, z}`), `radius` (blocks each way, so a cube unless `y_min`/`y_max` are given) |
| Polygon | `points: [{x, z}, ...]` (at least 3, in order); full world height unless `y_min`/`y_max` are given |
| Any shape | `y_min`, `y_max`, or `full_height: true` (from the world's bottom to its top) |

## Example

A region for a market, made from a polygon (next release), owned by the `builders` group:

```json
{"action": "create", "region": "market", "points": [{"x": 0, "z": 0}, {"x": 40, "z": 0}, {"x": 40, "z": 30}, {"x": 0, "z": 30}],
 "y_min": 60, "y_max": 100, "priority": 10, "group": "builders"}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `query.default-limit` | 100 | 1 to 100000 | Regions `list` returns without a `limit` |
| `query.max-limit` | 1000 | 1 to 100000 | Most regions one `list` may ask for |
| `query.near-default-radius` (next release) | 64 | 1 to 30000000 | `list` near x, y, z: radius when none is given |
| `query.near-max-radius` (next release) | 1024 | 1 to 30000000 | `list` near x, y, z: largest radius |
| `query.backups-listed` (next release) | 50 | 1 to 10000 | Most backups `backups` lists |
| `query.max-children-listed` (next release) | 50 | 0 to 10000 | Most child ids `get` lists (the total is still given) |
| `timeouts.save-ms` | 10000 | 1000 to 300000 | Wait for WorldGuard to save a world's regions after a change; a longer save keeps running |
| `edit.max-radius` (next release) | 1024 | 0 to 30000000 | Largest `radius` with `center` |
| `edit.max-polygon-points` (next release) | 256 | 3 to 100000 | Most polygon corners |
| `edit.max-names` (next release) | 32 | 1 to 10000 | Most players, and most groups, one owner or member change may name |
| `edit.max-flags` (next release) | 32 | 1 to 1000 | Most flags one `set_flag` call may change |
| `backups.before-edits` (next release) | true | | Back a region up before every `worldguard_edit` change. `worldguard_remove` and `worldguard_restore` always back up first |
| `guard.blocked-flag-words` | `[command, console]` | list | `set_flag` refuses flags whose name contains one of these words. Next release: restoring a backup that holds such a flag with a value the region doesn't have now also needs an ADMIN token |

## Notes

MMCP's agent body is a Citizens NPC, and WorldGuard normally lets NPC-marked players bypass build protection. The
module's check ignores that bypass and tests the body like a real player, so the body can't break, place, use, open
containers, hurt animals, interact with entities, break item frames, paintings and armor stands, damage vehicles or fight players where it couldn't as a
player. The body's own ownership or membership counts, so making it a member of a region lets it work there.
Fighting hostile mobs is never blocked. A refusal is `FORBIDDEN` with the region ids, and `mmcp_catalog` shows
`protection_check: active`.

`set_flag` refuses flags that run commands, and any others whose name matches `guard.blocked-flag-words`, for every
caller. Set those at ADMIN through MMCP's `command_run` with `/rg flag`.

In the next release, backups are stored under `plugins/MMCP/backups/worldguard/` in WorldGuard's own region format,
so every flag, custom flags included, round-trips whether WorldGuard stores regions in YAML or SQL. Only cuboid,
polygon and global regions can be backed up. A backup of a region that didn't exist yet restores by removing the
region (undoing a create). Restoring backs up the current state first and gives the region back to the children
that had it as parent. Edit, remove and restore backups share MMCP's `backups.keep`, so with `before-edits` on,
routine edits can push out an older backup.
