# Writing a module

A module is an MMCP addon: a plugin that implements `net.angw.mmcp.api.Addon` and registers it with MMCP. It
compiles only against MMCP's public API (`net.angw:mmcp-api`, currently version 1.4) and its target plugin's API,
so the same code works in this repository or in one of your own. The full addon guide is
[docs/ADDONS.md](https://github.com/angwdev/mmcp/blob/main/docs/ADDONS.md) in the mmcp repository, and the API's
javadoc is at <https://angwdev.github.io/mmcp/>.

## Option A: a module in this repository

Every folder under `modules/` with a `module.properties` is a module. `settings.gradle.kts` includes it
automatically, so adding one needs no other edit.

```
modules/<id>/
  module.properties    plugin name, the Addon class, the plugins it needs, description
  build.gradle.kts     the Gradle plugins and the target plugin's API (compileOnly)
  src/main/java/net/angw/mmcp/modules/<id>/   the Addon and its tools
  src/main/resources/config.yml               optional: the module's settings
  src/main/skills/<skill>/SKILL.md            optional: skills
  src/main/docs/**.md, docs.lock              optional: a docs pack
```

`module.properties`:

```properties
name=MMCP-Example
main=net.angw.mmcp.modules.example.ExampleModule
plugins=ExamplePlugin
softdepend=
description=MMCP module for ExamplePlugin: what it covers.
```

`name` is the plugin name, and its data folder is `plugins/<name>/` (letters, digits, space, `_`, `.`, `-`). `main`
is the `Addon` class, which needs to be public with a no-argument constructor. `plugins` lists the plugins it needs,
comma-separated: they become `softdepend` entries and are checked on enable, and a missing one leaves the module
idle. `softdepend` names other plugins to load after when present. `description` goes into `plugin.yml` and may
not contain `$`.

`build.gradle.kts`:

```kotlin
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    // The target plugin's API, never bundled. A Maven artifact when one exists
    // (add it to gradle/libs.versions.toml), otherwise its jar in libs/.
    compileOnly(rootProject.files("libs/ExamplePlugin.jar"))
}
```

For each module, the root build generates a small `MmcpModulePlugin` class (it checks the `plugins` list and calls
`MmcpApi.get().register(...)`) and a `plugin.yml` with `depend: [MMCP]`. The jar is named `mmcp-<id>.jar`. You
only write the `Addon`.

## Option B: an addon in your own repository

MMCP's artifacts are on GitHub Packages, which needs a token with `read:packages` even for public packages (see
[Building from source](Building-from-Source)). The exact `settings.gradle.kts` is in
[docs/ADDONS.md](https://github.com/angwdev/mmcp/blob/main/docs/ADDONS.md). Then:

```kotlin
// build.gradle.kts
plugins {
    id("net.angw.mmcp.addon") version "0.2.0"
}
java { toolchain { languageVersion = JavaLanguageVersion.of(25) } }
dependencies {
    compileOnly("<your target plugin's API>")
}
```

The `net.angw.mmcp.addon` Gradle plugin adds `mmcp-api` and paper-api as `compileOnly` (MMCP provides the API at
runtime, so never shade it), expands `${version}` in `plugin.yml`, indexes skills and builds the docs pack.
`mmcpAddon { apiVersion = "<release>" }` compiles against an older API release, which runs on more servers.

Write `plugin.yml` with `depend: [MMCP, <TargetPlugin>]` and a plugin class:

```java
public final class ExamplePlugin extends JavaPlugin {
    @Override
    public void onEnable() {
        MmcpApi.get().register(this, new ExampleModule());
    }
}
```

You can call `register` at any time. MMCP holds the addon until its own startup is done, and drops it when its
plugin disables. `examples/addon-example` in the mmcp repository is a complete minimal addon to copy.

## The Addon

```java
public final class ExampleModule implements Addon {
    private AddonServices s;

    @Override public String id() { return "example"; }                 // lower case, digits, '-', '_'
    @Override public String apiVersion() { return MmcpApi.VERSION; }   // inlined at compile time
    @Override public List<String> targetPlugins() { return List.of("ExamplePlugin"); }
    @Override public void probe() { ExampleApi.get(); }                // throw if the plugin's API is unusable
    @Override public void enable(AddonServices s) { this.s = s; }
    @Override public List<ToolDef> tools() { return List.of(query(), edit()); }
}
```

| Method | When | Purpose |
|---|---|---|
| `targetPlugins()` | | Plugins that must be enabled before the addon loads; it unloads when one disables |
| `readyEvent()` | | Optional: a fully qualified event class of the first target plugin to wait for (Citizens: `net.citizensnpcs.api.event.CitizensEnableEvent`) |
| `replaces()` | | Optional: ids of modules this addon supersedes, so it may reuse their tool names |
| `probe()` | first | Touch the plugin's entry points; an exception lists the addon as `INCOMPATIBLE` with the reason |
| `enable(services)` | second | Keep the services; register hooks and listeners |
| `tools()` | third, once | The tool definitions |
| `disable()` | on `/mmcp reload`, when a target plugin or the addon's plugin disables, when MMCP stops | Drop cached handles |
| `status()` | any time | Free-form facts shown in `mmcp_catalog` |

All of these run on the server thread.

`apiVersion()` is `MAJOR.MINOR`. MMCP accepts an addon when the major version matches and the minor is not newer
than its own. Minor versions only add things: 1.1 roles in command checks, 1.2 entity hooks, 1.3 threads,
protection and block-logging providers, offline players, the agent chat channel and `readyEvent()`, and 1.4
settings (`config()`).

## Tools

A tool is a `ToolDef`: a name, a description, an input schema, a tier and a handler.

```java
private ToolDef edit() {
    return ToolDef.builder("example_edit")
            .title("Example: give points")
            .description("Gives a player points in ExamplePlugin. give {player, points}.")
            .schema(Schema.object()
                    .req("action", Schema.enumOf("Action", "give"))
                    .req("player", Schema.string("Player name or UUID"))
                    .req("points", Schema.integer("Points (the server sets the max, 1000 by default)").min(1)))
            .effect(Effect.WRITE)
            .handler((a, ctx) -> {
                // Read settings where they are used, so /mmcp reload applies them.
                int max = s.config().getInt("limits.max-points", 1000, 1, 1_000_000);
                int points = a.intIn("points", 1, 1, max);
                return ToolResult.of(s.sync(() -> {
                    OfflinePlayer p = s.player(a.string("player"));
                    ctx.requireOwner(p.getUniqueId(), "points");   // /agent tasks: only the asker's own
                    ExampleApi.get().give(p.getUniqueId(), points);
                    return Map.of("player", p.getName(), "given", points);
                }));
            });
}
```

MMCP's own modules follow these rules:

| Topic | Rule |
|---|---|
| Tier | One tier per tool, the most it can do (see [Home](Home#tiers)). A builder without `effect(...)` throws. |
| Two-step | Wrap the schema with `s.withConfirm(schema)` and the handler with `s.twoStep("tool_name", preview, execute)`. The token is bound to the exact arguments. |
| Stored commands | A command line saved to run later is code. Store one only from an ADMIN tool, and only after `s.commands().checkDeferred(ctx, line, asServer)` allows it. |
| Running commands | `s.commands().run(ctx, line)` works only inside an ADMIN tool. Prefer the plugin's Java API. |
| Threads | Handlers run on an HTTP worker. Bukkit and plugin calls go inside `s.sync(() -> ...)` (`sync(task, timeoutMs)` for slow ones); blocking database calls go through `s.async(task, timeoutMs)`. |
| Players and worlds | `s.onlinePlayer(nameOrUuid)`, `s.player(nameOrUuid)` (online or seen before; never asks Mojang), `s.world(name)`. `Values.worldArg()` is the standard `world` argument. |
| Untrusted text | Anything a player or plugin wrote (names, chat, signs, lore, command output) goes back as `Untrusted.wrap(source, text)`. |
| Errors | Throw `ToolError` with an `ErrorCode` (`ToolError.invalid(...)`, `ToolError.notFound(...)`, `new ToolError(ErrorCode.LIMIT_EXCEEDED, message, hint)`). Any other exception becomes `INTERNAL`. |
| Undo | Before changing a plugin's files, `s.backups().save(label, files)` copies them under `plugins/MMCP/backups/<id>/`. Offer a DESTRUCTIVE `*_restore` tool built on `backups().list()` and `backups().restore(...)`. |
| In-game tasks | `ctx.actor()` is the player an `/agent` task runs for (null for MCP clients). Call `ctx.requireOwner(owner, "what")` before changing a player's things. |
| Events | `s.on(EventClass.class, handler)` listens to a Bukkit event (removed when the addon unloads); `s.publish(type, data)` puts an event on MMCP's bus for `events_poll` and `events_wait`. |
| Limits | `tools()` runs once, so a limit in a schema description is only informative. Check the configured limit in the handler. |

### Hooks into MMCP

| Service | Since | Used by |
|---|---|---|
| `s.entityHook(hook)`: describe your plugin's entities to the agent body and refuse attacks or changes | 1.2 | MyPet |
| `s.protection(check)`: a check the agent body must pass before it breaks, places, uses or attacks | 1.3 | WorldGuard |
| `s.blockLogger(logger)`: receive MMCP's block changes that fire no Bukkit event | 1.3 | CoreProtect |
| `s.agentChannel()`: the in-game agent's chat channel, and `submit(player, text)` | 1.3 | ChatControl |
| `s.blockFillMax()`: MMCP's `limits.block-fill-max` | 1.3 | WorldEdit |

## Settings (API 1.4)

Ship a commented `src/main/resources/config.yml` that starts with `config-version: 1`, and read it through
`s.config()`:

```java
int max = s.config().getInt("limits.max-items", 64, 1, 1000);   // default, min, max
boolean on = s.config().getBoolean("feature.enabled", true);
List<String> words = s.config().getStringList("guard.words", List.of("command"));
```

MMCP handles the file as described in [Configuration](Configuration). Raise `config-version` when you add keys,
and read values where you use them rather than caching them in `enable()`, so `/mmcp reload` applies them.

## Skills and docs

A skill is `src/main/skills/<name>/SKILL.md` with a front matter `name` (the same as the folder) and a
`description` written as "Use when ...", plus an optional `references/` folder. Clients see skills as MCP prompts
and through `skill_get`; the in-game agent gets them when they're listed in `llm.skills`.

For a docs pack, every `*.md` under `src/main/docs/` is a page, split into chunks and indexed at build time.
Clients read pages as `mmcp://docs/<id>/<page>` and through `docs_search` and `docs_get`. `docs.lock` records where
the text came from. Only bundle upstream text whose license allows it. Otherwise write the pages in your own words
and link the official ones, as the Citizens, ExecutableItems and MyPet modules do. The Denizen module shows how to
generate pages at build time from pinned sources.

## Examples in this repository

| Module | Shows |
|---|---|
| `vault`, `tab` | The smallest: two tools each |
| `citizens` | Deprecated tool-name aliases, backups before every change, a unit-tested `Checks` class, ADMIN-only stored commands, `readyEvent()` |
| `denizen` | A docs pack generated at build time from pinned upstream sources |
| `executableitems` | Writing another plugin's files through a validated model; an allowlist for stored mini-commands |
| `mypet` | The owner rule for `/agent` tasks, an `EntityHook`, events on MMCP's bus, remove and restore of data that is not a file |
| `worldguard`, `coreprotect` | A `Protection` check and a `BlockLogger` |
| `chatcontrol` | The agent's chat channel |

## Trust

An addon is a plugin and runs with full server power; MMCP can't sandbox it. The safety model holds because addon
tools go through MMCP's registry. `mmcp-api` is the only part of MMCP that stays stable between versions, and MMCP's
own modules use nothing else.
