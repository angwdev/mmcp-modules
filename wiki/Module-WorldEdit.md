# WorldEdit module

Lets an agent save a build as a schematic, paste schematics, and fill or replace blocks in a box, with every edit
capped in size and undoable. The next release adds counting blocks, walls, faces, overlays, smoothing, stacking,
moving and copying.

[WorldEdit](https://modrinth.com/plugin/worldedit) is the standard in-game map editor: it fills, replaces and copies
regions of blocks and saves them as schematic files.
[FastAsyncWorldEdit](https://modrinth.com/plugin/fastasyncworldedit) (FAWE) is a fork that runs edits off the server
thread. Install `mmcp-worldedit.jar` (module id `worldedit`) next to FAWE. In the next release the module uses only
API that WorldEdit 7.3+ and FAWE 2.x share and keeps FAWE-only calls apart, so it runs on plain WorldEdit too. The
settings are in `plugins/MMCP-WorldEdit/config.yml` (`config-version: 2` in the next release).

Features marked "(next release)" are in the source tree but not in a published release yet.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `worldedit_query` | READ | Reads WorldEdit data: `action`, `name`, `pattern`, `mask`; next release also `min`, `max`, `world`, `top` |
| `worldedit_edit` | WRITE | `save_schematic {name, min, max, world?}`: saves the blocks in a box as a new schematic; it never overwrites a file. Next release: `at` |
| `worldedit_apply` | DESTRUCTIVE, long-running | Bulk block edits. Two-step: a preview, then the same call with `confirm_token` |

Positions (`min`, `max`, `at`) are `{x, y, z}` block positions, and `min` and `max` are inclusive corners.

| `worldedit_query` action | Arguments | Returns |
|---|---|---|
| `info` | | Whether FAWE or WorldEdit runs, the limits, and MMCP's edits that can be undone |
| `schematics` | `name?` | Saved schematic files. Next release: `name` filters, and each file shows its dimensions and size ("name WxHxL (size)") |
| `schematic` | `name`; `top?` (next release) | Size and origin; next release also its block palette (up to `limits.count-max-blocks`) |
| `count` (next release) | `min`, `max`, `world?`, `mask?`, `top?` | Block palette of a box; with `mask`, only the matching blocks |
| `validate` | `pattern?`, `mask?` | Whether WorldEdit syntax such as `50%stone,50%andesite` or `!air` parses |

### `worldedit_apply` actions

Box actions take `min`, `max` and `world?`.

| Action | Arguments | Effect |
|---|---|---|
| `set` | `pattern` | Fill the box, for example `stone` or `70%grass_block,30%dirt` |
| `replace` | `mask`, `pattern` | Change only blocks matching the mask, for example `dirt,gravel`, `!air`, `#existing` |
| `walls` (next release) | `pattern` | The four sides of the box |
| `faces` (next release) | `pattern` | All six sides |
| `overlay` (next release) | `pattern` | One layer on top of each column |
| `naturalize` (next release) | | Grass, dirt and stone layers |
| `smooth` (next release) | `iterations?` (default 1), `mask?` | Smooth terrain heights |
| `stack` (next release) | `direction` (up, down, north, south, east, west), `count?` (default 1), `ignore_air?` (default false) | Repeat the box beside itself |
| `move` (next release) | `at`, `pattern?` (default air), `ignore_air?` (default false) | Move the box so its min corner is at `at`; `pattern` fills what it leaves |
| `copy` (next release) | `at`, `to_world?`, `rotate?`, `flip?`, `ignore_air?` (default true) | Copy the box so its min corner lands on `at`, also into another world |
| `paste` | `name`, `at`, `world?`, `ignore_air?` (default true); `rotate?`, `flip?` (next release) | Paste a schematic with its origin at `at` |
| `undo` | `edit_id?` | Undo one of MMCP's own recent edits (default: the latest) |

In the next release, `rotate` is a multiple of 90 degrees, clockwise seen from above (negative values turn the other
way), and `flip` is `x`, `y` or `z`, applied before rotating.

Each applied edit returns an `edit_id` for `undo`. In the next release the preview gives the target box and the
most blocks the edit may change, and for boxes up to `limits.preview-scan-max-blocks` it also reads what is there
now: how many blocks a replace matches, or how many a set, paste, copy, move or stack overwrites.

## Example

```json
{"action": "replace", "min": {"x": 0, "y": 60, "z": 0}, "max": {"x": 31, "y": 75, "z": 31},
 "mask": "dirt,gravel", "pattern": "70%stone,30%andesite"}
```

This returns a preview and a `confirm_token`. Send the same arguments plus `"confirm_token"` to run it.

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `limits.max-blocks-multiplier` | 8 | 1 to 64 | Most blocks one edit, paste or schematic save may change or copy, as a multiple of MMCP's `limits.block-fill-max` |
| `limits.count-max-blocks` (next release) | 1000000 | 1000 to 100000000 | Largest box `count` reads, and largest schematic whose blocks `schematic` counts |
| `limits.preview-scan-max-blocks` (next release) | 250000 | 0 to 10000000 | Box size up to which a preview reads the blocks there now; 0 turns it off |
| `limits.palette-max-entries` (next release) | 30 | 1 to 200 | Most entries a palette lists; the rest are summed |
| `limits.stack-max-count` (next release) | 32 | 1 to 1000 | Most copies one `stack` makes |
| `limits.smooth-max-iterations` (next release) | 10 | 1 to 100 | Most passes one `smooth` makes |
| `limits.schematics-listed` (next release) | 200 | 1 to 5000 | Most files `schematics` lists |
| `limits.schematic-read-max-kb` (next release) | 2048 | 0 to 1048576 | Files up to this size get their dimensions read for the list (then remembered until the file changes); 0 never reads |
| `limits.schematic-read-budget-ms` (next release) | 2000 | 0 to 60000 | Time one listing may spend reading dimensions; the rest are listed without them |
| `history.size` | 10 | 1 to 100 | How many of MMCP's recent edits are kept for `undo` |
| `timeouts.fawe-ms` | 120000 | 1000 to 600000 | Wait for an edit under FAWE (runs off the server thread); a longer edit keeps running and can still be undone |
| `timeouts.worldedit-ms` | 60000 | 1000 to 600000 | Wait for an edit under stock WorldEdit (runs on the server thread) |
| `guard.blocked-pattern-words` | `[command_block]` | list | Patterns containing one of these words are refused. `command_block` also covers chain and repeating command blocks. Applies to set, replace and validate; next release also to walls, faces, overlay and move |

## Notes

Every edit session gets MMCP's change cap: MMCP's `limits.block-fill-max` (32768 by default) times
`limits.max-blocks-multiplier` (8). A call that may change more is refused with `LIMIT_EXCEEDED`, so split it into
smaller boxes. `worldedit_query action=info` shows the current cap. In the next release a paste with `ignore_air`
counts only the schematic's non-air blocks against the cap, when the schematic is no larger than
`limits.preview-scan-max-blocks`.

FAWE ignores the normal session limit for edits without a player. In the next release the module gives each FAWE
session its own copy of FAWE's limit with MMCP's cap, keeps history on so undo works, and lets FAWE stop an edit when
the server runs low on memory. If FAWE cancels an edit, the error names FAWE's reason.

In the next release the module also runs on stock WorldEdit without FAWE, making FAWE-only calls only when FAWE is
the running implementation. Under stock WorldEdit, edits and counts run on the server thread, so large ones pause
the server while they run.

Undo covers only MMCP's own edits from this server run (the last `history.size`), not edits players made. In the
next release an undo restores the whole edit even if the cap was lowered since.

Schematics are read from and written to the `schematics` folder of the running WorldEdit or FAWE plugin. Names are
up to 64 letters, digits, `_` or `-`; a name without an extension means `<name>.schem`, and older `.schematic`
files are found too.

The pattern guard refuses command blocks for every caller of these tools, ADMIN included. To place command blocks,
use MMCP's `command_run` with WorldEdit's own commands. The guard only reads pattern text, so a paste (or, in the
next release, a copy, stack or move) can still carry command blocks that are already in the schematic or the box.
