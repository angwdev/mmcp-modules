---
name: denizen-debugging
description: Use when a Denizen script does not load, does nothing, or does the wrong thing, or when asked to read Denizen errors or debug output.
arguments:
  - name: script
    description: The script or file that misbehaves
    required: false
---

# Debug a Denizen script

1. **Is debug on?** `mmcp_catalog` → the denizen module's `status.debug_enabled`. When false, Denizen
   prints no errors and MMCP captures nothing; ask the operator to run `/denizen debug` (or set it in
   Denizen's config) before going further.
2. **Static check:** `denizen_script action=get` for MMCP's files, then `denizen_script_check` on the text.
   Most problems show here with a line number: unknown commands, wrong argument counts, unknown tag
   parts, events that match nothing, undefined `<[definitions]>`.
3. **Load errors:** write the file again (`denizen_script write`) and read `load.errors_here`,
   `load.errors_elsewhere` and `not_loaded`. A script missing from `loaded_scripts` did not load. A
   duplicate script name in another file wins or loses at random: rename yours.
4. **Run it:** `denizen_run {task, player, definitions}` and read `output` line by line. Each executed
   command is printed with its arguments filled in, so a wrong value shows where it first appears.
   - `ERROR ... Tag ... is invalid!` → a tag returned nothing: check it with
     `denizen_meta {action: tag, query}` and with the real player or NPC attached.
   - `... does not have a linked player` → run with `player`, or pass the player as a definition.
   - Nothing printed with debug on → the script has `debug: false`, or the queue never started (wrong
     name, not a task script).
   - `finished: false` → a `wait` is still pending; check again later or shorten it.
5. **World events that never fire:** confirm the line with `denizen_meta {action: event, query}`; check
   the switches; remember `on` vs `after`; check that the script loaded.
6. **Fix and verify:** change the smallest thing, check, write, run again. Report what was wrong.

Common mistakes, with fixes: `mmcp://docs/denizen/guide/troubleshooting/common-mistakes`.
Reading the debug log: `mmcp://docs/denizen/guide/first-steps/problem-solving`.
