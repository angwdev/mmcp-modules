package net.angw.mmcp.modules.denizen;

import com.denizenscript.denizen.objects.PlayerTag;
import com.denizenscript.denizencore.DenizenCore;
import com.denizenscript.denizencore.flags.AbstractFlagTracker;
import com.denizenscript.denizencore.objects.ObjectTag;
import com.denizenscript.denizencore.objects.core.ElementTag;
import com.denizenscript.denizencore.objects.core.TimeTag;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;

/**
 * Denizen flags (player and server): denizen_query and denizen_edit, the tools of MMCP's first Denizen module. Running scripts or `ex` commands is code execution
 * and is not offered below ADMIN (command_run /ex is ADMIN). Values are stored as plain text.
 */
final class FlagTools {
    private static final Pattern FLAG_NAME = Pattern.compile("[A-Za-z0-9_.\\-]{1,100}");
    private final AddonServices s;
    private final Settings cfg;

    FlagTools(AddonServices s, Settings cfg) {
        this.s = s;
        this.cfg = cfg;
    }

    private AbstractFlagTracker tracker(Args a) {
        return tracker(a.has("player") ? s.player(a.string("player")).getUniqueId() : null);
    }

    /** The flags of {@code player}, or the server's when null. */
    private static AbstractFlagTracker tracker(UUID player) {
        if (player == null) return DenizenCore.serverFlagMap;
        PlayerTag p = new PlayerTag(player);
        AbstractFlagTracker t = p.getFlagTracker();
        if (t == null) throw ToolError.notFound("Denizen has no flag data for that player");
        return t;
    }

    private static String flagName(Args a) {
        String n = a.nonBlank("flag");
        if (!FLAG_NAME.matcher(n).matches()) throw ToolError.invalid("Flag names are letters, digits, _ . - (dots = sub-keys)");
        return n;
    }

    List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("denizen_query")
                        .title("Denizen: flags")
                        .description("Denizen flags of a player (player given) or the server (no player). Actions: list (flag names), get {flag} (value and expiry). Values are untrusted.")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "list", "get"))
                                .prop("player", Schema.string(null)).prop("flag", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("denizen_edit")
                        .title("Denizen: set flags")
                        .description("Sets or removes a Denizen flag on a player (player given) or the server: set {flag, value, expire_seconds?}, remove {flag}. Values are stored as plain text (at most 4000 characters, expiry at most ten years, by default; flags.* in the module's config.yml). Running scripts needs ADMIN (command_run).")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "set", "remove"))
                                .req("flag", Schema.string(null))
                                .prop("player", Schema.string(null))
                                .prop("value", Schema.string(null))
                                .prop("expire_seconds", Schema.integer(null).min(1)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("list", "get"));
        return ToolResult.of(s.sync(() -> {
            AbstractFlagTracker t = tracker(a);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("scope", a.has("player") ? "player " + a.string("player") : "server");
            if (action.equals("list")) {
                List<String> names = new ArrayList<>(t.listAllFlags());
                names.sort(String::compareTo);
                m.put("flags", names);
            } else {
                String f = flagName(a);
                ObjectTag v = t.getFlagValue(f);
                if (v == null) throw ToolError.notFound("No flag '" + f + "'");
                m.put("flag", f);
                m.put("value", Untrusted.wrap("denizen_flag", v.identify()));
                TimeTag exp = t.getFlagExpirationTime(f);
                if (exp != null) m.put("expires", exp.identify());
            }
            return m;
        }));
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("set", "remove"));
        if (action.equals("set")) {
            int maxValue = cfg.flagMaxValueLength();
            if (a.has("value") && a.string("value").length() > maxValue) throw ToolError.invalid("'value' is longer than " + maxValue + " characters");
            a.intIn("expire_seconds", 1, 1, cfg.flagMaxExpireSeconds());
        }
        return ToolResult.of(s.sync(() -> {
            UUID player = a.has("player") ? s.player(a.string("player")).getUniqueId() : null;
            if (player != null) ctx.requireOwner(player, "flags");
            AbstractFlagTracker t = tracker(player);
            String f = flagName(a);
            if (action.equals("remove")) {
                t.setFlag(f, null, null);
            } else {
                TimeTag exp = a.has("expire_seconds")
                        ? new TimeTag(ZonedDateTime.now().plusSeconds(a.integer("expire_seconds"))) : null;
                t.setFlag(f, new ElementTag(a.string("value"), true), exp);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            m.put("flag", f);
            m.put("scope", a.has("player") ? "player " + a.string("player") : "server");
            return m;
        }));
    }
}
