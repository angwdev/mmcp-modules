# Citizens module

MMCP's `citizens` module gives it full control of the server's Citizens NPCs. The tool names of its
first version (`citizens_query`, `citizens_edit`,
`citizens_remove`) still work for one release and run the new tools underneath.

Official Citizens documentation: <https://wiki.citizensnpcs.co/Citizens_Wiki>. These pages are written
for MMCP in our own words; the wiki's text has no license that allows copying it.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `npc_query` | READ | List NPCs, read one in full, list backups |
| `npc_create` | WRITE | Create and spawn an NPC, optionally from a template |
| `npc_edit` | WRITE | Change one thing: place, name, type, skin, gear, pose, speech, holograms, waypoints, ... |
| `npc_shop` | WRITE | The NPC's shop: items for money, items or XP levels |
| `npc_commands` | ADMIN | Commands that run when a player clicks the NPC (two-step) |
| `npc_remove` | DESTRUCTIVE | Delete an NPC (two-step) |
| `npc_restore` | DESTRUCTIVE | Put an NPC back as it was in a backup (two-step) |

## Pages

- `mmcp://docs/citizens/npcs`: creating NPCs, templates, everything `npc_edit` can change.
- `mmcp://docs/citizens/shops`: how Citizens shops work and how `npc_shop` builds them.
- `mmcp://docs/citizens/click-commands`: click commands, who they run as, and MMCP's checks.
- `mmcp://docs/citizens/backups`: what is backed up, and how restore works.

## Things to know

- MMCP's agent bodies are Citizens NPCs too, but they live in their own registry. These tools never
  see or change them.
- Every change is saved to Citizens' files at once. Citizens itself saves only once an hour, and a
  `/citizens reload` drops anything unsaved.
- Text a player sees (names, holograms, speech lines, shop titles and item names) takes only these
  MiniMessage tags: colours (`<red>`, `<#ff8800>`, `<color:red>`), `<bold>`, `<italic>`, `<underlined>`,
  `<strikethrough>`, `<obfuscated>`, `<reset>`, `<gradient:...>`, `<rainbow>`, `<transition:...>`, `<br>`,
  and Citizens placeholders such as `<p>` and `<npc>`. Any other `<` is refused, a literal `<` included
  (the `\<` escape too): click, hover and insertion tags turn text into a button that runs a command,
  and Citizens fills in placeholders before the tags are read, so a tag must not be able to form from
  pieces.
- Limits (list sizes, text lengths, waypoint distances, shop pages and prices, click command cooldowns
  and costs) and the template presets are set in `plugins/MMCP-Citizens/config.yml`; `/mmcp reload`
  applies changes. A refused call names the limit it hit.
