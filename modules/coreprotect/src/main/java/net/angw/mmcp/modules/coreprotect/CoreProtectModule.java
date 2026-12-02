package net.angw.mmcp.modules.coreprotect;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Values;
import net.angw.mmcp.api.BlockLogger;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;
import net.coreprotect.CoreProtect;
import net.coreprotect.CoreProtectAPI;
import net.coreprotect.api.BlockAction;
import net.coreprotect.api.ContainerAction;
import net.coreprotect.api.ItemAction;
import net.coreprotect.api.LookupOptions;
import net.coreprotect.api.SessionAction;
import net.coreprotect.api.result.BlockResult;
import net.coreprotect.api.result.ContainerResult;
import net.coreprotect.api.result.ItemResult;
import net.coreprotect.api.result.MessageResult;
import net.coreprotect.api.result.SessionResult;
import net.coreprotect.api.result.SignResult;
import net.coreprotect.api.result.UsernameResult;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;

/**
 * CoreProtect API v13: typed lookups (off the main thread), rollback/restore (legacy signature,
 * off-main, two-step), and MMCP's {@link Hooks.BlockLogger} for changes that fire no event.
 */
public final class CoreProtectModule implements Addon, BlockLogger {
    private static final List<String> QUERY = List.of("block", "container", "item", "chat", "command", "sign", "session", "username");
    private static final int MAX_TIME = 30 * 24 * 3600;
    private static final int MAX_RADIUS = 100;
    /** Upper bound of every configurable time (10 years, in seconds). */
    private static final int TIME_CAP = 10 * 365 * 24 * 3600;

    private AddonServices s;
    private volatile CoreProtectAPI api;


    @Override
    public String id() {
        return "coreprotect";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("CoreProtect");
    }

    @Override
    public void probe() {
        var p = Bukkit.getPluginManager().getPlugin("CoreProtect");
        if (!(p instanceof CoreProtect cp)) throw new IllegalStateException("CoreProtect plugin missing");
        CoreProtectAPI a = cp.getAPI();
        if (!a.isEnabled()) throw new IllegalStateException("CoreProtect API is disabled in its config");
        if (a.APIVersion() < 13) throw new IllegalStateException("CoreProtect API v13+ required, found v" + a.APIVersion());
        LookupOptions.builder().time(60).limit(0, 1).build();
        api = a;
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
        s.blockLogger(this);
    }

    @Override
    public void disable() {
        api = null;
    }

    @Override
    public Map<String, Object> status() {
        CoreProtectAPI a = api;
        return Map.of("api_version", a == null ? 0 : a.APIVersion(), "block_logger", "active");
    }

    private CoreProtectAPI api() {
        CoreProtectAPI a = api;
        if (a == null || !a.isEnabled()) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "CoreProtect is not available");
        return a;
    }

    // ------------------------------------------------------------------ BlockLogger (main thread)

    @Override
    public void logRemoval(String user, BlockState before) {
        if (!before.getType().isAir()) api().logRemoval(user, before);
    }

    @Override
    public void logPlacement(String user, BlockState after) {
        if (!after.getType().isAir()) api().logPlacement(user, after);
    }

    @Override
    public void logContainerTransaction(String user, Location at) {
        api().logContainerTransaction(user, at);
    }

    @Override
    public void logInteraction(String user, Location at) {
        api().logInteraction(user, at);
    }

    // ------------------------------------------------------------------ tools

    private static Schema.ObjectSchema filters(Schema.ObjectSchema o) {
        return o.prop("world", Values.worldArg())
                .prop("x", Schema.integer(null)).prop("y", Schema.integer(null)).prop("z", Schema.integer(null))
                .prop("radius", Schema.integer("Blocks around x/y/z (0 = that exact block; the server sets the max, 100 by default)").min(0))
                .prop("users", Schema.array(Schema.string(null), "Only these users (#tnt, #fire, #mmcp... are non-player actors)"))
                .prop("exclude_users", Schema.array(Schema.string(null), null))
                .prop("blocks", Schema.array(Schema.string(null), "Only these block/item types"))
                .prop("exclude_blocks", Schema.array(Schema.string(null), null));
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("coreprotect_query")
                        .title("CoreProtect: lookup")
                        .description("""
                                Who broke, placed or took blocks and items, and when (CoreProtect logs). Actions (all filter by time_seconds back from now, default 1 day):
                                - block {x,y,z, radius?, users?, blocks?, block_actions? [break, place, interaction]}: block history
                                - container {x,y,z, radius?, users?}: items added/removed from containers
                                - item {users?, item_actions? [drop, pickup, throw, ...]}: item movements
                                - chat / command {users?, text_starts?}: messages (untrusted)
                                - sign {x,y,z, radius?}: sign edits (untrusted)
                                - session {users}: logins/logouts (no IPs)
                                - username {users}: name history for a player
                                Paged with limit/page; newest first. Non-player actors start with '#' (e.g. #mmcp = MMCP's own edits).""")
                        .schema(filters(Schema.object()
                                .req("action", Schema.enumOf("Lookup type", QUERY))
                                .prop("time_seconds", Schema.integer("How far back (the server sets the default and max: 86400 and 30 days unless changed)").min(1))
                                .prop("block_actions", Schema.array(Schema.enumOf(null, "break", "place", "interaction"), null))
                                .prop("item_actions", Schema.array(Schema.string(null), null))
                                .prop("text_starts", Schema.array(Schema.string(null), "chat/command: text prefixes (≥3 chars)"))
                                .prop("limit", Schema.integer("Rows per page (the server sets the default and max: 50 and 500 unless changed)").min(1))
                                .prop("page", Schema.integer("Page, 1-based").min(1))))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("coreprotect_rollback")
                        .title("CoreProtect: rollback / restore")
                        .description("""
                                Rolls back (or restores) logged changes in a radius around x/y/z within time_seconds, optionally \
                                only for certain users or block types. DESTRUCTIVE, two-step: the first call previews how many \
                                logged block changes match and by whom; the second (with confirm_token) runs it. Radius is \
                                required (the server sets the max, 100 by default) — never server-wide.""")
                        .schema(s.withConfirm(filters(Schema.object()
                                .req("mode", Schema.enumOf("rollback undoes changes; restore re-applies rolled-back ones", "rollback", "restore"))
                                .req("time_seconds", Schema.integer(null).min(1)))
                                .required("x", "y", "z", "radius")))
                        .effect(Effect.DESTRUCTIVE)
                        .longRunning()
                        .handler(s.twoStep("coreprotect_rollback", this::rollbackPreview, this::rollback)));
    }

    // Settings are read on every call, so /mmcp reload applies them.

    private int maxTime() {
        return s.config().getInt("limits.max-time-seconds", MAX_TIME, 60, TIME_CAP);
    }

    private int maxRadius() {
        return s.config().getInt("limits.max-radius", MAX_RADIUS, 1, 10_000);
    }

    private long lookupTimeoutMs() {
        return s.config().getLong("lookup.timeout-ms", 30_000, 1_000, 600_000);
    }

    private LookupOptions.Builder options(Args a, boolean needLocation) throws Exception {
        LookupOptions.Builder b = LookupOptions.builder();
        int maxTime = maxTime();
        b.time(a.intIn("time_seconds", Math.min(s.config().getInt("lookup.default-time-seconds", 86400, 1, TIME_CAP), maxTime), 1, maxTime));
        if (a.has("x")) {
            Location loc = s.sync(() -> {
                World w = s.world(a.optString("world", null));
                return new Location(w, a.integer("x"), a.integer("y"), a.integer("z"));
            });
            int r = a.intIn("radius", 0, 0, maxRadius());
            if (r > 0) b.radius(loc, r);
            else b.location(loc);
        } else if (needLocation) {
            throw ToolError.invalid("This lookup needs x, y, z (and optionally radius)");
        }
        List<String> users = a.stringList("users");
        if (!users.isEmpty()) b.users(users);
        List<String> ex = a.stringList("exclude_users");
        if (!ex.isEmpty()) b.excludeUsers(ex);
        if (a.has("blocks")) b.includeMaterials(materials(a.stringList("blocks")));
        if (a.has("exclude_blocks")) b.excludeMaterials(materials(a.stringList("exclude_blocks")));
        int maxPage = s.config().getInt("lookup.max-page-size", 500, 1, 10_000);
        int limit = a.intIn("limit", Math.min(s.config().getInt("lookup.default-page-size", 50, 1, 10_000), maxPage), 1, maxPage);
        int page = Math.max(1, a.optInt("page", 1));
        b.limit((page - 1) * limit, limit);
        return b;
    }

    private static List<Material> materials(List<String> ids) {
        List<Material> out = new ArrayList<>();
        for (String id : ids) {
            Material m = Material.matchMaterial(id);
            if (m == null) throw ToolError.invalid("Unknown block/item '" + id + "'");
            out.add(m);
        }
        return out;
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", QUERY);
        CoreProtectAPI co = api();
        LookupOptions.Builder b = options(a, action.equals("block") || action.equals("container") || action.equals("sign"));
        List<Map<String, Object>> rows = new ArrayList<>();
        Object result = s.async(() -> switch (action) {
            case "block" -> {
                List<BlockAction> acts = new ArrayList<>();
                for (Object x : a.list("block_actions")) {
                    try {
                        acts.add(BlockAction.valueOf(String.valueOf(x).trim().toUpperCase(Locale.ROOT)));
                    } catch (IllegalArgumentException e) {
                        throw ToolError.invalid("'block_actions' entries must be one of [break, place, interaction] (got '" + x + "')");
                    }
                }
                if (!acts.isEmpty()) b.blockActions(acts);
                yield co.blockLookup(b.build());
            }
            case "container" -> {
                b.containerActions(List.of(ContainerAction.ADD, ContainerAction.REMOVE));
                yield co.containerLookup(b.build());
            }
            case "item" -> {
                List<ItemAction> acts = new ArrayList<>();
                for (String x : a.stringList("item_actions")) {
                    try {
                        acts.add(ItemAction.valueOf(x.toUpperCase(Locale.ROOT)));
                    } catch (IllegalArgumentException e) {
                        throw ToolError.invalid("Unknown item action '" + x + "'");
                    }
                }
                if (!acts.isEmpty()) b.itemActions(acts);
                yield co.itemLookup(b.build());
            }
            case "chat", "command" -> {
                List<String> starts = a.stringList("text_starts");
                for (String t : starts) if (t.length() < 3) throw ToolError.invalid("text_starts entries need at least 3 characters");
                if (!starts.isEmpty()) b.textStartsWithAny(starts);
                yield action.equals("chat") ? co.chatLookup(b.build()) : co.commandLookup(b.build());
            }
            case "sign" -> co.signLookup(b.build());
            case "session" -> {
                if (a.stringList("users").isEmpty()) throw ToolError.invalid("session needs users");
                b.sessionActions(List.of(SessionAction.LOGIN, SessionAction.LOGOUT));
                yield co.sessionLookup(b.build());
            }
            case "username" -> {
                if (a.stringList("users").isEmpty()) throw ToolError.invalid("username needs users");
                yield co.usernameLookup(b.build());
            }
            default -> throw new IllegalStateException();
        }, lookupTimeoutMs());
        if (result == null) {
            throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "CoreProtect could not run the lookup (API disabled or busy).");
        }
        for (Object r : (List<?>) result) rows.add(render(r));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", action);
        m.put("page", Math.max(1, a.optInt("page", 1)));
        m.put("rows", rows);
        if (rows.isEmpty()) m.put("note", "No matches (CoreProtect does not distinguish 'nothing logged' from 'nothing matched').");
        return ToolResult.of(m);
    }

    private static Map<String, Object> render(Object r) {
        Map<String, Object> m = new LinkedHashMap<>();
        switch (r) {
            case BlockResult b -> {
                common(m, b.getTimestamp(), b.getPlayer(), b.getActionString());
                m.put("block", b.getType() == null ? null : b.getType().getKey().toString());
                at(m, b.worldName(), b.getX(), b.getY(), b.getZ());
                if (b.isRolledBack()) m.put("rolled_back", true);
            }
            case ContainerResult c -> {
                common(m, c.getTimestamp(), c.getPlayer(), c.getActionString());
                m.put("item", c.getType() == null ? null : c.getType().getKey().toString());
                m.put("amount", c.getAmount());
                at(m, c.worldName(), c.getX(), c.getY(), c.getZ());
            }
            case ItemResult i -> {
                common(m, i.getTimestamp(), i.getPlayer(), i.getActionString());
                m.put("item", i.getType() == null ? null : i.getType().getKey().toString());
                m.put("amount", i.getAmount());
                at(m, i.worldName(), i.getX(), i.getY(), i.getZ());
            }
            case MessageResult msg -> {
                common(m, msg.getTimestamp(), msg.getPlayer(), null);
                m.put("message", Untrusted.wrap("coreprotect_message", msg.getMessage()));
                at(m, msg.worldName(), msg.getX(), msg.getY(), msg.getZ());
            }
            case SignResult sg -> {
                common(m, sg.getTimestamp(), sg.getPlayer(), sg.getActionString());
                m.put("lines", Untrusted.wrap("sign", String.join("\n", sg.getLines())));
                at(m, sg.worldName(), sg.getX(), sg.getY(), sg.getZ());
            }
            case SessionResult se -> {
                common(m, se.getTimestamp(), se.getPlayer(), se.getActionString());
                at(m, se.worldName(), se.getX(), se.getY(), se.getZ());
            }
            case UsernameResult u -> {
                m.put("time", Instant.ofEpochMilli(u.getTimestamp()).toString());
                m.put("uuid", u.getUuid());
                m.put("username", u.getUsername());
            }
            default -> m.put("raw", String.valueOf(r));
        }
        return m;
    }

    private static void common(Map<String, Object> m, long ts, String player, String action) {
        m.put("time", Instant.ofEpochMilli(ts).toString());
        m.put("user", player);
        if (action != null) m.put("action", action);
    }

    private static void at(Map<String, Object> m, String world, int x, int y, int z) {
        m.put("at", Map.of("world", String.valueOf(world), "x", x, "y", y, "z", z));
    }

    // ------------------------------------------------------------------ rollback

    private Map<String, Object> rollbackPreview(Args a, CallContext ctx) throws Exception {
        CoreProtectAPI co = api();
        LookupOptions.Builder b = options(a, true);
        int previewRows = s.config().getInt("rollback.preview-rows", 5000, 100, 1_000_000);
        b.limit(0, previewRows);
        b.blockActions(List.of(BlockAction.BREAK, BlockAction.PLACE));
        List<BlockResult> rows = s.async(() -> co.blockLookup(b.build()), lookupTimeoutMs());
        if (rows == null) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "CoreProtect could not run the preview lookup.");
        Map<String, Integer> byUser = new LinkedHashMap<>();
        int pending = 0;
        boolean restore = a.string("mode").equals("restore");
        for (BlockResult r : rows) {
            if (r.isRolledBack() != restore) continue;
            pending++;
            byUser.merge(r.getPlayer(), 1, Integer::sum);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mode", a.string("mode"));
        m.put("center", Map.of("x", a.integer("x"), "y", a.integer("y"), "z", a.integer("z")));
        m.put("radius", a.integer("radius"));
        m.put("time_seconds", a.integer("time_seconds"));
        m.put("block_changes_affected", pending + (rows.size() >= previewRows ? "+" : ""));
        m.put("by_user", byUser);
        return m;
    }

    private ToolResult rollback(Args a, CallContext ctx) throws Exception {
        CoreProtectAPI co = api();
        boolean restore = a.string("mode").equals("restore");
        int time = a.intIn("time_seconds", 3600, 1, maxTime());
        int radius = a.intIn("radius", 10, 1, maxRadius());
        Location loc = s.sync(() -> new Location(s.world(a.optString("world", null)), a.integer("x"), a.integer("y"), a.integer("z")));
        List<String> users = a.stringList("users");
        List<String> ex = a.stringList("exclude_users");
        List<Object> blocks = new ArrayList<>(materials(a.stringList("blocks")));
        List<Object> exBlocks = new ArrayList<>(materials(a.stringList("exclude_blocks")));
        // Must run off the main thread (returns empty on it).
        List<String[]> res = s.async(() -> restore
                ? co.performRestore(time, users.isEmpty() ? null : users, ex.isEmpty() ? null : ex,
                        blocks.isEmpty() ? null : blocks, exBlocks.isEmpty() ? null : exBlocks, null, radius, loc)
                : co.performRollback(time, users.isEmpty() ? null : users, ex.isEmpty() ? null : ex,
                        blocks.isEmpty() ? null : blocks, exBlocks.isEmpty() ? null : exBlocks, null, radius, loc),
                s.config().getLong("rollback.timeout-ms", 120_000, 1_000, 3_600_000));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mode", restore ? "restore" : "rollback");
        m.put("changes", res == null ? 0 : res.size());
        return ToolResult.of(m);
    }
}
