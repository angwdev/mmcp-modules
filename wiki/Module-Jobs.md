# Jobs module

Lets an agent list the server's jobs, look up a player's jobs, levels, XP and points, and make them join or leave a
job, promote or demote them, or give them job XP.

[Jobs Reborn](https://www.spigotmc.org/resources/4216/) lets players join jobs such as miner or farmer and earn
money, XP and levels for work that fits the job. It needs its library
[CMILib](https://www.spigotmc.org/resources/cmilib.87610/). Install `mmcp-jobs.jar` (module id `jobs`) when both
are running. The settings are in `plugins/MMCP-Jobs/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `jobs_query` | READ | Without `player`: every job (name, max level, max slots). With `player`: their jobs (level, XP and XP to the next level), total levels and points |
| `jobs_edit` | WRITE | Changes a player's jobs |

| `jobs_edit` action | Arguments |
|---|---|
| `join`, `leave` | `player`, `job` |
| `promote`, `demote` | `player`, `job`, `levels?` (default 1) |
| `add_xp` | `player`, `job`, `xp` |

## Example

```json
{"action": "promote", "player": "Steve", "job": "Miner", "levels": 2}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `limits.max-levels` | 1000 | 1 to 1000000 | Most levels one promote or demote moves |
| `limits.max-xp` | 1000000000 | 1 to 1000000000000 | Most XP one `add_xp` gives |

## Notes

Jobs' API doesn't expose boosts, and `mmcp_catalog` reports that gap. Use Jobs' own commands for boosts:
`command_search plugin=Jobs` finds the syntax, and running them needs ADMIN.

In an in-game `/agent` task below ADMIN, `jobs_edit` only acts on the asking player's own jobs.
