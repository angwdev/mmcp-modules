# Floodgate module

Lets an agent see which online players are on Bedrock Edition and with what device, and show a Bedrock player a
simple form with buttons, then read which button they pressed.

[Floodgate](https://hangar.papermc.io/GeyserMC/Floodgate), part of the Geyser project, lets Bedrock players join a Java server without a
Java account and lets plugins show them Bedrock forms. Install `mmcp-floodgate.jar` (module id `floodgate`) next to
it; the plugin name it checks for is `floodgate`. The settings are in `plugins/MMCP-Floodgate/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `floodgate_query` | READ | Bedrock players and their devices |
| `floodgate_edit` | WRITE | `send_form {player, title, content?, buttons[]}`: shows an online Bedrock player a simple form |

| `floodgate_query` action | Arguments | Returns |
|---|---|---|
| `list` | | Online Bedrock players with their device |
| `player` | `player` | Whether they're on Bedrock; device, version, XUID, language, input mode, linked Java account |
| `prefix` | | The prefix Bedrock player names carry on this server |

## Example

```json
{"action": "send_form", "player": "Steve", "title": "Pick a starter kit", "buttons": ["Miner", "Builder", "Farmer"]}
```

The player's choice arrives later as an event of type `floodgate.form_response` (read it with `events_poll` or
`events_wait`), carrying the `form_id` that `send_form` returned. A closed or invalid form comes back with
`closed: true`.

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `forms.max-buttons` | 8 | 1 to 64 | Most buttons on one form |
| `forms.max-button-length` | 60 | 1 to 1000 | Longest button label |
| `forms.max-title-length` | 100 | 1 to 1000 | Longest title |
| `forms.max-content-length` | 1000 | 1 to 10000 | Longest body text |

## Notes

Sending a form to a Java player fails with `UNSUPPORTED`.
