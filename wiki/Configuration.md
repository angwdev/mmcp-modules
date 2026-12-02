# Configuration

Each module has its own settings file at `plugins/MMCP-<Name>/config.yml`, where `MMCP-<Name>` is the module's
plugin name: `MMCP-LuckPerms`, `MMCP-mcMMO`, `MMCP-squaremap`, `MMCP-TAB` and so on, spelled like the module's page
title. UnlimitedNameTags is the exception: that module has no settings, so it has no file. Each module page lists
its keys.

MMCP's own settings (tokens, tiers, roles, the command policy, backups, block limits) stay in
`plugins/MMCP/config.yml`, and the [MMCP wiki](https://github.com/angwdev/mmcp/wiki) describes them.

## How the file behaves

The jar carries a commented `config.yml`, and MMCP copies it into the module's folder on first start, comments
included. Every key is listed with its default and its allowed range. The defaults are the values the modules used
before they had settings.

Modules read a setting each time they use it, so `/mmcp reload` applies your changes without a restart. If you
delete a key, the module uses its built-in default. A number outside its range is moved to the nearest end of the
range, and a value of the wrong type counts as missing, so a typo can never switch a limit off.

When a newer jar brings new keys, MMCP adds them to your file and keeps your values. It saves the old file as
`config.yml.bak-<time>`. The `config-version` key at the top tells MMCP when to add keys; leave it alone.

```yaml
# Layout version. MMCP adds settings from newer releases automatically (with a backup of the old
# file as config.yml.bak-<time>); leave this number alone.
config-version: 1
```

## What the settings control

The keys differ per module, but most fall into a few groups.

Limits cap what a WRITE or DESTRUCTIVE call may do: `limits.max-amount` in Vault, `limits.max-radius` in
CoreProtect, `edit.max-flags` in WorldGuard. A call above a limit is refused with an error that names the limit in
force. Tool descriptions sent to clients mention the default ("at most 500 by default"), because they are built
once at startup.

Paging keys (`query.default-limit`, `query.max-limit`) set how many entries a list returns when the call gives no
`limit`, and the most it may ask for. Timeouts (`timeouts.request-ms` in LuckPerms, `timeouts.database-ms` in
mcMMO, `database.timeout-seconds` in MyPet) set how long a call waits for the plugin or its database. A call that
runs out of time says so, and for some operations the change may still complete. Text lengths
(`messages.max-length`, `text.max-line-length`) cap what a tool writes into the plugin.

Guards decide what WRITE tools refuse because it would amount to more power, such as privilege escalation or
running code and commands: `guard.protected-prefixes` (LuckPerms), `guard.code-expansions` (PlaceholderAPI),
`guard.blocked-flag-words` (WorldGuard), `guard.blocked-pattern-words` (WorldEdit) and `write-allowlist`
(ExecutableItems). Those things stay possible at ADMIN, usually through MMCP's `command_run`.

A few keys are presets that shape what a tool creates, such as `templates` (Citizens), `layer` (squaremap) and
`mail.sender-name` (Essentials).

## Settings in MMCP's config that affect modules

| Key in `plugins/MMCP/config.yml` | Effect on modules |
|---|---|
| `disabled-addons` / `disabled-modules` | Turns modules off by id |
| `disabled-tools` | Turns single tools off by name |
| `security.max-effect` | Highest tier any token may use (default WRITE) |
| `roles` | Per-role tool patterns (`ei_*`, `!ei_remove`) and tier caps |
| `backups.keep` | Backups kept per module under `plugins/MMCP/backups/<id>/` |
| `limits.block-fill-max` | Base of the WorldEdit module's block cap (multiplied by its `limits.max-blocks-multiplier`) |
| `commands.allowlist`, `commands.stored-lines` | Checked when Citizens click commands, ExecutableItems activator commands and Denizen scripts are stored |
| `agent.chat` | The in-game agent's chat channel, used by the ChatControl module |
| `llm.tools`, `llm.skills` | Which module tools and skills the in-game agent gets |
