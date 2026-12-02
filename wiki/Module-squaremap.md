# squaremap module

Lets an agent draw rectangles, circles, polygons and pins on the server's web map, for example to mark a claim, an
event area or a shop, and remove them again. It can also list which worlds the map renders.

[squaremap](https://github.com/jpenilla/squaremap) renders the worlds as a web map. Install `mmcp-squaremap.jar`
(module id `squaremap`) next to it. The module draws only on a layer of its own, labelled "MMCP" by default. The
settings are in `plugins/MMCP-squaremap/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `squaremap_query` | READ | `worlds`: the worlds on the web map. `markers {world?}`: MMCP's markers |
| `squaremap_edit` | WRITE | Draws or removes markers on the MMCP layer |

| `squaremap_edit` action | Arguments |
|---|---|
| `rectangle` | `id`, `x1`, `z1`, `x2`, `z2` |
| `circle` | `id`, `x`, `z`, `radius` |
| `polygon` | `id`, `points: [[x, z], ...]` (at least 3) |
| `icon` | `id`, `x`, `z` |
| `remove` | `id` |
| `clear` | |

Every action also takes `world?`. Drawing actions take `tooltip` (plain text shown on hover), `color` (`#RRGGBB`) and
`fill_opacity` (0 to 1). Marker ids are up to 48 characters of `a-z`, `0-9`, `_` and `-`.

## Example

```json
{"action": "rectangle", "world": "world", "id": "market", "x1": 100, "z1": -50, "x2": 160, "z2": 10,
 "tooltip": "Market square", "color": "#E8A33D", "fill_opacity": 0.3}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `layer.label` | `MMCP` | text | Name in the map's layer list |
| `layer.show-controls` | true | | Whether the layer can be toggled |
| `layer.default-hidden` | false | | Whether it starts hidden |
| `layer.priority` | 50 | 0 to 10000 | Position in the layer list |
| `layer.z-index` | 250 | 0 to 10000 | Drawing order against other layers |
| `markers.max-radius` | 100000 | 1 to 30000000 | Largest circle radius |
| `markers.max-polygon-points` | 500 | 3 to 10000 | Most polygon corners |
| `markers.max-tooltip-length` | 300 | 1 to 10000 | Longest tooltip |

## Notes

Markers are kept in memory, so they are gone after a restart; `mmcp_catalog` reports this gap. squaremap shows a
change at its next marker update.
