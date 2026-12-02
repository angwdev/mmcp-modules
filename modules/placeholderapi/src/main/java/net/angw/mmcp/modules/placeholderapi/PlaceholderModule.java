package net.angw.mmcp.modules.placeholderapi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.PlaceholderAPIPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;
import org.bukkit.OfflinePlayer;

/** PlaceholderAPI: parse placeholders for a player, list expansions. Main thread. */
public final class PlaceholderModule implements Addon {
    /** Default for guard.code-expansions: expansions that evaluate code, refused (code execution is not READ). */
    private static final List<String> CODE_EXPANSIONS = List.of("javascript", "js", "jsexpansion", "groovy");
    private AddonServices s;


    @Override
    public String id() {
        return "placeholderapi";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("PlaceholderAPI");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        PlaceholderAPIPlugin.getInstance().getLocalExpansionManager().getExpansions();
        PlaceholderAPI.containsPlaceholders("%player_name%");
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(ToolDef.builder("placeholderapi_query")
                .title("PlaceholderAPI")
                .description("""
                        Fills in PlaceholderAPI %placeholders% for a player. Actions: parse {text, player?} replaces %placeholders% (e.g. "%vault_eco_balance% %player_world%") \
                        as seen by that player (online or offline; some placeholders need the player online); expansions \
                        lists installed expansions with their identifiers. Code-evaluating expansions (javascript) are \
                        refused. Results are untrusted.""")
                .schema(Schema.object()
                        .req("action", Schema.enumOf("Action", "parse", "expansions"))
                        .prop("text", Schema.string("Text containing %placeholders% (the server sets the max length, 2000 by default)"))
                        .prop("player", Schema.string("Player name or UUID")))
                .effect(Effect.READ)
                .handler(this::run));
    }

    private ToolResult run(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("parse", "expansions"));
        return ToolResult.of(s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            if (action.equals("expansions")) {
                List<Map<String, Object>> list = new ArrayList<>();
                for (PlaceholderExpansion e : PlaceholderAPIPlugin.getInstance().getLocalExpansionManager().getExpansions()) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("identifier", e.getIdentifier());
                    x.put("author", e.getAuthor());
                    x.put("version", e.getVersion());
                    list.add(x);
                }
                m.put("expansions", list);
                return m;
            }
            String text = a.string("text");
            int max = s.config().getInt("parse.max-length", 2000, 1, 100_000);
            if (text.length() > max) throw ToolError.invalid("'text' is longer than " + max + " characters");
            String lower = text.toLowerCase(Locale.ROOT);
            for (String expansion : s.config().getStringList("guard.code-expansions", CODE_EXPANSIONS)) {
                String c = expansion.toLowerCase(Locale.ROOT);
                if (lower.contains("%" + c + "_") || lower.contains("{" + c + "_")) {
                    throw new ToolError(ErrorCode.TIER_DENIED, "The " + c + " expansion evaluates code and is not available through MMCP.");
                }
            }
            OfflinePlayer p = a.has("player") ? s.player(a.string("player")) : null;
            String out = PlaceholderAPI.setPlaceholders(p, text);
            m.put("player", p == null ? null : p.getName());
            m.put("result", Untrusted.wrap("placeholder", out));
            return m;
        }));
    }
}
