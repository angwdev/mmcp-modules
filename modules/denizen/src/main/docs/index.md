# Denizen module

MMCP's `denizen` module lets it write, check, load and run Denizen scripts, backed by Denizen's own
reference documentation, and read and set Denizen flags (`denizen_query`, `denizen_edit`).

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `denizen_meta` | READ | Look up a command, tag (traced part by part), event line, mechanism, object type, language page or assignment action; name search |
| `denizen_script_check` | READ | Lint a script without loading it; line-numbered findings |
| `denizen_script` | ADMIN | Script files under `plugins/Denizen/scripts/mmcp/`: list, get, write (check, backup, reload), remove and restore (two-step), backups |
| `denizen_run` | ADMIN | Run a task script or one command line with a player and NPC attached; returns the queue's debug output (two-step) |

Scripts are code that runs with the server's full power, so writing and running them is ADMIN. The
lookups and the checker are READ and change nothing.

`denizen_run`, `denizen_script write` and `denizen_script restore` also need `ex` to be allowed by
MMCP's command policy (`commands:` and `roles:` in MMCP's config.yml): running a line is `/ex`, and a
script that is written or restored is code the server keeps and runs, so it is checked as a stored line.
An operator who blocks `ex` blocks all three.

## How the pieces fit

1. Look things up first: `denizen_meta command narrate`, `denizen_meta tag <player.location.world>`,
   `denizen_meta event "on player breaks block"`. Never guess a tag or an event line.
2. Draft the script and run `denizen_script_check`. Fix every error; read the warnings.
3. `denizen_script write` checks again (errors refuse the write unless `force`), backs up the old file,
   writes, reloads every script and returns Denizen's own load errors for the file.
4. Test a task with `denizen_run`, read the output, and iterate.

The skill `denizen-write-a-script` walks through this; `denizen-debugging` explains the output.

## Reference pages

- `mmcp://docs/denizen/commands`: every command, with links to its page.
- `mmcp://docs/denizen/tags`: tags by base and object type.
- `mmcp://docs/denizen/events`, `.../mechanisms`, `.../objects`, `.../languages`, `.../actions`.
- `mmcp://docs/denizen/guide`: the Denizen Beginner's Guide, chapter by chapter.
- `mmcp://docs/denizen/license`: where the text comes from and its license.

`docs_search` searches all of it, guide included.

## Versions

The reference is generated at build time from the Denizen and Denizen-Core commits that match the
installed build (see the module's `docs.lock`). `mmcp_catalog` shows the installed and documented builds
and warns when they differ: then newer commands, tags or events may be missing here, and the checker
may report them as unknown.

## Limits

- The checker reads the bundled meta, plus the commands, tag bases and scripts the running server has
  registered. It does not know Depenizen or other Denizen addons in depth (their commands are accepted,
  not checked).
- Load errors are captured from Denizen's debug output. With global debug off (`/denizen debug`)
  nothing is printed, and the tools say so instead of reporting a clean load.
- MMCP only writes under `plugins/Denizen/scripts/mmcp/`. Scripts elsewhere are left alone.
- Script files are at most 256 KB (`scripts.max-bytes`), the checker lists at most 200 findings
  (`checker.max-findings`), and a run keeps at most 300 debug lines (`debug.max-lines`) and waits at
  most 30 seconds (`run.max-wait-seconds`). These and the module's other limits are set in
  `plugins/MMCP-Denizen/config.yml`; `/mmcp reload` applies changes.
