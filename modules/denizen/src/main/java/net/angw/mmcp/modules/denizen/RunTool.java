package net.angw.mmcp.modules.denizen;

import com.denizenscript.denizen.objects.NPCTag;
import com.denizenscript.denizen.objects.PlayerTag;
import com.denizenscript.denizen.utilities.implementation.BukkitScriptEntryData;
import com.denizenscript.denizencore.DenizenCore;
import com.denizenscript.denizencore.objects.core.ElementTag;
import com.denizenscript.denizencore.scripts.ScriptRegistry;
import com.denizenscript.denizencore.scripts.containers.ScriptContainer;
import com.denizenscript.denizencore.scripts.queues.ScriptQueue;
import com.denizenscript.denizencore.utilities.CoreConfiguration;
import com.denizenscript.denizencore.utilities.CoreUtilities;
import com.denizenscript.denizencore.utilities.ExCommandHelper;
import com.denizenscript.denizencore.utilities.ScriptUtilities;
import com.denizenscript.denizencore.utilities.debugging.DebugInternals;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.regex.Pattern;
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
import org.bukkit.entity.Player;

/**
 * {@code denizen_run} (ADMIN, two-step): runs a task script, or one command line as {@code /ex} would, with an optional
 * player and NPC attached, and returns the debug output of that queue. The line or task is checked against MMCP's
 * command policy as {@code ex ...}, with the caller's roles, so an operator who blocked {@code ex} blocks this too.
 */
final class RunTool {
    private static final Pattern DEF_NAME = Pattern.compile("[A-Za-z0-9_]{1,48}");
    private final DenizenHost host;

    RunTool(DenizenHost host) {
        this.host = host;
    }

    ToolDef tool() {
        return ToolDef.builder("denizen_run")
                .title("Denizen: run a task or one command")
                .description("""
                        Runs a Denizen task script now (ADMIN, two-step). Runs a Denizen task script (task, with path? for a sub-script and definitions? as \
                        name→text) or one command line (line, as '/ex <line>' would, without the leading '-'), with an optional \
                        player (online name) and npc (Citizens NPC id) attached as <player> and <npc>. The first call returns a \
                        preview and confirm_token; call again with the same arguments and the token to run. Returns the queue's \
                        debug output (wrapped as untrusted) and whether it finished within wait_seconds (default 5, at most 30 \
                        by default; a queue with 'wait' keeps running after that). Output needs Denizen's global debug on and \
                        the script not set to debug: false.""")
                .schema(host.s.withConfirm(Schema.object()
                        .prop("task", Schema.string("Task script name").maxLength(100))
                        .prop("path", Schema.string("task: sub-script path inside the task (rarely needed)").maxLength(100))
                        .prop("definitions", Schema.anyObject("task: definitions, name to text, e.g. {\"target\": \"Steve\"}"))
                        .prop("line", Schema.string("One command line, e.g. narrate \"hi <player.name>\" (at most 2000 characters by default)"))
                        .prop("player", Schema.string("Online player attached as <player>").maxLength(64))
                        .prop("npc", Schema.integer("Citizens NPC id attached as <npc>").range(0, Integer.MAX_VALUE))
                        .prop("wait_seconds", Schema.integer("How long to wait for the queue (default 5)").min(0))))
                .effect(Effect.ADMIN)
                .longRunning()
                .handler(host.s.twoStep("denizen_run", this::preview, this::execute));
    }

    /** What will run, checked. */
    private record Plan(String task, String line, String path, Map<String, String> defs, String player, Integer npc) {
        String describe() {
            return task != null ? "task " + task + (path == null ? "" : " (path " + path + ")") : "line: " + line;
        }
    }

    private Plan plan(Args a, CallContext ctx) {
        boolean hasTask = a.has("task");
        boolean hasLine = a.has("line");
        if (hasTask == hasLine) throw ToolError.invalid("Give either task or line");
        String task = hasTask ? a.nonBlank("task").toLowerCase(Locale.ROOT) : null;
        String line = hasLine ? a.nonBlank("line").strip() : null;
        Settings cfg = host.cfg;
        if (line != null) {
            int maxLine = cfg.runMaxLineLength();
            if (line.length() > maxLine) throw ToolError.invalid("line is longer than " + maxLine + " characters");
            if (line.startsWith("-")) line = line.substring(1).strip();
            if (line.contains("\n") || line.contains("\r")) throw ToolError.invalid("line must be a single line");
        }
        Map<String, String> defs = new LinkedHashMap<>();
        Args d = a.optObject("definitions");
        if (d != null) {
            if (task == null) throw ToolError.invalid("definitions only apply to a task");
            for (Map.Entry<String, Object> e : d.raw().entrySet()) {
                if (!DEF_NAME.matcher(e.getKey()).matches()) throw ToolError.invalid("Definition names are letters, digits and _: " + e.getKey());
                defs.put(e.getKey(), String.valueOf(e.getValue()));
            }
            int maxDefs = cfg.runMaxDefinitions();
            if (defs.size() > maxDefs) throw ToolError.invalid("At most " + maxDefs + " definitions");
        }
        a.intIn("wait_seconds", cfg.runDefaultWaitSeconds(), 0, cfg.runMaxWaitSeconds()); // refused in the preview too
        Commands.Decision dec = host.s.commands().check(ctx, "ex " + (task != null ? "run " + task : line));
        if (!dec.allowed()) {
            throw new ToolError(ErrorCode.FORBIDDEN, "MMCP's command policy refuses '/ex': " + dec.reason(),
                    "denizen_run counts as running '/ex'; the operator's commands: settings decide");
        }
        return new Plan(task, line, a.has("path") ? a.nonBlank("path") : null, defs,
                a.has("player") ? a.nonBlank("player") : null, a.has("npc") ? a.integer("npc") : null);
    }

    /** Main thread: the task's container, checked. */
    private static ScriptContainer container(Plan p) {
        ScriptContainer c = ScriptRegistry.getScriptContainer(p.task());
        if (c == null) throw ToolError.notFound("No loaded script named " + p.task(), "denizen_script action=list shows MMCP's files; scripts load on write");
        if (!c.getContainerType().equalsIgnoreCase("task")) {
            throw ToolError.invalid("Script " + c.getName() + " is a " + c.getContainerType().toLowerCase(Locale.ROOT) + " script; only task scripts can be run");
        }
        return c;
    }

    /** Main thread. */
    private BukkitScriptEntryData data(Plan p) {
        PlayerTag player = null;
        if (p.player() != null) {
            Player online = host.s.onlinePlayer(p.player());
            player = PlayerTag.mirrorBukkitPlayer(online);
        }
        NPCTag npc = null;
        if (p.npc() != null) {
            try {
                npc = NPCTag.valueOf(String.valueOf(p.npc()), CoreUtilities.noDebugContext);
            } catch (LinkageError | RuntimeException e) {
                throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "NPC context needs Citizens: " + e.getMessage());
            }
            if (npc == null) throw ToolError.notFound("No Citizens NPC with id " + p.npc(), "npc_query action=list");
        }
        return new BukkitScriptEntryData(player, npc);
    }

    private Map<String, Object> preview(Args a, CallContext ctx) throws Exception {
        Plan p = plan(a, ctx);
        return host.s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("will_run", p.describe());
            if (p.task() != null) {
                ScriptContainer c = container(p);
                m.put("script_file", c.getRelativeFileName());
                if (!p.defs().isEmpty()) m.put("definitions", p.defs());
            } else {
                String cmd = p.line().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
                if (cmd.startsWith("~") || cmd.startsWith("^")) cmd = cmd.substring(1);
                if (!DenizenCore.commandRegistry.instances.containsKey(cmd)) {
                    throw ToolError.invalid("Unknown Denizen command '" + cmd + "' (denizen_meta action=search)");
                }
            }
            data(p);
            m.put("player", p.player());
            m.put("npc", p.npc());
            m.put("note", "Denizen scripts run with server power: anything the line or task does happens for real.");
            return m;
        });
    }

    private ToolResult execute(Args a, CallContext ctx) throws Exception {
        Plan p = plan(a, ctx);
        int wait = a.intIn("wait_seconds", host.cfg.runDefaultWaitSeconds(), 0, host.cfg.runMaxWaitSeconds());
        DebugText.Sink sink = host.cfg.debugSink();
        CompletableFuture<Void> done = new CompletableFuture<>();
        ScriptQueue queue = host.s.sync(() -> {
            BukkitScriptEntryData data = data(p);
            Consumer<ScriptQueue> configure = q -> {
                q.debugOutput = sink;
                for (Map.Entry<String, String> e : p.defs().entrySet()) q.addDefinition(e.getKey(), new ElementTag(e.getValue()));
                q.callBack(() -> done.complete(null));
            };
            Consumer<String> prev = DebugInternals.specialBackupSender;
            DebugInternals.specialBackupSender = sink; // errors raised before the queue exists (unknown command, bad syntax)
            try {
                if (p.task() != null) {
                    ScriptQueue q = ScriptUtilities.createAndStartQueue(container(p), p.path(), data, null, configure, null, null, null, null);
                    if (q == null) throw ToolError.invalid("The task has no script" + (p.path() == null ? "" : " at path " + p.path()));
                    return q;
                }
                return ExCommandHelper.runString("MMCP_RUN", p.line(), data, configure);
            } finally {
                DebugInternals.specialBackupSender = prev;
            }
        });
        if (queue == null) {
            // Checked before waiting: no queue means no callback, and the wait would run out for nothing.
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("output", DenizenHost.wrap(sink.lines()));
            throw new ToolError(ErrorCode.INVALID_ARGUMENT, "Denizen did not start a queue for " + p.describe(),
                    "See details.output for what Denizen printed", details);
        }
        boolean finished;
        try {
            done.get(wait, TimeUnit.SECONDS);
            finished = true;
        } catch (TimeoutException e) {
            // Not queue.isStopped: a 'wait' replaces the queue with a timed one and stops the original, while the
            // callback (moved to the replacement) has not run yet.
            finished = done.isDone();
        }
        // The queue belongs to the server thread: its id and determinations are read there, with the debug switch.
        record After(String id, String determinations, boolean debugOn) {}
        After after = host.s.sync(() -> new After(queue.id,
                queue.determinations == null || queue.determinations.isEmpty() ? null : queue.determinations.identify(),
                CoreConfiguration.shouldShowDebug));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ran", p.describe());
        m.put("queue", after.id());
        m.put("finished", finished);
        if (!finished) m.put("note", "Still running after " + wait + " s (a 'wait' in the script?); it continues on its own.");
        List<Object> out = new ArrayList<>();
        for (String l : sink.lines()) out.add(Untrusted.wrap("denizen_debug", l));
        m.put("output", out);
        if (sink.dropped() > 0) m.put("lines_dropped", sink.dropped());
        if (after.determinations() != null) m.put("determinations", Untrusted.wrap("denizen_determination", after.determinations()));
        boolean debugOn = after.debugOn();
        if (!debugOn) m.put("debug_enabled", false);
        if (out.isEmpty()) {
            m.put("output_note", debugOn ? "No debug output: the script may have debug: false." : "Denizen's global debug is off (/denizen debug), so nothing was captured.");
        }
        return ToolResult.of(m);
    }
}
