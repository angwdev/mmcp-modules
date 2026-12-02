package net.angw.mmcp.modules.citizens;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Commands;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.trait.CommandTrait;

/**
 * {@code npc_commands} (ADMIN, two-step): commands that run when a player clicks an NPC. They run long after the call,
 * as the player, as the player with op, or as the console, so every line passes MMCP's deferred command check (lines
 * that run with server power need their root on {@code commands.allowlist}), and the preview says exactly what will
 * run and as whom.
 */
final class ClickCommands {
    static final List<String> ACTIONS = List.of("add", "remove", "clear");
    static final List<String> HANDS = List.of("right", "left", "both", "shift_right", "shift_left");

    private final Npcs npcs;

    ClickCommands(Npcs npcs) {
        this.npcs = npcs;
    }

    ToolDef tool() {
        return ToolDef.builder("npc_commands")
                .title("Citizens: NPC click commands")
                .description("""
                        Sets the commands an NPC runs when clicked (ADMIN, two-step). Commands a Citizens NPC runs when a player clicks it (npc_query get lists them with \
                        their command_id). Actions: add {id, command, hand?=right, as?=player, cooldown_seconds?, \
                        delay_ticks?, permission?, cost?} ; remove {id, command_id} ; clear {id}.
                        as: player (the clicker's own permissions), op (the clicker with operator rights for that line), \
                        server (the console). Lines run later with that power, so each is checked against MMCP's command \
                        policy now (with commands.stored-lines: allowlist, op/server lines also need their command on \
                        commands.allowlist). Citizens replaces <p> with \
                        the clicker's name and <id> with the NPC's id; placeholders that become free text (<npc>, <owner>, \
                        <world>, %...%) are refused. The first call returns a preview and confirm_token; call again with the same \
                        arguments and the token to apply. Backed up first (npc_restore). The longest line, cooldown, delay and \
                        cost are set in the module's config.yml.""")
                .schema(npcs.s.withConfirm(Schema.object()
                        .req("action", Schema.enumOf("Action", ACTIONS))
                        .req("id", Schema.integer("NPC id"))
                        .prop("command", Schema.string("Command line without the leading slash, e.g. 'warp shop' or 'give <p> bread 1' (at most 512 characters by default)"))
                        .prop("hand", Schema.enumOf("Which click runs it (default right)", HANDS))
                        .prop("as", Schema.enumOf("Who runs it (default player)", "player", "op", "server"))
                        .prop("cooldown_seconds", Schema.integer("Per-player cooldown (at most one year by default)").min(0))
                        .prop("delay_ticks", Schema.integer("Wait before running (at most 72000, one hour, by default)").min(0))
                        .prop("permission", Schema.string("Permission the clicker needs").maxLength(128))
                        .prop("cost", Schema.number("Vault money the clicker pays (at most 1000000000 by default)").min(0))
                        .prop("command_id", Schema.integer("remove: the command's id from npc_query get"))))
                .effect(Effect.ADMIN)
                .handler(npcs.s.twoStep("npc_commands", this::preview, this::execute));
    }

    /** What an add would store, after every check. */
    private record Plan(String line, Checks.RunAs as, CommandTrait.Hand hand, Commands.Decision decision) {}

    private Plan plan(Args a, CallContext ctx) {
        Settings cfg = npcs.cfg;
        String line = Checks.commandLine(a.string("command"), cfg.commandMaxLength());
        a.intIn("cooldown_seconds", 0, 0, cfg.commandMaxCooldownSeconds());
        a.intIn("delay_ticks", 0, 0, cfg.commandMaxDelayTicks());
        Checks.numberIn(a, "cost", 0, 0, cfg.commandMaxCost());
        Checks.RunAs as = Checks.RunAs.of(a.optString("as", "player"));
        String handName = a.has("hand") ? a.action("hand", HANDS) : "right";
        CommandTrait.Hand hand = CommandTrait.Hand.valueOf(handName.toUpperCase(Locale.ROOT));
        // Placeholders such as <p> are filled in by Citizens at click time: the line is checked with stand-ins, and
        // placeholders whose value is free text (<npc>, %...%) are refused.
        Commands.Decision d = npcs.s.commands().checkDeferred(ctx, Checks.commandProbe(line), as.asServer());
        if (!d.allowed()) {
            throw new ToolError(ErrorCode.FORBIDDEN, "Command refused by MMCP's command policy: " + d.reason(),
                    as.asServer() ? "Lines that run as op or server need their command on commands.allowlist in MMCP's config.yml" : null);
        }
        if (a.has("cost") && a.number("cost") > 0 && !Shops.hasEconomy()) throw ToolError.invalid("cost needs Vault and an economy plugin");
        return new Plan(line, as, hand, d);
    }

    private Map<String, Object> preview(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", ACTIONS);
        int id = a.integer("id");
        Plan plan = action.equals("add") ? plan(a, ctx) : null;
        return npcs.s.sync(() -> {
            NPC n = Npcs.npc(id);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            m.put("npc", npcs.describe(n, false));
            switch (action) {
                case "add" -> {
                    m.put("will_run", plan.line());
                    m.put("as", plan.as().name().toLowerCase(Locale.ROOT));
                    m.put("meaning", "When a player " + click(plan.hand()) + "s NPC " + id + ", the server runs '" + plan.line() + "' "
                            + plan.as().describe() + ".");
                    if (a.has("permission")) m.put("permission", a.string("permission"));
                    if (a.has("cooldown_seconds")) m.put("cooldown_seconds", a.integer("cooldown_seconds"));
                }
                case "remove" -> m.put("removes", find(n, a.integer("command_id")));
                case "clear" -> {
                    CommandTrait ct = n.getTraitNullable(CommandTrait.class);
                    m.put("removes", ct == null ? List.of() : Npcs.commands(ct));
                }
                default -> throw new IllegalStateException(action);
            }
            return m;
        });
    }

    private ToolResult execute(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", ACTIONS);
        int id = a.integer("id");
        Plan plan = action.equals("add") ? plan(a, ctx) : null; // checked again: the policy may have changed since the preview
        Npcs.Changed<Map<String, Object>> done = npcs.change("npc_commands " + action + " " + id, () -> {
            NPC n = Npcs.npc(id);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            switch (action) {
                case "add" -> {
                    CommandTrait.NPCCommandBuilder b = new CommandTrait.NPCCommandBuilder(plan.line(), plan.hand())
                            .player(plan.as().player).op(plan.as().op);
                    if (a.has("cooldown_seconds")) b.cooldown(Duration.ofSeconds(a.integer("cooldown_seconds")));
                    if (a.has("delay_ticks")) b.delay(Duration.ofMillis(a.integer("delay_ticks") * 50L));
                    if (a.has("permission")) b.addPerm(a.nonBlank("permission"));
                    if (a.has("cost") && a.number("cost") > 0) b.cost(a.number("cost"));
                    m.put("command_id", n.getOrAddTrait(CommandTrait.class).addCommand(b));
                }
                case "remove" -> {
                    find(n, a.integer("command_id"));
                    n.getTraitNullable(CommandTrait.class).removeCommandById(a.integer("command_id"));
                    m.put("removed", a.integer("command_id"));
                }
                case "clear" -> {
                    CommandTrait ct = n.getTraitNullable(CommandTrait.class);
                    if (ct != null) ct.clear();
                }
                default -> throw new IllegalStateException(action);
            }
            CommandTrait ct = n.getTraitNullable(CommandTrait.class);
            m.put("click_commands", ct == null ? List.of() : Npcs.commands(ct));
            return m;
        });
        Map<String, Object> out = done.value();
        out.put("backup", done.backup());
        return ToolResult.of(out);
    }

    private static Map<String, Object> find(NPC n, int commandId) {
        CommandTrait ct = n.getTraitNullable(CommandTrait.class);
        if (ct != null && ct.hasCommandId(commandId)) {
            for (Map<String, Object> c : Npcs.commands(ct)) if (Integer.valueOf(commandId).equals(c.get("command_id"))) return c;
        }
        throw ToolError.notFound("NPC " + n.getId() + " has no click command " + commandId, "npc_query get lists them");
    }

    private static String click(CommandTrait.Hand h) {
        return switch (h) {
            case RIGHT -> "right-click";
            case LEFT -> "left-click";
            case BOTH -> "click";
            case SHIFT_RIGHT -> "shift-right-click";
            case SHIFT_LEFT -> "shift-left-click";
        };
    }
}
