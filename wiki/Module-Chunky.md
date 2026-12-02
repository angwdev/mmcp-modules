# Chunky module

Lets an agent start, pause, resume and cancel world pre-generation, check how far each world has got, and set or
remove world borders.

[Chunky](https://www.spigotmc.org/resources/chunky.81534/) generates terrain ahead of time so players don't wait
for new chunks, and [ChunkyBorder](https://www.spigotmc.org/resources/chunkyborder.84278/) adds world borders.
Install `mmcp-chunky.jar` (module id `chunky`) next to Chunky. The border actions also need ChunkyBorder. The
settings are in `plugins/MMCP-Chunky/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `chunky_query` | READ | `tasks`: per world, whether a task runs and its last progress (percent, chunks, rate, ETA). `borders`: ChunkyBorder's borders (center, radius, shape) |
| `chunky_edit` | WRITE | Controls generation and borders |

| `chunky_edit` action | Arguments |
|---|---|
| `start` | `world`, `radius`, `center_x?` (default 0), `center_z?` (default 0), `shape?` (square or circle, default square), `pattern?` (concentric, loop, spiral or region, default concentric) |
| `pause`, `continue`, `cancel` | `world` |
| `border_set` | `world`, `center_x`, `center_z`, `radius`, `shape?` |
| `border_remove` | `world` |

## Example

```json
{"action": "start", "world": "world", "radius": 5000, "shape": "circle"}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `radius.min` | 16 | 1 to 30000000 | Smallest radius for `start` and `border_set` |
| `radius.max` | 100000 | 1 to 30000000 | Largest radius |

## Notes

Generation is heavy on CPU and disk. A large radius means hours of work and gigabytes of world files, so watch
`server_status` while it runs. When a task finishes, the module publishes `chunky.complete` on MMCP's event bus.
