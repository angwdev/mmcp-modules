# NPCs: create and edit

Official pages: <https://wiki.citizensnpcs.co/Commands>, <https://wiki.citizensnpcs.co/Traits>,
<https://wiki.citizensnpcs.co/Skins>, <https://wiki.citizensnpcs.co/Waypoints>.

## Creating

`npc_create {name, location, type?, skin?, template?, text?, profession?}` creates the NPC and spawns
it. The chunk at `location` must be loaded (near a player or an agent body). Blocks are whole numbers;
add 0.5 to x and z to stand the NPC in the middle of a block. `yaw` turns it (0 faces south, 90 west,
180 north, 270 east).

- `type` is any living entity: `player` (the default, can wear a skin), `villager`, `iron_golem`, `fox`, ...
- `skin` is a player name. Citizens fetches that player's skin from Mojang; it can take a few seconds.
- `profession` only applies to `villager` and `zombie_villager`.

Templates set an NPC up for a job:

| Template | What it gets |
|---|---|
| `shopkeeper` | Looks at nearby players, cannot be hurt, has an empty shop. Add wares with `npc_shop set_item`. |
| `guard` | Sentinel's combat trait (Sentinel must be installed). Set targets with `sentinel_edit`. |
| `greeter` | Looks at players and speaks the `text` lines to anyone who comes close. |
| `quest_giver` | Looks at players, a yellow "!" above its name, speaks the `text` lines when clicked. |

These are the defaults. The server owner can change what each template sets up, and the lines a
greeter or quest giver says when no `text` is given, under `templates:` in
`plugins/MMCP-Citizens/config.yml`.

## Editing

`npc_edit {action, id, ...}` changes one thing per call:

| Action | Arguments | Notes |
|---|---|---|
| `spawn`, `despawn` | `location?` | Despawned NPCs keep their data. |
| `teleport` | `location` | Spawns it there if it was despawned. |
| `rename` | `name` | |
| `type` | `type` | Citizens respawns the entity. |
| `skin` | `skin`, or `texture` + `signature` | A texture value and signature come from a skin site or `/npc skin --url`. |
| `equip` | `slot`, `item?` | Slots: hand, off_hand, helmet, chestplate, leggings, boots, body. No item empties the slot. |
| `pose` | `pose` | stand, sit, sneak, sleep. |
| `look_close` | `enabled` | Turns its head toward nearby players. |
| `holograms` | `lines` | Lines shown above the name; `[]` removes them. Colour tags work. |
| `nameplate` | `visible` | `true`, `false` or `hover` (only when looked at). |
| `protected` | `enabled` | Protected NPCs cannot be hurt or pushed. |
| `gravity` | `enabled` | Without gravity an NPC can float. |
| `collision` | `enabled` | Whether players bump into it. |
| `text` | `lines`, `random?`, `talk_close?`, `range?`, `speech_bubbles?` | What it says. See below. |
| `waypoints` | `mode`, `points?`, `cycle?`, `x_range?`, `y_range?` | Where it walks. See below. |
| `profession` | `profession` | Villager NPCs. |

### Speech (text)

The NPC says one line at a time: in order, or at random with `random: true`. With `talk_close: true` it
speaks to players who walk within `range` blocks (Citizens' default is 5). Otherwise it speaks when
right-clicked. `<br>` splits a line in two, and `speech_bubbles: true` shows lines above its head instead
of in chat.

### Waypoints

- `linear`: the NPC walks `points` in order, then starts again from the first. With `cycle: true` it
  walks back the way it came instead. Points stay in the NPC's world and may be at most 128 blocks
  apart (`waypoints.max-leg`), 64 points at most (`waypoints.max-points`); put points in between for
  longer routes.
- `wander`: it roams within `x_range` blocks sideways and `y_range` up and down of where it is.
- `none`: it stands still.

Walking needs the chunks along the route loaded, which usually means a player nearby.
