package net.angw.mmcp.modules.executableitems;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.angw.mmcp.modules.executableitems.MiniCommands.Dispatch;
import net.angw.mmcp.modules.executableitems.MiniCommands.Line;
import net.angw.mmcp.modules.executableitems.MiniCommands.ListKind;
import net.angw.mmcp.modules.executableitems.MiniCommands.Verdict;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Commands;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;

/**
 * Activators: {@code ei_activator} (WRITE) builds and edits them from allowlisted mini-commands only, and never touches
 * one that holds anything else; {@code ei_activator_commands} (ADMIN, two-step) sets one command list to any lines that
 * pass MMCP's deferred command policy, with a preview of what each line is and as whom it runs.
 */
final class ActivatorTools {
    static final List<String> ACTIONS = List.of("add", "edit", "remove");

    private final Ei ei;
    private final QueryTool query;

    ActivatorTools(Ei ei, QueryTool query) {
        this.ei = ei;
        this.query = query;
    }

    ToolDef activator() {
        Schema.ObjectSchema o = Schema.object()
                .req("action", Schema.enumOf("Action", ACTIONS))
                .req("id", Schema.string("Item id"))
                .prop("activator", Schema.string("Activator id (edit/remove; optional for add)"))
                .prop("trigger", Schema.string("e.g. PLAYER_RIGHT_CLICK (ei_query schema section=triggers)"))
                .prop("name", Schema.string("Label in ExecutableItems' editor (up to activators.max-name-length, default 128)"));
        // Size limits come from config.yml and are checked when the call runs, so /mmcp reload applies; the schema names the defaults.
        for (ListKind k : ListKind.values()) {
            o.prop(ActivatorModel.listArg(k), Schema.array(Schema.string(null),
                    "Allowlisted mini-commands and directives; replaces the list (up to mini-commands.max-lines lines, default 64, of "
                            + "mini-commands.max-line-length characters, default 512)"));
        }
        o.prop("cooldown_seconds", Schema.integer("Up to activators.max-cooldown-seconds (default 86400)").min(0))
                .prop("cooldown_message", Schema.string("Shown while cooling down; empty hides it (up to "
                        + "activators.max-cooldown-message-length, default 256)"))
                .prop("uses_per_activation", Schema.integer("Uses spent per activation (up to activators.max-uses-per-activation, default 64)").min(0))
                .prop("cancel_event", Schema.bool(null))
                .prop("slots", Schema.array(Schema.string("main_hand, off_hand, head, chest, legs, feet, or a slot number 0-40"), null).maxItems(41))
                .prop("loop_ticks", Schema.integer("LOOP trigger: every N ticks (activators.min-loop-ticks to activators.max-loop-ticks, "
                        + "default 10 to 72000)").min(1))
                .prop("force", Schema.bool("Write even if ExecutableItems reports new load errors"));
        return ToolDef.builder("ei_activator")
                .title("ExecutableItems: item abilities")
                .description("""
                        Add, edit or remove an item's activator: a trigger plus the lines it runs. Actions: add {id, trigger, \
                        player_commands?, ...}; edit {id, activator, ...fields}: changes only what is given; remove {id, \
                        activator}. Lines may only be MMCP-allowlisted SCore mini-commands (messages, particles, animations, \
                        dashes and launches, capped damage and healing, item cosmetics, teleports, spawning, lightning and \
                        explosions, enchantments and attributes, area mining) and DELAY/DELAYTICK/LOOP/RANDOM directives: \
                        ei_query schema section=mini_commands lists them. Console commands and other mini-commands (money, \
                        dropping or stealing items, placing blocks...) need ei_activator_commands (ADMIN). Activators that already hold \
                        such lines are read-only here (ei_query get shows why). Backed up first (ei_restore).""")
                .schema(o)
                .effect(Effect.WRITE)
                .handler((a, ctx) -> ToolResult.of(runActivator(a)));
    }

    private Map<String, Object> runActivator(Args a) throws Exception {
        String action = a.action("action", ACTIONS);
        String id = Checks.existingId(a.nonBlank("id"));
        Settings settings = ei.settings();
        MiniCommands.Registry reg = ei.registry(settings.lines());
        ActivatorModel.Limits lim = settings.activators();
        synchronized (ei.writeLock) {
            Path file = ei.s.sync(() -> Ei.requireFile(id));
            Map<String, Object> before = Ei.readTree(file);
            Map<String, Object> tree = ItemModel.deepCopy(before);
            Map<String, Object> acts = ItemModel.map(tree.get("activators"));
            String actId;
            List<String> changed;
            switch (action) {
                case "add" -> {
                    if (acts.size() >= lim.maxActivators()) {
                        throw ToolError.invalid("The item already has " + acts.size() + " activators (activators.max-per-item is "
                                + lim.maxActivators() + ")");
                    }
                    if (!Ei.premium() && !acts.isEmpty()) {
                        throw new ToolError(ErrorCode.UNSUPPORTED, "The free ExecutableItems allows one activator per item");
                    }
                    actId = ActivatorModel.newId(acts, a.optString("activator", null));
                    Map<String, Object> act = new LinkedHashMap<>();
                    changed = ActivatorModel.apply(act, a, reg, lim, ei.triggers(), Ei.premium(), true);
                    acts.put(actId, act);
                }
                case "edit" -> {
                    actId = a.nonBlank("activator");
                    Map<String, Object> act = existing(reg, acts, id, actId);
                    changed = ActivatorModel.apply(act, a, reg, lim, ei.triggers(), Ei.premium(), false);
                    acts.put(actId, act);
                }
                default -> {
                    actId = a.nonBlank("activator");
                    existing(reg, acts, id, actId);
                    acts.remove(actId);
                    changed = List.of("removed");
                }
            }
            tree.put("activators", acts);
            Ei.Written w = ei.write("ei_activator " + action + " " + id + " " + actId, id, file, before, tree, a.bool("force", false));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("action", action);
            out.put("activator", actId);
            out.put("changed", changed);
            out.put("backup", w.backup());
            out.put("loaded", w.loaded());
            if (!w.loadErrors().isEmpty()) out.put("load_errors", Ei.wrapErrors(w.loadErrors()));
            out.put("item", query.describe(id, file, w.tree()));
            return out;
        }
    }

    /** An activator the WRITE tier may change; FORBIDDEN with the reasons otherwise. */
    private Map<String, Object> existing(MiniCommands.Registry reg, Map<String, Object> acts, String id, String actId) {
        if (!acts.containsKey(actId)) throw ToolError.notFound("Item " + id + " has no activator '" + actId + "'", "ei_query get lists them");
        Map<String, Object> act = ItemModel.map(acts.get(actId));
        List<Map<String, Object>> ro = ActivatorModel.readOnlyReasons(reg, act);
        if (!ro.isEmpty()) {
            // The message carries MMCP's words only; the lines themselves (staff-written) are in details, wrapped.
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("read_only_because", ro);
            throw new ToolError(ErrorCode.FORBIDDEN, "Activator '" + actId + "' holds lines the WRITE tier may not change: "
                    + ActivatorModel.summary(ro.getFirst()) + (ro.size() > 1 ? " (and " + (ro.size() - 1) + " more, in details)" : ""),
                    "An operator can change it with ei_activator_commands (ADMIN) or ExecutableItems' editor", details);
        }
        return act;
    }

    // ---- ADMIN: command lists ------------------------------------------------------------------------------------

    ToolDef commands() {
        return ToolDef.builder("ei_activator_commands")
                .title("ExecutableItems: activator command lines")
                .description("""
                        Sets the commands an ExecutableItems activator runs (ADMIN, two-step). Replaces one command list of an existing activator (create the activator with \
                        ei_activator first): {id, activator, list, lines[]}. Lines may be any SCore mini-command, a directive, \
                        or a console command. Console commands run as the server whenever a player triggers the item, so \
                        their command is checked like command_run (and, with commands.stored-lines: allowlist, must be on \
                        commands.allowlist); SUDO lines run as the player and \
                        SUDO_OP lines as the player with op, and their command is checked the same way; so is CHAT text \
                        that starts with '/' (the player runs it) and the console setblock that SET_BLOCK, SET_BLOCK_POS, \
                        REPLACE_BLOCK and SETTEMPBLOCK may run (it needs execute and setblock to pass). Other mini-commands \
                        that run nested lines (AROUND, IF, NEAREST...) are accepted only when every word of their nested \
                        part passes the check for a server command (a blocked command anywhere refuses them): they need \
                        commands.stored-lines: same-as-run, or every one of those words on commands.allowlist (and among \
                        the caller's role commands), which in practice refuses them. Lines SCore would split or rewrite \
                        (+++, //, FOR, ACTIONBAR ON) are refused, and so is the word NO_COLOR in a console or nested line \
                        (SCore deletes it after the check). The first call returns a preview of every line; call again \
                        with the same arguments and confirm_token. Backed up first (ei_restore).""")
                .schema(ei.s.withConfirm(Schema.object()
                        .req("id", Schema.string("Item id"))
                        .req("activator", Schema.string("Activator id (ei_query get)"))
                        .req("list", Schema.enumOf("Which command list", ListKind.ids()))
                        .req("lines", Schema.array(Schema.string(null), "The new list (empty clears it; up to mini-commands.max-lines "
                                + "lines, default 64, of mini-commands.max-line-length characters, default 512)"))
                        .prop("force", Schema.bool("Write even if ExecutableItems reports new load errors"))))
                .effect(Effect.ADMIN)
                .handler(ei.s.twoStep("ei_activator_commands", this::preview, this::execute));
    }

    /** Every line with what it is and who runs it; throws if any is refused. */
    private List<Map<String, Object>> plan(CallContext ctx, ListKind list, List<String> lines) {
        MiniCommands.Policy limits = ei.settings().lines();
        if (lines.size() > limits.maxLines()) {
            throw ToolError.invalid("'lines' has more than " + limits.maxLines() + " lines (mini-commands.max-lines)");
        }
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).strip().length() > limits.maxLineLength()) {
                throw ToolError.invalid("'lines' line " + (i + 1) + " is longer than " + limits.maxLineLength()
                        + " characters (mini-commands.max-line-length)");
            }
        }
        List<Line> classified = MiniCommands.classifyAll(ei.registry(limits), list, lines);
        List<Map<String, Object>> out = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < classified.size(); i++) {
            Line l = classified.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("line", l.text().strip());
            String where = "line " + (i + 1) + " '" + l.text().strip() + "'";
            switch (l.verdict()) {
                case ALLOWED, DENIED -> {
                    m.put("kind", "mini_command");
                    m.put("command", l.command());
                    m.put("runs", "SCore's " + l.command() + " mini-command" + dispatchNote(l.dispatches()));
                    String refused = dispatchRefusal(ei.s.commands(), ctx, l.dispatches());
                    if (refused != null) problems.add(where + ": " + refused);
                }
                case DIRECTIVE -> {
                    m.put("kind", "directive");
                    m.put("command", l.command());
                }
                case CONSOLE -> {
                    m.put("kind", "console_command");
                    m.put("runs", "as the server (console), with placeholders filled in");
                    Commands.Decision d = ei.s.commands().checkDeferred(ctx, probe(l.text().strip()), true);
                    if (!d.allowed()) problems.add(where + ": " + d.reason());
                }
                case RUNNER -> {
                    if (l.nested() != null && !l.nested().isEmpty()) {
                        boolean op = !l.command().equals("SUDO");
                        m.put("kind", "mini_command");
                        m.put("command", l.command());
                        m.put("runs", "'" + l.nested() + "' as the player" + (op ? " with operator rights" : ""));
                        String nested = l.nested();
                        if (nested.split("\\s+", 2)[0].contains("%")) problems.add(where + ": a placeholder in the nested command name");
                        else {
                            Commands.Decision d = ei.s.commands().checkDeferred(ctx, probe(nested), op);
                            if (!d.allowed()) problems.add(where + ": " + d.reason());
                        }
                    } else {
                        m.put("kind", "mini_command");
                        m.put("command", l.command());
                        m.put("runs", "nested lines for each player, mob or condition it selects; any that is not a mini-command "
                                + "runs as the server");
                        String refused = nestedRefusal(ctx, l.text().strip());
                        if (refused != null) problems.add(where + ": " + refused);
                    }
                }
                case BAD_SYNTAX -> problems.add(where + ": " + l.reason());
            }
            out.add(m);
        }
        problems.addAll(MiniCommands.blockProblems(classified));
        if (!problems.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("problems", problems);
            details.put("lines", out);
            boolean policy = classified.stream()
                    .anyMatch(l -> l.verdict() == Verdict.CONSOLE || l.verdict() == Verdict.RUNNER || !l.dispatches().isEmpty());
            throw new ToolError(ErrorCode.FORBIDDEN, "Refused: " + problems.getFirst(),
                    policy ? "Lines that run as the server or with op need their command on commands.allowlist in MMCP's config.yml" : null, details);
        }
        return out;
    }

    /**
     * AROUND, IF, NEAREST... carry nested lines after arguments whose number MMCP does not know. Every word of the nested
     * part (each piece SCore would split off: {@link MiniCommands#nestedStarts}) is checked as the possible start of a
     * command that runs as the server, so a blocked root anywhere refuses the line. Null when every possible start passes.
     */
    private String nestedRefusal(CallContext ctx, String line) {
        for (String start : MiniCommands.nestedStarts(line)) {
            Commands.Decision d = ei.s.commands().checkDeferred(ctx, probe(start), true);
            if (!d.allowed()) return "its nested part could run '" + start + "': " + d.reason();
            String dispatched = dispatchRefusal(ei.s.commands(), ctx, MiniCommands.nestedDispatches(start));
            if (dispatched != null) return "its nested part '" + start + "': " + dispatched;
        }
        return null;
    }

    /**
     * CHAT text that starts with '/' runs as the player, and the block-setting mini-commands may run
     * {@code execute ... run setblock} on the console: both go through the command policy like SUDO and console lines.
     * Null when nothing is dispatched or all of it passes.
     */
    static String dispatchRefusal(Commands commands, CallContext ctx, List<Dispatch> dispatches) {
        for (Dispatch d : dispatches) {
            if (d.problem() != null) return d.problem();
            Commands.Decision dec = commands.checkDeferred(ctx, probe(d.line()), d.asServer());
            if (!dec.allowed()) {
                return (d.asServer() ? "it may run '" + d.line() + "' as the server: " : "it runs '" + d.line() + "' as the player: ") + dec.reason();
            }
        }
        return null;
    }

    private static String dispatchNote(List<Dispatch> dispatches) {
        for (Dispatch d : dispatches) {
            if (d.problem() != null) continue;
            return d.asServer() ? "; with a material that is not a plain Bukkit name it runs 'execute at ... run setblock ...' as the server"
                    : "; its text starts with '/', so the player runs '" + d.line() + "'";
        }
        return "";
    }

    /** Placeholders are filled when the line runs; check the policy with a stand-in word. */
    static String probe(String line) {
        return line.replaceAll("%[^%\\s]+%", "Player");
    }

    private record Target(Path file, Map<String, Object> tree, Map<String, Object> act, ListKind list) {}

    private Target target(Args a) throws Exception {
        String id = Checks.existingId(a.nonBlank("id"));
        String actId = a.nonBlank("activator");
        ListKind list = ListKind.of(a.action("list", ListKind.ids()));
        Path file = ei.s.sync(() -> Ei.requireFile(id));
        Map<String, Object> tree = Ei.readTree(file);
        Map<String, Object> acts = ItemModel.map(tree.get("activators"));
        if (!acts.containsKey(actId)) throw ToolError.notFound("Item " + id + " has no activator '" + actId + "'", "ei_query get lists them");
        Map<String, Object> act = ItemModel.map(acts.get(actId));
        String trigger = String.valueOf(act.get("option")).toUpperCase(Locale.ROOT);
        if (!a.stringList("lines").isEmpty() && !ei.triggers().offers(trigger, list)) {
            throw ToolError.invalid("Trigger " + trigger + " has no " + list.id() + " target, so these lines would never run");
        }
        return new Target(file, tree, act, list);
    }

    private Map<String, Object> preview(Args a, CallContext ctx) throws Exception {
        Target t = target(a);
        List<Map<String, Object>> lines = plan(ctx, t.list(), a.stringList("lines"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.string("id"));
        m.put("activator", a.string("activator"));
        m.put("trigger", t.act().get("option"));
        m.put("list", ActivatorModel.listArg(t.list()));
        Object old = t.act().get(t.list().key);
        List<Object> current = new ArrayList<>();
        if (old instanceof List<?> l) for (Object o : l) current.add(Untrusted.wrap("ei_command", String.valueOf(o)));
        m.put("replaces", current);
        m.put("lines", lines);
        m.put("meaning", "Whenever the item's " + t.act().get("option") + " trigger fires, these lines run in order"
                + (t.list() == ListKind.PLAYER ? " for the player holding it." : " on its " + t.list().id() + " target."));
        return m;
    }

    private ToolResult execute(Args a, CallContext ctx) throws Exception {
        synchronized (ei.writeLock) {
            Target t = target(a);
            plan(ctx, t.list(), a.stringList("lines")); // again: the policy may have changed since the preview
            String id = a.string("id");
            String actId = a.string("activator");
            Map<String, Object> before = t.tree();
            Map<String, Object> tree = ItemModel.deepCopy(before);
            Map<String, Object> acts = ItemModel.map(tree.get("activators"));
            Map<String, Object> act = ItemModel.map(acts.get(actId));
            List<String> stored = new ArrayList<>();
            for (String l : a.stringList("lines")) stored.add(l.strip());
            act.put(t.list().key, stored);
            acts.put(actId, act);
            tree.put("activators", acts);
            Ei.Written w = ei.write("ei_activator_commands " + id + " " + actId + " " + t.list().id(), id, t.file(), before, tree,
                    a.bool("force", false));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", id);
            out.put("activator", actId);
            out.put("list", ActivatorModel.listArg(t.list()));
            out.put("backup", w.backup());
            out.put("loaded", w.loaded());
            if (!w.loadErrors().isEmpty()) out.put("load_errors", Ei.wrapErrors(w.loadErrors()));
            Map<String, Object> now = ItemModel.map(ItemModel.map(w.tree().get("activators")).get(actId));
            if (!now.isEmpty()) out.put("now", QueryTool.wrapActivator(ActivatorModel.view(ei.registry(), actId, now)));
            return ToolResult.of(out);
        }
    }
}
