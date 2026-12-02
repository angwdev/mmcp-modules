# MMCP modules

[MMCP](https://github.com/angwdev/mmcp/wiki) is a Paper plugin that runs an MCP (Model Context Protocol) server
inside your Minecraft server, so an AI client can read and change the server through typed tools. The modules on
this wiki connect MMCP to other plugins. Each one is a small plugin of its own, `mmcp-<id>.jar`, that adds tools for
one third-party plugin. A few also bring skills (step-by-step recipes) and a searchable docs pack.

Three projects work together. MMCP itself has the MCP server, the safety model (tiers, tokens, roles), the core
tools and the in-game agent; its documentation is on the [MMCP wiki](https://github.com/angwdev/mmcp/wiki). This
repository holds the modules. [hermes-mmcp](https://github.com/angwdev/hermes-mmcp/wiki) is a Hermes Agent image
with MMCP built in, which can be the LLM behind `/agent`.

The modules are ordinary MMCP addons. They compile only against MMCP's public API (`net.angw:mmcp-api`) and their
target plugin's API, exactly like an addon anyone else could write, and MMCP's core doesn't know about them. Their
tools go through MMCP's registry like the core tools do, so tier limits, roles, `disabled-tools`, pause and the
audit log all apply. A module whose plugin isn't installed stays idle, so you can install only the jars you need,
or all of them.

## Tiers

Every tool has one tier, the most it can do, and MMCP checks it on every call.

| Tier | Meaning |
|---|---|
| READ | Never changes anything |
| WRITE | Changes the world or a plugin's data |
| DESTRUCTIVE | Deletes or overwrites. Two-step: the first call returns a preview and a `confirm_token`; calling again with the same arguments plus the token runs it |
| ADMIN | Runs commands, or stores lines that run later with server or player power (click commands, scripts, activators) |

MMCP's `security.max-effect` defaults to WRITE, so MMCP refuses DESTRUCTIVE and ADMIN tools until you raise it or
give a token a role that allows them. The [MMCP wiki](https://github.com/angwdev/mmcp/wiki) covers tokens and
roles.

## Modules

Features marked "(next release)" are in the source tree but not yet in a published release. In the argument
tables on the module pages, `?` marks an optional argument.

| Module | Plugin | Tools | What an agent can do with it |
|---|---|---|---|
| [ChatControl](Module-ChatControl) | ChatControl | 2 | Test messages against chat rules, post to channels; hosts the agent's chat channel |
| [Chunky](Module-Chunky) | Chunky (ChunkyBorder optional) | 2 | Run world pre-generation, set borders |
| [Citizens](Module-Citizens) | Citizens (Vault, Sentinel optional) | 7, plus 3 deprecated aliases | Create and edit NPCs, build NPC shops, set click commands, restore backups |
| [CoreProtect](Module-CoreProtect) | CoreProtect | 2 | Look up who changed what, roll back an area; logs MMCP's own block changes |
| [DecentHolograms](Module-DecentHolograms) | DecentHolograms | 2 | Create, move, edit and delete holograms |
| [Denizen](Module-Denizen) | Denizen (Citizens optional) | 6 | Look things up in the Denizen reference, check and write scripts, run tasks, set flags |
| [Essentials](Module-Essentials) | EssentialsX (EssentialsSpawn optional) | 2 | Read user info, kits and jails; manage homes, warps, mail and spawn |
| [ExecutableItems](Module-ExecutableItems) | ExecutableItems and SCore | 7, plus 2 deprecated aliases | Build custom items and their abilities, give them out, restore backups |
| [Floodgate](Module-Floodgate) | Floodgate | 2 | See who plays on Bedrock, show them simple forms |
| [Jobs](Module-Jobs) | Jobs Reborn and CMILib | 2 | Read and change players' jobs, levels and XP |
| [LuckPerms](Module-LuckPerms) | LuckPerms | 3 | Read and change permissions, groups, prefixes and meta, without privilege escalation |
| [mcMMO](Module-mcMMO) | mcMMO | 2 | Read skills, give XP, set levels |
| [Minepacks](Module-Minepacks) | Minepacks | 2 | Read or empty a backpack |
| [MyPet](Module-MyPet) | MyPet | 5 | Read pets, act for owners, edit, remove and restore pets; keeps the agent body off pets |
| [PlaceholderAPI](Module-PlaceholderAPI) | PlaceholderAPI | 1 | Fill in placeholders for a player |
| [RealisticSeasons](Module-RealisticSeasons) | RealisticSeasons | 2 | Read and set seasons and dates, change a player's temperature |
| [Sentinel](Module-Sentinel) | Citizens and Sentinel | 2 | Turn NPCs into guards, set targets and combat stats |
| [squaremap](Module-squaremap) | squaremap | 2 | Draw markers on the web map |
| [TAB](Module-TAB) | TAB | 2 | Temporary tab list and name tag formatting |
| [UnlimitedNameTags](Module-UnlimitedNameTags) | UnlimitedNameTags | 1 | Hide, show or refresh a name tag |
| [Vault](Module-Vault) | Vault | 2 | Check balances, deposit and withdraw |
| [WorldEdit](Module-WorldEdit) | WorldEdit or FastAsyncWorldEdit | 3 | Count blocks, save and paste schematics, bulk edits with undo |
| [WorldGuard](Module-WorldGuard) | WorldGuard | 4 (1 in the next release) | Read and edit regions, flags and members; region checks for the agent body |

That makes 65 tools, plus 5 deprecated aliases.

## Other pages

- [Installation](Installation): picking modules, requirements, checking they loaded
- [Configuration](Configuration): each module's `config.yml`
- [Troubleshooting](Troubleshooting): idle, incompatible or refused modules and tools
- [Building from source](Building-from-Source)
- [Writing a module](Writing-a-Module): your own addon against `mmcp-api`

The source is at [github.com/angwdev/mmcp-modules](https://github.com/angwdev/mmcp-modules), under the MIT license.
Other plugins' jars are never bundled.
