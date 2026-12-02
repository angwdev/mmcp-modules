# UnlimitedNameTags module

Lets an agent hide or show an online player's name tag, or refresh it after their data changed.

[UnlimitedNameTags](https://github.com/alexdev03/UnlimitedNametags) replaces the name tags above players with
custom, multi-line tags. Install `mmcp-unlimitednametags.jar` (module id `unlimitednametags`) next to it. This
module has no settings, so it creates no `config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `unlimitednametags_edit` | WRITE | `hide`, `show` or `refresh` an online player's name tag |

## Example

```json
{"action": "hide", "player": "Steve"}
```

## Notes

In an in-game `/agent` task below ADMIN, it only acts on the asking player's own name tag.
