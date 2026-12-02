# MMCP modules

These are the plugin integrations for [MMCP](https://github.com/angwdev/mmcp), the Paper plugin that runs an MCP
server inside your Minecraft server. Each module is a small plugin of its own (`mmcp-<id>.jar`) that gives MCP
clients and the in-game agent tools for one third-party plugin: LuckPerms permissions, WorldGuard regions,
Citizens NPCs and so on. A few modules also bring skills (step-by-step recipes) and a searchable docs pack.

The modules are ordinary MMCP addons. They compile only against MMCP's public API (`net.angw:mmcp-api`) and the
target plugin, the same way anyone else's addon would, and MMCP's core doesn't know about them. The full
documentation is in the [wiki](https://github.com/angwdev/mmcp-modules/wiki).

## Install

Put `MMCP.jar` in `plugins/`, add the `mmcp-<id>.jar` for each plugin your server runs, and restart. If a
module's plugin is missing, the module logs one line ("... is not enabled, so this module stays idle") and does
nothing else. The `mmcp_catalog` tool lists every module with its state, tools, skills and docs.

To turn a module off without removing the jar, add its id to `disabled-addons` in MMCP's `config.yml` and run
`/mmcp reload`. A module keeps its own files in `plugins/MMCP-<Name>/`, and backups of the plugin data it changes
go to `plugins/MMCP/backups/<id>/`.

Each module's limits, timeouts and lists live in `plugins/MMCP-<Name>/config.yml`. The module writes that file on
its first start, with every key's default and range in a comment, and reads it again on `/mmcp reload`. The
defaults are the values the modules used before they had settings. A newer jar adds its new keys and keeps your
values. The modules need MMCP 0.2.0 or later (API 1.4).

## Modules

ᴬ marks an ADMIN tool and ᴰ a DESTRUCTIVE one (two-step: preview first, then confirm). Every other tool is READ
or WRITE.

| Module (jar) | Plugins | Tools |
|---|---|---|
| `luckperms` | LuckPerms | `luckperms_query`, `luckperms_edit`, `luckperms_delete`ᴰ |
| `worldguard` | WorldGuard | `worldguard_query`, `worldguard_edit`, `worldguard_remove`ᴰ, `worldguard_restore`ᴰ; region checks for the agent body |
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
| `chatcontrol` | ChatControl | `chatcontrol_query`, `chatcontrol_edit`; the agent's private chat channel |
| `floodgate` | Floodgate | `floodgate_query`, `floodgate_edit` |
| `citizens` | Citizens | `npc_query`, `npc_create`, `npc_edit`, `npc_shop`, `npc_commands`ᴬ, `npc_remove`ᴰ, `npc_restore`ᴰ; the old `citizens_*` names still work as deprecated aliases |
| `denizen` | Denizen | `denizen_meta`, `denizen_script_check`, `denizen_script`ᴬ, `denizen_run`ᴬ, `denizen_query`, `denizen_edit` |
| `executableitems` | ExecutableItems, SCore | `ei_query`, `ei_item`, `ei_activator`, `ei_activator_commands`ᴬ, `ei_give`, `ei_remove`ᴰ, `ei_restore`ᴰ; the old `executableitems_*` names still work as deprecated aliases |
| `mypet` | MyPet | `mypet_query`, `mypet_command`, `mypet_edit`, `mypet_remove`ᴰ, `mypet_restore`ᴰ; tells the agent body which entities are pets |

Some plugins have gaps a module can't work around, and `mmcp_catalog` reports them too. The Vault 2 fork the
Vault module targets has one currency and no transaction log. Jobs has no boost API. Changes made through TAB's
API don't persist, and squaremap markers live in memory only.

Four modules do more than wrap an API. Citizens builds NPC shops and lets only the ADMIN `npc_commands` store click
commands, checking each line against MMCP's command policy and the caller's roles; it backs up `saves.yml` and
`shops.yml` before every change. Denizen checks scripts against a reference generated at build time from the
Denizen sources pinned in `modules/denizen/docs.lock`, and writes scripts only under
`plugins/Denizen/scripts/mmcp/`. ExecutableItems edits items through a validated model, so WRITE can build
activators from vetted SCore mini-commands while console command lines stay ADMIN. MyPet keeps the agent body and
MMCP's entity tools away from pets below ADMIN, and `mypet_restore` brings back a full pet snapshot without
duplicating items.

## Build

The modules compile against the plugins' own jars. Those aren't redistributable, so they stay out of git:

```sh
scripts/fetch-libs.sh <a server's plugins folder | host:path>   # once: copies the plugin jars to ./libs
./gradlew jar      # -> modules/<id>/build/libs/mmcp-<id>.jar
./gradlew test     # unit tests (citizens, denizen, executableitems, luckperms, mypet)
```

With a clone of [mmcp](https://github.com/angwdev/mmcp) next to this one (`../mmcp`, or pass
`-PmmcpCoreDir=<path>`), Gradle takes MMCP's Gradle plugins and `mmcp-api` from that clone, so API changes need no
publishing. Without a clone they come from GitHub Packages, which wants a GitHub token with `read:packages` even
for public packages: set `gpr.user` and `gpr.key` in `~/.gradle/gradle.properties`. `mmcpVersion` in
`gradle.properties` picks the MMCP release.

## Layout

```
modules/<id>/
  module.properties    plugin name, the Addon class, the plugins it needs (softdepend), description
  build.gradle.kts     plugins { id("net.angw.mmcp.java"); id("net.angw.mmcp.addon") } + compile deps
  src/main/java/net/angw/mmcp/modules/<id>/   the Addon and its tools
  src/main/skills/, src/main/docs/, docs.lock  skills and the docs pack (optional)
```

The root `build.gradle.kts` generates each module's `plugin.yml` (`depend: [MMCP]`) and the small
`MmcpModulePlugin` class that registers the `Addon` with MMCP. `settings.gradle.kts` picks up every folder that
has a `module.properties`, so a new module is just a new folder. How to write the `Addon` itself is covered in
[docs/ADDONS.md](https://github.com/angwdev/mmcp/blob/main/docs/ADDONS.md) in the mmcp repository.

## License

MIT, see `LICENSE`. The Denizen module bundles text from Denizen, Denizen-Core and the Denizen Beginner's Guide
(MIT; the licences are in `modules/denizen/licenses/`). Other plugins' jars are never bundled.
