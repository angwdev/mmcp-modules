# mcMMO module

Lets an agent read a player's mcMMO skill levels, power level and party, give skill XP or set a skill level. It
works for offline players too.

[mcMMO](https://www.mcmmo.org/) adds RPG-style skills (mining, woodcutting, swords and more) that level up as
players use them. Install `mmcp-mcmmo.jar` (module id `mcmmo`) next to it. The settings are in
`plugins/MMCP-mcMMO/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `mcmmo_query` | READ | `{player}`: every skill level, the power level, and the party (online players). Offline players come from stored data |
| `mcmmo_edit` | WRITE | `add_xp {player, skill, xp}` gives raw skill XP; `set_level {player, skill, level}` sets a level |

## Example

```json
{"action": "add_xp", "player": "Steve", "skill": "mining", "xp": 5000}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `timeouts.database-ms` | 15000 | 1000 to 300000 | Wait for mcMMO's database when loading or saving an offline player's profile |
| `limits.max-xp` | 10000000 | 1 to 1000000000 | Most raw XP one `add_xp` gives |
| `limits.max-level` | 100000 | 1 to 10000000 | Highest level `set_level` sets |

## Notes

In an in-game `/agent` task below ADMIN, `mcmmo_edit` only acts on the asking player's own skills.
