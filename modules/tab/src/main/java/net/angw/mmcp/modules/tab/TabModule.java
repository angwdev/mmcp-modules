package net.angw.mmcp.modules.tab;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import me.neznamy.tab.api.TabAPI;
import me.neznamy.tab.api.TabPlayer;
import me.neznamy.tab.api.nametag.NameTagManager;
import me.neznamy.tab.api.tablist.HeaderFooterManager;
import me.neznamy.tab.api.tablist.TabListFormatManager;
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
import org.bukkit.entity.Player;

/**
 * TAB API. Each manager is null unless its feature is enabled in TAB's config; a player is null
 * until TAB has loaded them. API changes are temporary (lost on reload, restart or reconnect) —
 * persistent changes go through TAB's own commands.
 */
public final class TabModule implements Addon {
    private static final String HEADER_FOOTER = "Max 1000 characters unless the server set another limit";
    private static final String NAME_PART = "Max 256 characters unless the server set another limit";
    private AddonServices s;


    @Override
    public String id() {
        return "tab";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("TAB");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        TabAPI.getInstance().getOnlinePlayers();
    }

    private TabPlayer player(String name) {
        Player p = s.onlinePlayer(name);
        TabPlayer tp = TabAPI.getInstance().getPlayer(p.getUniqueId());
        if (tp == null || !tp.isLoaded()) throw new ToolError(ErrorCode.BUSY, "TAB has not finished loading " + p.getName() + "; retry shortly.");
        return tp;
    }

    /** The player an edit is for; an in-game task may only restyle the player who asked. */
    private TabPlayer own(CallContext ctx, Args a) {
        TabPlayer tp = player(a.string("player"));
        ctx.requireOwner(tp.getUniqueId(), "tab and name tag formatting");
        return tp;
    }

    private static <T> T need(T manager, String feature) {
        if (manager == null) {
            throw new ToolError(ErrorCode.UNSUPPORTED, "TAB's " + feature + " feature is disabled in its config.",
                    "Enable it in plugins/TAB/config.yml (" + feature + ".enabled) and /tab reload.");
        }
        return manager;
    }

    @Override
    public Map<String, Object> status() {
        TabAPI t = TabAPI.getInstance();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("header_footer", t.getHeaderFooterManager() != null);
        m.put("tablist_formatting", t.getTabListFormatManager() != null);
        m.put("nametags", t.getNameTagManager() != null);
        m.put("scoreboard", t.getScoreboardManager() != null);
        m.put("bossbar", t.getBossBarManager() != null);
        m.put("persistence", "API changes are temporary; use `tab player ...` commands to persist");
        return m;
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("tab_query")
                        .title("TAB: player formatting")
                        .description("Which TAB features are enabled, and for a player {player}: tab-list prefix/name/suffix and name-tag prefix/suffix (custom overrides and the configured originals).")
                        .schema(Schema.object().prop("player", Schema.string("Online player")))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("tab_edit")
                        .title("TAB: temporary formatting")
                        .description("""
                                Temporary changes (lost on TAB reload, restart or reconnect; use command_run `tab player <name> ...` \
                                to persist). Actions: header_footer {player? (all if omitted; in-game tasks below ADMIN: own only), header, footer}; tab_name {player, \
                                prefix?, name?, suffix?}; nametag {player, prefix?, suffix?}; hide_nametag / show_nametag {player}; \
                                reset {player} (clear overrides). Text uses TAB's formatting (& colors, %placeholders%).""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "header_footer", "tab_name", "nametag", "hide_nametag", "show_nametag", "reset"))
                                .prop("player", Schema.string(null))
                                .prop("header", Schema.string(HEADER_FOOTER)).prop("footer", Schema.string(HEADER_FOOTER))
                                .prop("prefix", Schema.string(NAME_PART)).prop("name", Schema.string(NAME_PART))
                                .prop("suffix", Schema.string(NAME_PART)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        return ToolResult.of(s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>(status());
            if (a.has("player")) {
                TabAPI t = TabAPI.getInstance();
                TabPlayer tp = player(a.string("player"));
                Map<String, Object> p = new LinkedHashMap<>();
                TabListFormatManager tf = t.getTabListFormatManager();
                if (tf != null) {
                    p.put("tab_prefix", Untrusted.wrap("tab", String.valueOf(tf.getOriginalRawPrefix(tp))));
                    p.put("tab_name", Untrusted.wrap("tab", String.valueOf(tf.getOriginalRawName(tp))));
                    p.put("tab_suffix", Untrusted.wrap("tab", String.valueOf(tf.getOriginalRawSuffix(tp))));
                    if (tf.getCustomPrefix(tp) != null || tf.getCustomName(tp) != null || tf.getCustomSuffix(tp) != null) p.put("tab_overridden", true);
                }
                NameTagManager nt = t.getNameTagManager();
                if (nt != null) {
                    p.put("nametag_prefix", Untrusted.wrap("tab", String.valueOf(nt.getOriginalRawPrefix(tp))));
                    p.put("nametag_suffix", Untrusted.wrap("tab", String.valueOf(nt.getOriginalRawSuffix(tp))));
                    p.put("nametag_hidden", nt.hasHiddenNameTag(tp));
                }
                m.put("player", p);
            }
            return m;
        }));
    }

    /** Text arguments within the configured lengths (read per call, so /mmcp reload applies). */
    private void checkLengths(Args a) {
        int hf = s.config().getInt("limits.max-header-footer-length", 1000, 1, 10_000);
        int part = s.config().getInt("limits.max-name-part-length", 256, 1, 10_000);
        for (String k : List.of("header", "footer")) {
            if (a.has(k) && a.string(k).length() > hf) throw ToolError.invalid("'" + k + "' is longer than " + hf + " characters");
        }
        for (String k : List.of("prefix", "name", "suffix")) {
            if (a.has(k) && a.string(k).length() > part) throw ToolError.invalid("'" + k + "' is longer than " + part + " characters");
        }
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("header_footer", "tab_name", "nametag", "hide_nametag", "show_nametag", "reset"));
        checkLengths(a);
        return ToolResult.of(s.sync(() -> {
            TabAPI t = TabAPI.getInstance();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            switch (action) {
                case "header_footer" -> {
                    HeaderFooterManager hf = need(t.getHeaderFooterManager(), "header-footer");
                    String h = a.optString("header", null), f = a.optString("footer", null);
                    int n = 0;
                    if (a.has("player")) {
                        hf.setHeaderAndFooter(own(ctx, a), h, f);
                        n = 1;
                    } else {
                        // Everyone's header: the owner rule applies (an in-game task below ADMIN may only change its own).
                        ctx.requireOwner(null, "tab header and footer (pass player to change your own)");
                        for (TabPlayer tp : t.getOnlinePlayers()) {
                            hf.setHeaderAndFooter(tp, h, f);
                            n++;
                        }
                    }
                    m.put("players", n);
                }
                case "tab_name" -> {
                    TabListFormatManager tf = need(t.getTabListFormatManager(), "tablist-name-formatting");
                    TabPlayer tp = own(ctx, a);
                    if (a.has("prefix")) tf.setPrefix(tp, a.string("prefix"));
                    if (a.has("name")) tf.setName(tp, a.string("name"));
                    if (a.has("suffix")) tf.setSuffix(tp, a.string("suffix"));
                }
                case "nametag" -> {
                    NameTagManager nt = need(t.getNameTagManager(), "scoreboard-teams");
                    TabPlayer tp = own(ctx, a);
                    if (a.has("prefix")) nt.setPrefix(tp, a.string("prefix"));
                    if (a.has("suffix")) nt.setSuffix(tp, a.string("suffix"));
                }
                case "hide_nametag" -> need(t.getNameTagManager(), "scoreboard-teams").hideNameTag(own(ctx, a));
                case "show_nametag" -> need(t.getNameTagManager(), "scoreboard-teams").showNameTag(own(ctx, a));
                case "reset" -> {
                    TabPlayer tp = own(ctx, a);
                    TabListFormatManager tf = t.getTabListFormatManager();
                    if (tf != null) {
                        tf.setPrefix(tp, null);
                        tf.setName(tp, null);
                        tf.setSuffix(tp, null);
                    }
                    NameTagManager nt = t.getNameTagManager();
                    if (nt != null) {
                        nt.setPrefix(tp, null);
                        nt.setSuffix(tp, null);
                        nt.showNameTag(tp);
                    }
                    HeaderFooterManager hf = t.getHeaderFooterManager();
                    if (hf != null) hf.setHeaderAndFooter(tp, null, null);
                }
                default -> throw new IllegalStateException();
            }
            m.put("persistent", false);
            return m;
        }));
    }
}
