# PlaceholderAPI module

Lets an agent fill in `%placeholders%` as a given player would see them, which gives it read access to values from
plugins that have no module of their own: a balance, a rank, a statistic. It can also list the installed
expansions.

[PlaceholderAPI](https://github.com/PlaceholderAPI/PlaceholderAPI) lets plugins share values as placeholders,
provided by installable expansions. Install `mmcp-placeholderapi.jar` (module id `placeholderapi`) next to it. The
settings are in `plugins/MMCP-PlaceholderAPI/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `placeholderapi_query` | READ | Fills in placeholders in a text, or lists installed expansions |

| Action | Arguments | Returns |
|---|---|---|
| `parse` | `text`, `player?` | The text with placeholders filled in for that player, online or offline (some placeholders need the player online) |
| `expansions` | | Installed expansions with their identifiers and versions |

## Example

```json
{"action": "parse", "player": "Steve", "text": "%vault_eco_balance% %player_world%"}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `parse.max-length` | 2000 | 1 to 100000 | Longest text `parse` accepts |
| `guard.code-expansions` | `[javascript, js, jsexpansion, groovy]` | list | Expansions whose placeholders are refused because they evaluate code; case is ignored |

## Notes

The module refuses placeholders of code-running expansions (`%javascript_...%`, `{javascript_...}`). If you install
another expansion that runs code, add it to `guard.code-expansions`.

Results come back as untrusted text.
