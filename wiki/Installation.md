# Installation

You need a Paper 26.3 server running Java 25, with MMCP 0.2.0 or later installed. The modules' `plugin.yml`
declares `api-version: '26.3'` and the jars are compiled for Java 25. MMCP 0.2.0 offers addon API 1.4, which the
modules are built against; an MMCP that offers only 1.3 refuses them. If MMCP isn't set up yet, follow the
[MMCP wiki](https://github.com/angwdev/mmcp/wiki) first: install `MMCP.jar`, create a token, connect an MCP client.

## Pick the modules

Install the module for each plugin your server runs. A module without its plugin does no harm: it logs one line and
stays idle. The names below are the plugin names each module checks for, as they appear in `/plugins`.

| Module jar | Needs (all enabled) | Uses if present |
|---|---|---|
| `mmcp-chatcontrol.jar` | ChatControl | |
| `mmcp-chunky.jar` | Chunky | ChunkyBorder (for the border actions) |
| `mmcp-citizens.jar` | Citizens | Vault (money prices and costs), Sentinel (the guard template) |
| `mmcp-coreprotect.jar` | CoreProtect (API v13 or newer, API enabled in its config) | |
| `mmcp-decentholograms.jar` | DecentHolograms | |
| `mmcp-denizen.jar` | Denizen | Citizens (`<npc>` in `denizen_run`) |
| `mmcp-essentials.jar` | Essentials (EssentialsX) | EssentialsSpawn (spawn actions) |
| `mmcp-executableitems.jar` | ExecutableItems, SCore | Citizens (giving items to agent bodies) |
| `mmcp-floodgate.jar` | floodgate | |
| `mmcp-jobs.jar` | Jobs, CMILib | |
| `mmcp-luckperms.jar` | LuckPerms | |
| `mmcp-mcmmo.jar` | mcMMO | |
| `mmcp-minepacks.jar` | Minepacks | |
| `mmcp-mypet.jar` | MyPet (with its database ready) | |
| `mmcp-placeholderapi.jar` | PlaceholderAPI | |
| `mmcp-realisticseasons.jar` | RealisticSeasons | |
| `mmcp-sentinel.jar` | Citizens, Sentinel | |
| `mmcp-squaremap.jar` | squaremap | |
| `mmcp-tab.jar` | TAB | |
| `mmcp-unlimitednametags.jar` | UnlimitedNameTags | |
| `mmcp-vault.jar` | Vault (with an economy plugin registered) | |
| `mmcp-worldedit.jar` | FastAsyncWorldEdit; plain WorldEdit works too in the next release | |
| `mmcp-worldguard.jar` | WorldGuard | |

## Download and install

Download the jars from the [Releases page](https://github.com/angwdev/mmcp-modules/releases). Each release has
one jar per module and a `SHA256SUMS` file, so you can check what you downloaded:

```sh
sha256sum -c SHA256SUMS --ignore-missing
```

Put `MMCP.jar` in the server's `plugins/` folder if it isn't there yet, put the `mmcp-<id>.jar` files next to it,
and restart the server. Do a full restart; plugin reloaders aren't supported. To build the jars yourself, see
[Building from source](Building-from-Source).

## Load order

You don't need to arrange anything. Each module's generated `plugin.yml` has `depend: [MMCP]`, so Paper loads the
module after MMCP and won't enable it at all without MMCP. It also lists the target plugins (and optional ones
such as ChunkyBorder) under `softdepend`, so Paper loads the module after them.

When a module enables, it checks that each required plugin is enabled. If one isn't, it logs
`<Plugin> is not enabled, so this module stays idle.` and registers nothing. Otherwise it registers with MMCP. MMCP
holds registrations until its own startup is done, then runs the module's checks (`probe`) and enables it. The
Citizens and Sentinel modules also wait until Citizens has loaded its NPCs.

If you install or enable a target plugin later, restart the server so the module can register.

## Check that they loaded

The server log has one line per module plugin enabling (`MMCP-LuckPerms`, `MMCP-WorldGuard`, ...), or the "is not
enabled" line for an idle one. In `/plugins` the modules show up as `MMCP-<Name>`. `/mmcp modules` (in game or
console, permission `mmcp.admin`) lists MMCP's modules and addons with their state, and the `mmcp_catalog` tool
shows each module's state, tools, skills and docs, plus the known gaps of some plugins.

| State | Meaning |
|---|---|
| `ACTIVE` | Loaded; its tools are available |
| `WAITING` | Waiting for the target plugin's ready event (Citizens loading NPCs) |
| `PLUGIN_MISSING` | A target plugin is not enabled, or was disabled |
| `INCOMPATIBLE` | Refused: the API version is too new for this MMCP, or the module's check of the plugin's API failed. The reason is listed |
| `DEGRADED` | Loaded, but a tool hit a missing class or method of the plugin at runtime; other tools keep working |
| `DISABLED_BY_CONFIG` | Turned off with `disabled-addons` (or `disabled-modules`) in MMCP's config |
| `REPLACED_BY_ADDON` | Another addon declared that it replaces this module |

If a module isn't `ACTIVE`, see [Troubleshooting](Troubleshooting).

## Turning a module off

To turn a module off without removing the jar, add its id to `disabled-addons` in `plugins/MMCP/config.yml`
(`disabled-modules` works too) and run `/mmcp reload`. To turn off single tools, use `disabled-tools`.

```yaml
disabled-addons: [denizen, chatcontrol]
disabled-tools: [worldedit_apply]
```

## Files a module creates

Each module writes its settings to `plugins/MMCP-<Name>/config.yml` on first start (see
[Configuration](Configuration)) and keeps any other files of its own in that folder. Before it changes another
plugin's data, it saves a backup under `plugins/MMCP/backups/<id>/`, which its restore tool uses. MMCP's
`backups.keep` decides how many backups it keeps.

## Giving module tools to the in-game agent

MCP clients see every active tool their token allows. The in-game agent (`/agent`, when MMCP runs the LLM itself)
gets no module tools by default. To give it some, list them in MMCP's `config.yml`, together with any skills, and
run `/mmcp reload`:

```yaml
llm:
  tools: [agent_*, worldguard_query, npc_query]
  skills: [citizens-shopkeeper]
```

Keep the lists short: every tool and skill you add makes each task's prompt larger.
