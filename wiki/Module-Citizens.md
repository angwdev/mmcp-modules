# Citizens module

Lets an agent create NPCs from a description ("a baker who sells bread for emeralds by the fountain"), dress them,
give them speech and walking routes, and build their shops. At ADMIN it can also set the commands an NPC runs when
clicked. Every change is backed up first, and one NPC can be put back from any backup.

[Citizens](https://citizensnpcs.co/) adds NPCs: entities with names, skins, equipment, speech, paths and built-in
shops. Install `mmcp-citizens.jar` (module id `citizens`) next to it. The module uses Vault for money prices and
Sentinel for the `guard` template when they are installed. It waits until Citizens has loaded its NPCs before it
starts, and on startup it checks that the Citizens internals it relies on (shop fields) exist; if a Citizens update
renamed them, MMCP lists the module as `INCOMPATIBLE`. The settings are in `plugins/MMCP-Citizens/config.yml`.

The module comes with four skills (`citizens-shopkeeper`, `citizens-guard`, `citizens-npc-design`,
`citizens-troubleshooting`) and a five-page docs pack about NPCs, shops, click commands and backups, written in this
project's own words with links to the [Citizens wiki](https://wiki.citizensnpcs.co). It doesn't manage MMCP's own
agent bodies; those belong to MMCP's core tools, and `npc_query` doesn't list them.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `npc_query` | READ | `list` NPCs (filter with `name_contains` or `near: {x, y, z, world, radius}`, page with `limit`), `get {id}` one in full, or list `backups` |
| `npc_create` | WRITE | Creates and spawns an NPC: `name`, `location`, `type?` (default player), `skin?`, `template?`, `text?`, `profession?` |
| `npc_edit` | WRITE | Changes one thing about an NPC |
| `npc_shop` | WRITE | The NPC's own shop (Citizens' shop trait) |
| `npc_commands` | ADMIN, two-step | Commands the NPC runs when clicked |
| `npc_remove` | DESTRUCTIVE | `{id}`: deletes an NPC. Two-step |
| `npc_restore` | DESTRUCTIVE | `{backup, id}`: puts one NPC back as it was in a backup. Two-step |

Three deprecated aliases still work for older clients: `citizens_query` (READ, use `npc_query`), `citizens_edit`
(WRITE, use `npc_create` and `npc_edit`) and `citizens_remove` (DESTRUCTIVE, use `npc_remove`).

### Templates for `npc_create`

| Template | Sets up |
|---|---|
| `shopkeeper` | Looks at players, protected, an empty shop (add wares with `npc_shop set_item`) |
| `guard` | Looks at players and gets Sentinel's trait (Sentinel must be installed); configure it with the [Sentinel module](Module-Sentinel) |
| `greeter` | Looks at players, protected, says the `text` lines (default "Welcome!") to players who come close |
| `quest_giver` | Looks at players, protected, a yellow "!" above the name, says the `text` lines when clicked |

You can change these presets under `templates` in the settings.

### `npc_edit` actions

Every action takes `id`.

| Action | Arguments |
|---|---|
| `spawn` | `location?` (default: where it was) |
| `despawn` | |
| `teleport` | `location` |
| `rename` | `name` |
| `type` | `type` (entity type) |
| `skin` | `skin` (player name), or `texture` and `signature` |
| `equip` | `slot` (hand, off_hand, helmet, chestplate, leggings, boots, body), `item?` (none empties the slot) |
| `pose` | `pose` (stand, sit, sneak, sleep) |
| `look_close`, `protected`, `gravity`, `collision` | `enabled` |
| `holograms` | `lines[]`: lines above the name; `[]` clears them |
| `nameplate` | `visible` (true, false, hover) |
| `text` | `lines[]`, `random?`, `talk_close?`, `range?`, `speech_bubbles?` |
| `waypoints` | `mode` (linear, wander, none), `points[]?`, `cycle?`, `x_range?`, `y_range?` |
| `profession` | `profession` (villager NPCs) |
| `pause_pathfinding` (next release) | `enabled`, `pause_range?` (default 5), `pause_seconds?` (default 5), `right_click?`: a walking NPC stops while a player is near |

Text the NPC shows takes colour and style tags such as `<red>`, `<bold>`, `<gradient:...>` and `<br>`, plus the
Citizens placeholders `<p>` and `<npc>`. Any other tag is refused, click and hover tags included.

### `npc_shop` actions

Every action takes `id`.

| Action | Arguments |
|---|---|
| `get` | |
| `set` | `type?` (default, chest_1x9 to chest_4x9, trader), `title?`, `view_permission?`, `open_on_right_click?` |
| `set_item` | `slot`, `display`, `cost[]`, `page?`, `amount?` (1 to 64), `name?`, `lore?`, `result?`, `limit_per_player?`, `limit_total?`, and `type?` and `open_on_right_click?` as for `set` |
| `remove_item` | `page`, `slot` |
| `remove_page` | `page` |
| `clear` | |

Each `cost` or `result` entry has exactly one of `item` (with `amount`), `money` (Vault) or `levels` (XP levels).
Without `result` the buyer gets the displayed item. The `trader` type is the villager trade screen: item costs only,
at most two. The first item added to an empty shop turns on opening it by right-click. Three slots in the last row hold
the shop's page buttons, so `set_item` refuses them.

`npc_shop` can't create command or permission rewards. On a shop that already holds command, permission or
condition actions, it refuses to change `view_permission` or turn on right-click opening.

### Click commands

`npc_commands` has three actions: `add {id, command, hand?, as?, cooldown_seconds?, delay_ticks?, permission?,
cost?}`, `remove {id, command_id}` (the id comes from `npc_query get`) and `clear {id}`. `hand` defaults to a right
click and `as` to `player`.

`as` decides who runs the line: `player` (the clicker, with their own permissions), `op` (the clicker with operator
rights for that line) or `server` (the console). Because the lines run later with that power, the module checks each
one against MMCP's command policy and the caller's role when it is stored. With MMCP's default
`commands.stored-lines: same-as-run` that is the same check `command_run` gets; with `stored-lines: allowlist`,
`op` and `server` lines also need their command on `commands.allowlist`. Placeholders that Citizens turns into one safe word are accepted: `<p>` or `%player%` for the
clicker's name, `<id>` for the NPC id, `<player_uuid>`, and a few similar ones. Placeholders that turn into free
text (`<npc>`, `<owner>`, `<world>`, `<random_npc>`, `<random_world_player>`) and other `%...%` placeholders are
refused, because the command that would run can't be checked in advance.

## Example

A baker NPC with `npc_create`, then a shop slot with `npc_shop` (using the id `npc_create` returned) that sells
16 bread for 2 emeralds, at most 10 times per player:

```json
{"name": "<gold>Baker", "location": {"x": 100.5, "y": 64, "z": -20.5, "world": "world"},
 "type": "villager", "template": "shopkeeper", "profession": "farmer"}
```

```json
{"action": "set_item", "id": 12, "slot": 0, "display": "minecraft:bread", "amount": 16,
 "cost": [{"item": "minecraft:emerald", "amount": 2}], "limit_per_player": 10}
```

## Settings

Each key's allowed range is in the comment above it in the file.

| Key | Default | Meaning |
|---|---|---|
| `query.default-limit` / `query.max-limit` | 100 / 500 | NPCs per list |
| `query.default-radius` / `query.max-radius` | 32 / 512 | `near` search radius |
| `query.backups-listed` | 50 | Backups listed by `npc_query action=backups` |
| `text.max-name-length` | 64 | Longest NPC name |
| `text.max-lines` / `text.max-line-length` | 16 / 256 | Hologram and speech lines per call, and their length |
| `text.max-talk-range` | 32 | Largest talk-close range |
| `waypoints.max-points` / `waypoints.max-leg` | 64 / 128 | Points in a linear route, longest step between points |
| `waypoints.wander-default-x-range` / `wander-max-x-range` | 10 / 64 | Wander mode horizontal range |
| `waypoints.wander-default-y-range` / `wander-max-y-range` | 2 / 16 | Wander mode vertical range |
| `templates.<name>.look-close`, `.protected` | see file | What each `npc_create` template sets up (`shopkeeper`, `guard`, `greeter`, `quest-giver`) |
| `templates.greeter.lines`, `templates.quest-giver.lines`, `templates.quest-giver.marker` | see file | Default speech and the marker above the quest giver's name |
| `shops.max-pages` | 10 | Pages per shop |
| `shops.max-price-entries` | 8 | Entries per cost or result list |
| `shops.max-item-amount` | 576 | Items in one entry |
| `shops.max-money` / `shops.max-levels` | 1000000000 / 10000 | Largest money and XP level amounts |
| `shops.max-purchase-limit` | 100000 | Largest per-player or total purchase limit |
| `shops.max-title-length`, `max-item-name-length`, `max-lore-lines`, `max-lore-line-length` | 64, 64, 8, 128 | Shop text limits |
| `click-commands.max-command-length` | 512 | Longest click command |
| `click-commands.max-cooldown-seconds` | 31536000 | Longest cooldown (one year) |
| `click-commands.max-delay-ticks` | 72000 | Longest delay (one hour) |
| `click-commands.max-cost` | 1000000000 | Largest Vault cost per click |

## Notes

Before every change the module backs up Citizens' `saves.yml` and `shops.yml` under
`plugins/MMCP/backups/citizens/`, and each `npc_*` result names the backup it took. `npc_restore` restores one NPC
with the same id and UUID, traits, skin, text, waypoints, click commands and shop. If the NPC didn't exist in that
backup, restoring removes it, which undoes a create. The current state is backed up first.

Restoring a backup that holds click commands, or shop actions that run commands or grant permissions, needs an
ADMIN token, and the module checks each command line against MMCP's command policy again. The preview lists them.

Shop purchases are published on MMCP's event bus as `citizens.shop_purchase` (`events_poll`, `events_wait`).

There is no owner rule in this module: an in-game `/agent` task with WRITE can create or change any server NPC.
