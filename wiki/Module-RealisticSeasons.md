# RealisticSeasons module

Lets an agent read a world's season, date, clock and active events, check a player's body temperature or the air
temperature anywhere, change the season or date, and warm up or cool down a player for a while.

[RealisticSeasons](https://builtbybit.com/resources/realisticseasons.57767/) adds seasons, a calendar, and body and
air temperature to worlds. Install `mmcp-realisticseasons.jar` (module id `realisticseasons`) next to it. The
settings are in `plugins/MMCP-RealisticSeasons/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `realisticseasons_query` | READ | For `world?`: season, date, month and weekday names, clock, active events. With `player`: their temperature and the air temperature where they stand. With `x`, `y`, `z`: the air temperature there |
| `realisticseasons_edit` | WRITE | Changes the season, the date or a player's temperature |

| `realisticseasons_edit` action | Arguments |
|---|---|
| `set_season` | `world?`, `season` (winter, spring, summer, fall) |
| `set_date` | `world?`, `day`, `month`, `year?` |
| `temperature_effect` | `player`, `degrees`, `seconds`: a temporary change either way |

## Example

```json
{"action": "set_season", "world": "world", "season": "winter"}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `temperature-effect.max-degrees` | 100 | 1 to 1000 | Largest change either way |
| `temperature-effect.max-seconds` | 86400 | 1 to 604800 | Longest effect |

## Notes

If the plugin ignores a change, the result says so. Fall back to its own commands then
(`command_search plugin=RealisticSeasons`).

In an in-game `/agent` task below ADMIN, `temperature_effect` only acts on the asking player.
