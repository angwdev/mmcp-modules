# Troubleshooting

Start with `/mmcp modules` (permission `mmcp.admin`) or the `mmcp_catalog` tool. Both list every module with its
state and, when it isn't active, the reason. The server log also has one line per module at startup.

## A module does not load

If Paper won't load `MMCP-<Name>` and reports a missing dependency `MMCP`, MMCP isn't installed or failed to start.
Fix MMCP's own startup errors first.

If the log says `<Plugin> is not enabled, so this module stays idle.`, a required plugin is missing, failed to
start, or has a different name. Install or fix it and restart. The names are exact: `Essentials`, `floodgate`,
`Jobs` and `CMILib`, `ExecutableItems` and `SCore`, `Citizens` and `Sentinel` (see [Installation](Installation)).
Modules register once, when they enable, so a module or plugin you add while the server runs also needs a restart.

| State | Cause | Fix |
|---|---|---|
| `PLUGIN_MISSING` | The target plugin was disabled after the module loaded | Restart once the plugin works |
| `WAITING` (citizens, sentinel) | Citizens hasn't finished loading its NPCs | Wait. If it stays, check Citizens' own log |
| `INCOMPATIBLE`, reason about the API version | The module was built against a newer addon API than this MMCP offers (modules need API 1.4, MMCP 0.2.0 or later) | Update MMCP, or use module jars from the release that matches your MMCP |
| `INCOMPATIBLE`, other reason | The module's startup check of the plugin's API failed, usually after a plugin update | Read the reason (known cases: CoreProtect API older than v13 or disabled; MyPet without its database; Citizens or Denizen internals renamed). Use a plugin version the module supports, or report it |
| `DEGRADED` | A tool hit a missing class or method of the plugin while running | Other tools keep working. Usually a plugin update; report the failing tool and plugin version |
| `DISABLED_BY_CONFIG` | Its id is in `disabled-addons` or `disabled-modules` in MMCP's config | Remove it and run `/mmcp reload` |
| `REPLACED_BY_ADDON` | Another addon declares that it replaces this module | Intended; remove one of the two if not |

## A tool is missing or refused

If a tool isn't in the client's tool list, the module isn't `ACTIVE`, the tool is in `disabled-tools`, or the
token's role doesn't include it. Check `mmcp_catalog`, MMCP's `disabled-tools` and the token's roles.

| Error | Cause | Fix |
|---|---|---|
| `TIER_DENIED` on a DESTRUCTIVE or ADMIN tool | MMCP's `security.max-effect` defaults to WRITE, or the token is read-only or has a role with a lower cap | Raise `security.max-effect` deliberately, or use a token with a suitable role |
| `TIER_DENIED` on a WRITE tool for one value | A module guard refused something that would amount to more power (escalating permission nodes, command flags or blocks, code-running placeholders, unlisted mini-commands) | Use `command_run` or the module's ADMIN tool, or change the module's `guard` settings if you accept the risk |
| `CONFIRM_REQUIRED`, or a preview instead of a result | DESTRUCTIVE and some ADMIN tools are two-step | Call again with the same arguments plus the `confirm_token` from the preview |
| `CONFIRM_INVALID` | The token expired, was used, or the arguments changed | Ask for a new preview |
| `LIMIT_EXCEEDED` | A value is above a module limit | The message names the limit and the setting. Lower the value, split the work, or raise the setting in the module's `config.yml` and `/mmcp reload` |
| `FORBIDDEN` "An in-game task can only change the asking player's own ..." | The owner rule for `/agent` tasks below ADMIN | Intended; each module page says what it covers |
| `FORBIDDEN` from a command check | A stored or run command line failed MMCP's command policy or the caller's role | Check MMCP's `commands.allowlist`, `commands.stored-lines` and the role's `commands` |
| `BUSY` (chatcontrol, tab) | ChatControl or TAB hasn't loaded that player yet | Retry shortly |
| `UNSUPPORTED` | The plugin can't do it here: a TAB feature is turned off in TAB's config, or a Floodgate form went to a Java player | Turn the feature on in the plugin, or pick a Bedrock player |
| `TIMEOUT_NOT_STARTED` | The server thread was too busy to start the work | Nothing happened; retry |
| `TIMEOUT_MAY_COMPLETE` | The work started but didn't finish in time (large WorldEdit edits, CoreProtect rollbacks, slow databases) | It may still finish. Check before retrying, and raise the module's timeout if it happens often |
| `PLUGIN_UNAVAILABLE` | The plugin or an optional one an action needs isn't available (CoreProtect disabled, ChunkyBorder, EssentialsSpawn or Sentinel missing) | Fix the plugin, then retry |

## Settings

If a change in `plugins/MMCP-<Name>/config.yml` has no effect, you probably haven't run `/mmcp reload`, the value
is out of range and was clamped (the comment above each key gives its range), or the key is misspelt and the
module uses the default. Compare the key with the bundled file.

New keys in your file next to a `config.yml.bak-<time>` mean a newer jar added settings; your values are kept.
There is no `plugins/MMCP-UnlimitedNameTags/config.yml` because that module has no settings.

## The in-game agent

`/agent` tasks get no module tools until you add them to `llm.tools` (and skills to `llm.skills`) in MMCP's config
and run `/mmcp reload`.

If the agent body walks into a WorldGuard region and does nothing there, the WorldGuard module's protection check
is refusing actions a normal player in that spot couldn't do. Make the body a member of the region, or change the
flags. If the body won't attack or change a pet, that's the MyPet module protecting pets, which is intended. If
typing in the agent chat channel does nothing, ChatControl has no channel with the name in `agent.chat.channel`,
or the player lacks its permission; see [ChatControl](Module-ChatControl).

## Module-specific

| Module | Symptom | Cause |
|---|---|---|
| tab | Formatting changes disappear | TAB's API changes are temporary; use TAB's commands for permanent ones |
| squaremap | Markers gone after a restart | Markers are kept in memory only |
| vault | No transaction history, one currency | Limits of the Vault fork the module targets |
| jobs | No boost tools | Jobs' API doesn't expose boosts |
| worldedit | `undo` can't find an edit | Only MMCP's own last `history.size` edits from this server run can be undone |
| worldedit | Large edits pause the server | Without FAWE, edits run on the server thread; use smaller boxes or FastAsyncWorldEdit |
| denizen | `denizen_script write` refused | MMCP's command policy doesn't allow `ex` as a stored line |
| denizen | `denizen_run` refused with `FORBIDDEN` | MMCP's command policy or the caller's role doesn't allow running `/ex` |
| denizen | `denizen_run` returns no output | Denizen's global debug is off, or the script sets `debug: false` |
| executableitems | `ei_activator` says an activator is read-only | It already holds lines only ADMIN may store; use `ei_activator_commands` |
| citizens | `npc_restore` needs ADMIN | The backup holds click commands, or shop actions that run commands or grant permissions |

## Building

If Gradle can't resolve `net.angw...` or gets HTTP 401 from `maven.pkg.github.com`, there's no MMCP clone beside
this repository and no GitHub token. Clone mmcp next to it, or set `gpr.user` and `gpr.key` (a token with
`read:packages`).

Compile errors about a plugin's missing classes mean its jar isn't in `libs/` or has a different file name. Run
`scripts/fetch-libs.sh` or copy the jar, and match the name in the module's `build.gradle.kts`.

If the Denizen build fails while fetching, it had no network on the first build or a checksum didn't match. Build
once with network access; the pinned archives are cached in `.cache/` after that. See
[Building from source](Building-from-Source).
