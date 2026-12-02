# Mini-commands and tiers

A command line in an activator is either one of SCore's **mini-commands** (`SEND_MESSAGE`, `PARTICLE`, `DASH`,
`DAMAGE`...) or, if it is not, a **console command**: SCore runs it as the server, with full power, every time a
player triggers the item. Lines stored in an item are therefore code, and MMCP treats them like code.

SCore decides by the start of the line, separately for each list: a player mini-command in a block list is not a block
command, and would run on the console. `ei_query action=schema section=mini_commands` lists the mini-commands of each
list with their syntax and tier.

## WRITE tier (`ei_activator`)

Allowed: messages (chat, action bar, boss bar), particles, swing and break animations, glowing, dashes, jumps and
projectile launches, damage and healing up to a cap (by default 40 points of damage or health, 20 of food; `write-caps.*`
in the module's config.yml), burning (up to 30 seconds by default, `write-caps.burn-seconds`), stun, the item's own look (name, lore, colour, model, durability), cooldowns, and the delay, loop and random
directives. Also teleports, spawning entities (`SPAWN_ENTITY`, with no cap on the amount), lightning and explosions,
adding enchantments or attributes, area mining and farming (`MINEINCUBE`, `VEIN_BREAKER`, `SMELT`...), gravity and
invulnerability changes, opening the ender chest and changing the material: the server owner chose to allow these at
the WRITE tier (`write-allowlist.caution-group: false` in the module's config.yml moves this group to ADMIN, and
`write-allowlist.add` and `write-allowlist.remove` change single names). Message text may not carry click tags. Capped amounts may not be placeholders, and they are read the
way SCore reads them: `4e2`, `+100`, `100d` and `0x1p9` are numbers too and count against the cap; `NaN` and
`Infinity` are refused.

## ADMIN tier only (`ei_activator_commands`)

- **Every other mini-command**, such as money, dropping or stealing items, placing blocks.
- **Console commands**: checked like `command_run` (MMCP's `commands:` blocklist or allowlist, and the caller's
  roles), because they run as the server. With `commands.stored-lines: allowlist` their command must be on
  `commands.allowlist`. `SUDO <command>` runs as the player and `SUDO_OP <command>` as the player with op; their
  command is checked the same way.
- **Mini-commands that hand a command to the server themselves**: `CHAT` text that starts with `/` is a command the
  player runs, so it is checked like `SUDO` (`CHAT` without a leading `/` is plain chat and needs no check; text that
  starts with a placeholder is refused, because it could become a `/` command). `SET_BLOCK`, `SET_BLOCK_POS`,
  `REPLACE_BLOCK` and `SETTEMPBLOCK` place a block whose name is not a plain Bukkit material with
  `execute at ... run setblock ...` on the console, so `execute` and `setblock` must pass the check for a server
  command. None of these can be stored from the WRITE tier.
- **Mini-commands that run nested lines** (`AROUND`, `MOB_AROUND`, `NEAREST`, `IF`, `WHILE`, `ALL_PLAYERS`,
  `HITSCAN_*`): MMCP cannot tell where their arguments end, so every word of the nested part is checked as the
  possible start of a console command; a blocked command anywhere refuses the line. The nested part is split where
  SCore splits it: at `<+>`, at `<+::stepN>`, and after the `)` of a `CONDITIONS(...)` prefix. Such lines therefore need
  `commands.stored-lines: same-as-run` (the default) with a blocklist. With `commands.stored-lines: allowlist`, with
  `commands.mode: allowlist`, or for a caller whose role lists commands, every one of those words (the distance, `true`,
  the mini-command names...) would have to be on the list, so in practice the line is refused. That is on purpose:
  write the nested effect as separate lines, or let an operator add it in ExecutableItems' own editor.

## Refused at every tier

Syntax SCore would split or rewrite: `+++`, `//`, a leading `/`, `FOR [...]`, `<+>` outside a nested-line
mini-command, a placeholder as the command name. Also `ACTIONBAR ON` and `ACTIONBAR OFF` (SCore replaces
`ACTIONBAR ON` with a line built from the item's name; write `ACTIONBAR <text> <seconds>`), and the word `NO_COLOR` in
a console command or a nested-line mini-command (SCore deletes it just before the command runs, so the command would
not be the one that was checked). An operator can still write those in ExecutableItems' own editor.

Official pages: [custom commands](https://ssomar-developement.github.io/Wiki/docs/tools-for-all-plugins-score/custom-commands/utility-commands).
