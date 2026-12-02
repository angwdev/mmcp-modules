# Pets and the tools

Background: <https://wiki.mypet-plugin.com> (MyPet's own pages on pets, commands and skilltrees).

## How MyPet keeps pets

- A player gets a pet by leashing a mob MyPet allows (tamed, or weakened enough), from a pet shop,
  or from an admin. MyPet then owns the entity: it spawns, despawns and respawns it.
- Each player may have several pets. **Active** pets are loaded and can be out; how many depends on
  MyPet's config and the player's permissions. The others are **stored** in MyPet's database.
- An active pet has a **status**: `Here` (out, next to the owner), `Despawned` (put away) or `Dead`
  (it respawns after `respawn_seconds`).
- **Level and XP** grow while the pet fights or the owner plays. **Saturation** (0 to 100) is its
  hunger. A **skilltree** decides which skills it gets at which level.
- **Behaviour** (a skill) has modes: `Normal`, `Friendly` (never attacks), `Aggressive` (attacks
  everything near), `Raid` (only what the owner does not fight), `Farm` (only monsters), `Duel` (only
  other pets in duel mode). A pet only has the modes its tree and level give it.

## mypet_query

- `pets {player}`: active pets first (live values), then stored ones (last saved values). Out pets
  include `entity` (uuid and position). `selected` is the pet MyPet uses when a command names none.
- `skilltrees {type?, skilltree?}` (a short list; a type or a tree name gives descriptions), `types`, `backups`.

## mypet_command (owner actions)

| Action | What happens |
|---|---|
| `call` | Brings the pet out next to the owner. `outcome` is MyPet's answer; when `ok` is false, `meaning` and `what_to_do` explain it. |
| `send_away` | Puts the pet away (it stays active). |
| `stay` / `follow` | Makes it sit or follow. |
| `behavior {mode}` | Sets a behaviour mode the pet has. In an `/agent` task the owner also needs MyPet's permission for that mode. |
| `select {pet}` | Activates a stored pet and calls it. At the active-pet limit, MyPet stores the oldest active one. |
| `rename {name}` | MiniMessage colours and decorations only; MyPet's name filter may still replace it. |

## mypet_edit (operator actions)

`rename`, `add_xp {xp}` (up to 1000000000 by default), `set_level {level}` (up to MyPet's level cap
and 10000 by default), `heal`, `feed`, `skilltree {skilltree}` (only a tree that applies to the pet's
type). These are what MyPet's
`/petadmin` commands do; MyPet's own events still fire, so other plugins can refuse a change.

`pet` takes a UUID or a name; names match ignoring case and colours. Without it the selected pet is
used.
