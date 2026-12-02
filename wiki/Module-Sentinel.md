# Sentinel module

Lets an agent turn a Citizens NPC into a guard, choose what it attacks, ignores or runs from, tune its health,
damage, armor, range and speed, and have it guard a player.

[Sentinel](https://github.com/mcmonkeyprojects/Sentinel) is an add-on for [Citizens](https://citizensnpcs.co/)
that makes NPCs fight: it gives them combat stats and lists of targets, ignores and avoids. Install
`mmcp-sentinel.jar` (module id `sentinel`) when both plugins are running. The module waits until Citizens has
loaded its NPCs before it starts. Use it with the [Citizens module](Module-Citizens), whose `guard` template adds
the Sentinel trait. The settings are in `plugins/MMCP-Sentinel/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `sentinel_query` | READ | `{id}` (Citizens NPC id): health, damage, armor, range, attack rate, respawn time in ticks, invincibility, speed, guarded player, and the target, ignore and avoid lists |
| `sentinel_edit` | WRITE | Makes an NPC a Sentinel guard and sets what it attacks and its stats |

| `sentinel_edit` action | Arguments | Effect |
|---|---|---|
| `enable` | `id` | Adds the Sentinel trait |
| `add_target`, `remove_target`, `add_ignore`, `remove_ignore`, `add_avoid`, `remove_avoid` | `id`, `value` | Uses Sentinel's target syntax, such as `monsters`, `players`, `npcs`, `zombie`, `player:NAME` |
| `stats` | `id`, `health?`, `damage?` (-1 = automatic), `armor?` (-1 to 1), `range?`, `attack_rate_ticks?`, `respawn_seconds?` (-1 = never), `invincible?`, `speed?` | |
| `guard` | `id`, `player` | Guard that player |
| `unguard` | `id` | Stop guarding |

## Example

```json
{"id": 12, "action": "stats", "health": 40, "damage": 6, "range": 24, "respawn_seconds": 60}
```

## Settings

These are the highest values `stats` may set. A call above one is refused.

| Key | Default | Range | Meaning |
|---|---|---|---|
| `stats.max-health` | 2048 | 1 to 1000000 | In half-hearts. Paper also caps it (`spigot.yml` `settings.attribute.maxHealth.max`) |
| `stats.max-damage` | 1000 | 0 to 1000000 | Per hit, in half-hearts (-1, automatic, is always allowed) |
| `stats.max-range` | 200 | 1 to 1000 | Blocks at which the guard sees and attacks |
| `stats.max-attack-rate-ticks` | 2000 | 1 to 72000 | Longest time between attacks |
| `stats.max-respawn-seconds` | 86400 | 1 to 31536000 | Longest respawn delay (-1, never respawn, is always allowed) |
| `stats.max-speed` | 10 | 0 to 100 | Highest movement speed (1 = normal) |

## Notes

The module only edits server NPCs; it refuses MMCP's agent bodies. Unlike the Citizens module it takes no backup,
and it doesn't save Citizens' data right away, so the change is written at Citizens' next save.
