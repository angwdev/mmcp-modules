# MMCP modules

MMCP's integrations with other Paper plugins. Each is its own small plugin (`mmcp-<id>.jar`) that adds typed
MCP tools, and for some plugins skills and a searchable docs pack, to
[MMCP](https://github.com/angwdev/mmcp), the MCP server that runs inside a Paper server.

The modules are ordinary MMCP addons. They are built only against MMCP's public API (`net.angw:mmcp-api`) and
their target plugin, in the same way as anyone else's addon; MMCP's core does not know them.

## Install

Put `MMCP.jar` in `plugins/`, then the `mmcp-<id>.jar` of each module whose plugin your server runs, and
restart. A module whose plugin is missing logs one line ("... is not enabled, so this module stays idle")
and does nothing. `mmcp_catalog` lists every module with its state, tools, skills and docs.

Turn one off without removing the jar with `disabled-addons: [<id>]` in MMCP's `config.yml`, then
`/mmcp reload`. A module keeps its own files in `plugins/MMCP-<Name>/`; backups of the plugin data it
changes go to `plugins/MMCP/backups/<id>/`.

Each module's limits, timeouts and lists are settings in `plugins/MMCP-<Name>/config.yml` (every key with its
default and range in a comment), written on the module's first start and read again on `/mmcp reload`. The
defaults are the values the modules used before they had settings. A newer jar adds its new keys and keeps your
values. Needs MMCP 0.2.0 or later (API 1.4).

## Modules

ᴬ ADMIN, ᴰ DESTRUCTIVE (two-step); everything else is READ (`*_query`, …) or WRITE.

| Module (jar) | Plugins | Tools |
|---|---|---|
| `luckperms` | LuckPerms | `luckperms_query`, `luckperms_edit`, `luckperms_delete`ᴰ |
| `worldguard` | WorldGuard | `worldguard_query`, `worldguard_edit`, `worldguard_remove`ᴰ; the agent body's region checks |
| `coreprotect` | CoreProtect | `coreprotect_query`, `coreprotect_rollback`ᴰ; logs MMCP's own block changes |
| `worldedit` | WorldEdit or FAWE | `worldedit_query`, `worldedit_edit`, `worldedit_apply`ᴰ |
| `vault` | Vault | `vault_query`, `vault_edit` |
| `essentials` | EssentialsX | `essentials_query`, `essentials_edit` |
| `placeholderapi` | PlaceholderAPI | `placeholderapi_query` |
| `mcmmo` | mcMMO | `mcmmo_query`, `mcmmo_edit` |
| `jobs` | Jobs Reborn, CMILib | `jobs_query`, `jobs_edit` |
| `minepacks` | Minepacks | `minepacks_query`, `minepacks_clear`ᴰ |
| `sentinel` | Citizens, Sentinel | `sentinel_query`, `sentinel_edit` |
| `decentholograms` | DecentHolograms | `decentholograms_query`, `decentholograms_edit` |
| `tab` | TAB | `tab_query`, `tab_edit` |
| `unlimitednametags` | UnlimitedNameTags | `unlimitednametags_edit` |
| `squaremap` | squaremap | `squaremap_query`, `squaremap_edit` |
| `chunky` | Chunky | `chunky_query`, `chunky_edit` |
| `realisticseasons` | RealisticSeasons | `realisticseasons_query`, `realisticseasons_edit` |
| `chatcontrol` | ChatControl | `chatcontrol_query`, `chatcontrol_edit`; the agent's private chat channel (players who log in still writing in it are reminded) |
| `floodgate` | Floodgate | `floodgate_query`, `floodgate_edit` |
| `citizens` | Citizens | `npc_query`, `npc_create`, `npc_edit` (incl. `pause_pathfinding`: a walking NPC stops while a player is near), `npc_shop`, `npc_commands`ᴬ, `npc_remove`ᴰ, `npc_restore`ᴰ; the old `citizens_*` names stay as deprecated aliases |
| `denizen` | Denizen | `denizen_meta`, `denizen_script_check`, `denizen_script`ᴬ, `denizen_run`ᴬ, `denizen_query`, `denizen_edit` (flags) |
| `executableitems` | ExecutableItems, SCore | `ei_query`, `ei_item`, `ei_activator`, `ei_activator_commands`ᴬ, `ei_give`, `ei_remove`ᴰ, `ei_restore`ᴰ; the old `executableitems_*` names stay as deprecated aliases |
| `mypet` | MyPet | `mypet_query`, `mypet_command`, `mypet_edit`, `mypet_remove`ᴰ, `mypet_restore`ᴰ; tells the agent body which entities are pets |

Known gaps, also reported in `mmcp_catalog`: the Vault 2 fork this targets has one currency and no
transaction log; Jobs has no boost API; TAB API changes are not persistent; squaremap markers are
in-memory.

**Citizens** builds NPC shops (items, Vault money or XP levels), speech, waypoints, skins and poses, and
stores click commands only through the ADMIN `npc_commands`, which checks every line against MMCP's
`commands:` policy and the caller's roles. Every change backs up `saves.yml` and `shops.yml` first;
`npc_restore` brings one NPC back. It waits for Citizens to load its NPCs before it starts. Skills:
`citizens-shopkeeper`, `citizens-guard`, `citizens-npc-design`, `citizens-troubleshooting`.

**Denizen** checks scripts against the meta (commands, tags, events, mechanisms) generated at build time
from the Denizen sources pinned in `modules/denizen/docs.lock` (MIT), and writes scripts only under
`plugins/Denizen/scripts/mmcp/`. Its docs pack is that meta as 3,300 pages.

**ExecutableItems** edits items through a validated model and builds activators from vetted SCore
mini-commands (WRITE) or from command lines under MMCP's command policy (ADMIN).

**MyPet** keeps `/agent` tasks to the asking player's own pets, lets players only rename through
`mypet_edit`, and stops the agent body and MMCP's entity tools from hitting, changing or removing pets
below ADMIN. `mypet_remove` keeps MyPet's full pet snapshot, so `mypet_restore` cannot duplicate items.

## Build

The modules compile against the plugins' own jars, which are not redistributable and stay out of git:

```sh
scripts/fetch-libs.sh <a server's plugins folder | host:path>   # once: plugin jars -> ./libs
./gradlew jar      # -> modules/<id>/build/libs/mmcp-<id>.jar
./gradlew test     # 98 unit tests (citizens, denizen, executableitems, luckperms, mypet)
```

MMCP's Gradle plugins and `mmcp-api` come from a clone of [mmcp](https://github.com/angwdev/mmcp) beside this
one (`../mmcp`, or `-PmmcpCoreDir=<path>`) when there is one, so API changes need no publishing. Otherwise
they come from GitHub Packages, which wants a GitHub token with `read:packages` even for public packages:
`gpr.user` and `gpr.key` in `~/.gradle/gradle.properties`. `mmcpVersion` in `gradle.properties` picks the
release.

## Layout

```
modules/<id>/
  module.properties    plugin name, the Addon class, the plugins it needs (softdepend), description
  build.gradle.kts     plugins { id("net.angw.mmcp.java"); id("net.angw.mmcp.addon") } + compile deps
  src/main/java/net/angw/mmcp/modules/<id>/   the Addon and its tools
  src/main/skills/, src/main/docs/, docs.lock  skills and the docs pack (optional)
```

The root `build.gradle.kts` generates each module's `plugin.yml` (`depend: [MMCP]`) and the small
`MmcpModulePlugin` class that registers the `Addon` with MMCP. `settings.gradle.kts` includes every folder
with a `module.properties`, so a new module is a new folder. How to write the `Addon` itself:
[docs/ADDONS.md](https://github.com/angwdev/mmcp/blob/main/docs/ADDONS.md) in the mmcp repository.

## License

MIT, see `LICENSE`. The Denizen module bundles text from Denizen, Denizen-Core and the Denizen Beginner's
Guide (MIT; licences in `modules/denizen/licenses/`). Other plugins' jars are never bundled.
