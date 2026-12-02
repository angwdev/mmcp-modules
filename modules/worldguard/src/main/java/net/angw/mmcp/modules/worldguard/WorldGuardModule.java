package net.angw.mmcp.modules.worldguard;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.math.Vector3;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.FlagContext;
import com.sk89q.worldguard.protection.flags.InvalidFlagFormat;
import com.sk89q.worldguard.protection.flags.LocationFlag;
import com.sk89q.worldguard.protection.flags.RegionGroup;
import com.sk89q.worldguard.protection.flags.RegionGroupFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.RemovalStrategy;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionContainer;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Protection;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Values;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * worldguard_query / worldguard_edit / worldguard_remove / worldguard_restore, and MMCP's protection check for agent
 * bodies. Every edit and remove backs the region up first ({@link Snapshots}); worldguard_restore puts it back.
 */
public final class WorldGuardModule implements Addon, Protection {
    private static final List<String> EDIT = List.of("create", "redefine", "add_owner", "remove_owner", "add_member",
            "remove_member", "set_flag", "set_priority", "set_parent");
    private static final List<String> GROUPS = List.of("members", "owners", "nonmembers", "nonowners", "all", "none");

    private AddonServices s;
    private Settings cfg;
    private Queries queries;
    private Snapshots snapshots;

    @Override
    public String id() {
        return "worldguard";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("WorldGuard");
    }

    @Override
    public void probe() {
        RegionContainer c = WorldGuard.getInstance().getPlatform().getRegionContainer();
        c.createQuery();
        WorldGuard.getInstance().getFlagRegistry().get("build");
        WorldGuardPlugin.inst();
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
        this.cfg = new Settings(s.config());
        this.queries = new Queries(s, cfg);
        this.snapshots = new Snapshots(s);
        s.protection(this);
    }

    @Override
    public void disable() {
    }

    // ------------------------------------------------------------------ ProtectionCheck

    @Override
    public Protection.Verdict check(Player actor, Location at, Protection.Action action) {
        RegionQuery q = Wg.query();
        LocalPlayer lp = WorldGuardPlugin.inst().wrapPlayer(actor);
        var loc = BukkitAdapter.adapt(at);
        var self = BukkitAdapter.adapt(actor.getLocation());
        // Deliberately ignores the bypass WorldGuard gives NPC-metadata players (regions.fake-player-build-override,
        // spike S4): the same tests as worldguard_query action=can, which is how WorldGuard tests a real player.
        String check = switch (action) {
            case BREAK -> "break";
            case PLACE -> "place";
            case USE -> "use";
            case CONTAINER -> "container";
            case ATTACK_PLAYER -> "pvp";
            case ATTACK_ENTITY -> "animals";
            case ATTACK_HOSTILE -> null; // WorldGuard lets anyone fight monsters
            case BUILD_ENTITY -> "build";
            case DESTROY_VEHICLE -> "vehicle";
            case INTERACT_ENTITY -> "entity";
        };
        if (check == null || Checks.test(q, loc, self, lp, Checks.named(check))) return Protection.Verdict.ALLOW;
        List<String> ids = new ArrayList<>();
        for (ProtectedRegion r : q.getApplicableRegions(loc)) ids.add(r.getId());
        if (action == Protection.Action.ATTACK_PLAYER) {
            for (ProtectedRegion r : q.getApplicableRegions(self)) {
                if (!ids.contains(r.getId())) ids.add(r.getId());
            }
        }
        return new Protection.Verdict(false, "WorldGuard", ids);
    }

    // ------------------------------------------------------------------ tools

    @Override
    public List<ToolDef> tools() {
        Schema pos = Schema.blockPos(null);
        return List.of(
                ToolDef.builder("worldguard_query")
                        .title("WorldGuard: query regions")
                        .description("""
                                Reads WorldGuard protected regions: which apply at a spot, flags, owners. Actions:
                                - list {prefix?, player?, x?,y?,z?, radius?, limit?}: ids, priority, bounds. player: only regions they own or are a member of; x,y,z: regions within radius, nearest first
                                - get {region}: shape, priority, parent chain, children, owners, members, flags
                                - at {x,y,z | player}: regions at the block (highest priority first, the player's role) and the flags in effect there
                                - can {x,y,z | player, check?}: whether player (or the agent body; omitted: a non-member) may build/break/place/use/container/pvp/animals/entity/vehicle/entry/exit there; each "no" names the deciding flag and region (via flag | not_member)
                                - test {flag, x,y,z | player}: effective value of any flag there and which regions set it
                                - flags {prefix?}: flag names by value type, with the value syntax
                                - backups {region?}: backups taken before edits (for worldguard_restore)
                                world? defaults to the player's world, else the main world. Text flag values are untrusted.""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("What to read", Queries.ACTIONS))
                                .prop("world", Values.worldArg())
                                .prop("region", Schema.string("Region id"))
                                .prop("prefix", Schema.string("list/flags: only names starting with this"))
                                .prop("player", Schema.string("Player name or UUID; online players and NPCs such as the agent body"))
                                .prop("x", Schema.integer(null)).prop("y", Schema.integer(null)).prop("z", Schema.integer(null))
                                .prop("radius", Schema.integer("list near x,y,z: blocks (default 64, at most 1024 unless changed)").min(1))
                                .prop("check", Schema.enumOf("can: just this check", Queries.CHECKS))
                                .prop("flag", Schema.string("Flag name, e.g. build, pvp, entry, greeting"))
                                .prop("limit", Schema.integer("list: max regions (default 100, at most 1000 unless changed)").min(1)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("worldguard_edit")
                        .title("WorldGuard: edit regions")
                        .description("""
                                Creates and edits WorldGuard regions, flags and members (saved immediately). Actions:
                                - create {region, shape, priority?, parent?, player?, group?}: player/group become owners
                                - redefine {region, shape}: new bounds, keeping owners/members/flags/priority/parent
                                shape: min+max corners (cuboid) | center+radius (cuboid) | points [{x,z},..] (polygon); y_min/y_max or full_height:true set the height (polygon default: full height)
                                - add_owner / remove_owner / add_member / remove_member {region, player? group?}: comma-separated names (seen before; online NPCs such as the agent body too) or UUIDs; group = permission group
                                - set_flag {region, flag, value?, applies_to?} or {region, flags: {name: value|null}}: /rg flag syntax ("deny", "Welcome!", "x,y,z" for teleport); no value clears; applies_to: members|owners|nonmembers|nonowners|all
                                - set_priority {region, priority}; set_parent {region, parent?} (omit parent to clear)
                                Each change is backed up first (result: backup; worldguard_restore undoes it). Flags that run commands (and others the server lists) are refused (ADMIN).""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Change to make", EDIT))
                                .req("region", Schema.string("Region id"))
                                .prop("world", Values.worldArg())
                                .prop("min", pos).prop("max", pos)
                                .prop("center", pos)
                                .prop("radius", Schema.integer("With center: blocks each way (at most 1024 unless changed)").min(0))
                                .prop("points", Schema.array(Schema.object().req("x", Schema.integer(null)).req("z", Schema.integer(null)).asSchema(),
                                        "Polygon corners in order").minItems(3))
                                .prop("y_min", Schema.integer(null)).prop("y_max", Schema.integer(null))
                                .prop("full_height", Schema.bool("From the world's bottom to its top"))
                                .prop("priority", Schema.integer(null))
                                .prop("player", Schema.string("Player name(s) or UUID(s), comma-separated"))
                                .prop("group", Schema.string("Permission group name(s), comma-separated"))
                                .prop("flag", Schema.string("Flag name"))
                                .prop("value", Schema.string("Flag value; omit to clear"))
                                .prop("flags", Schema.anyObject("Several flags at once: {name: value, name2: null (clears)}"))
                                .prop("applies_to", Schema.enumOf("Who the flag applies to (its region group)", GROUPS))
                                .prop("parent", Schema.string("Parent region id")))
                        .effect(Effect.WRITE)
                        .handler(this::edit),
                ToolDef.builder("worldguard_remove")
                        .title("WorldGuard: remove region")
                        .description("Removes a region (children keep existing, their parent is unset). Backed up first; "
                                + "worldguard_restore {backup} brings it back. Two-step: preview, then confirm.")
                        .schema(s.withConfirm(Schema.object()
                                .req("region", Schema.string("Region id"))
                                .prop("world", Values.worldArg())))
                        .effect(Effect.DESTRUCTIVE)
                        .handler(s.twoStep("worldguard_remove", this::removePreview, this::remove)),
                ToolDef.builder("worldguard_restore")
                        .title("WorldGuard: restore region from backup")
                        .description("""
                                Restores a WorldGuard region from a backup (undoes an edit or a remove). worldguard_query \
                                action=backups lists them; every edit returns its backup id. Same bounds, priority, parent, \
                                owners, members and flags; children it had get it back as parent. If the region did not exist \
                                then, restoring removes it (undoes a create). The current state is backed up first. Two-step: \
                                preview, then confirm_token.""")
                        .schema(s.withConfirm(Schema.object().req("backup", Schema.string("Backup id").maxLength(64))))
                        .effect(Effect.DESTRUCTIVE)
                        .handler(s.twoStep("worldguard_restore", this::restorePreview, this::restore)));
    }

    // ------------------------------------------------------------------ query

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", Queries.ACTIONS);
        if (action.equals("backups")) return ToolResult.of(queries.backups(a));
        return ToolResult.of(s.sync(() -> queries.run(action, a)));
    }

    // ------------------------------------------------------------------ edit

    /** A validated change: what to back up, and the change itself (run on the server thread after the backup). */
    private record Plan(RegionManager rm, String world, Snapshots.Snap snap, Callable<Map<String, Object>> apply) {
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", EDIT);
        String id = a.nonBlank("region").toLowerCase(Locale.ROOT);
        Plan p = s.sync(() -> plan(a, action, id));
        String backup = p.snap() == null ? null
                : snapshots.save("worldguard_edit " + action + " " + p.world() + "/" + id, p.snap());
        Map<String, Object> out = s.sync(p.apply());
        save(p.rm());
        if (backup != null) out.put("backup", backup);
        return ToolResult.of(out);
    }

    /** Main thread: checks everything and parses every value, changing nothing yet. */
    private Plan plan(Args a, String action, String id) {
        World w = s.world(a.optString("world", null));
        RegionManager rm = Wg.manager(w);
        Snapshots.Snap snap = cfg.backupEdits() ? Snapshots.take(w.getName(), rm, id) : null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", w.getName());
        m.put("action", action);
        m.put("region", id);
        Callable<Map<String, Object>> apply = switch (action) {
            case "create" -> {
                if (!ProtectedRegion.isValidId(id) || id.equals("__global__")) throw ToolError.invalid("Invalid region id '" + id + "'");
                if (rm.hasRegion(id)) throw new ToolError(ErrorCode.INVALID_ARGUMENT, "Region '" + id + "' already exists", "redefine changes its bounds.");
                ProtectedRegion r = shape(a, id, w);
                if (a.has("priority")) r.setPriority(a.integer("priority"));
                if (a.has("parent")) setParent(r, Wg.region(rm, a.nonBlank("parent").toLowerCase(Locale.ROOT)));
                for (UUID u : players(a)) r.getOwners().addPlayer(u);
                for (String g : Shapes.names(a.optString("group", null), cfg.maxNames(), "groups")) r.getOwners().addGroup(g);
                yield () -> {
                    if (rm.hasRegion(id)) throw new ToolError(ErrorCode.BUSY, "Region '" + id + "' was created meanwhile");
                    rm.addRegion(r);
                    m.put("region", Wg.describe(r));
                    return m;
                };
            }
            case "redefine" -> {
                ProtectedRegion old = Wg.region(rm, id);
                if (old instanceof GlobalProtectedRegion) throw ToolError.invalid("__global__ has no bounds");
                ProtectedRegion r = shape(a, old.getId(), w);
                yield () -> {
                    same(rm, id, old);
                    r.copyFrom(old);
                    rm.addRegion(r);
                    m.put("region", Wg.describe(r));
                    return m;
                };
            }
            case "add_owner", "remove_owner", "add_member", "remove_member" -> {
                ProtectedRegion r = Wg.region(rm, id);
                List<UUID> who = players(a);
                List<String> groups = Shapes.names(a.optString("group", null), cfg.maxNames(), "groups");
                if (who.isEmpty() && groups.isEmpty()) throw ToolError.invalid("Give player or group");
                boolean owners = action.endsWith("owner");
                boolean add = action.startsWith("add");
                yield () -> {
                    same(rm, id, r);
                    DefaultDomain d = owners ? r.getOwners() : r.getMembers();
                    for (UUID u : who) {
                        if (add) d.addPlayer(u);
                        else d.removePlayer(u);
                    }
                    for (String g : groups) {
                        if (add) d.addGroup(g);
                        else d.removeGroup(g);
                    }
                    r.setDirty(true);
                    m.put(owners ? "owners" : "members", Wg.domain(d));
                    return m;
                };
            }
            case "set_flag" -> {
                ProtectedRegion r = Wg.region(rm, id);
                List<FlagChange> changes = flagChanges(a, r, w);
                yield () -> {
                    same(rm, id, r);
                    Map<String, Object> flags = new LinkedHashMap<>();
                    Map<String, Object> groups = new LinkedHashMap<>();
                    for (FlagChange c : changes) {
                        c.apply(r);
                        flags.put(c.flag().getName(), Wg.flagValue(c.flag(), r.getFlag(c.flag())));
                        RegionGroupFlag gf = c.flag().getRegionGroupFlag();
                        if (gf != null && r.getFlag(gf) != null) groups.put(c.flag().getName(), Wg.flagValue(gf, r.getFlag(gf)));
                    }
                    m.put("flags", flags);
                    if (!groups.isEmpty()) m.put("applies_to", groups);
                    return m;
                };
            }
            case "set_priority" -> {
                ProtectedRegion r = Wg.region(rm, id);
                int priority = a.integer("priority");
                yield () -> {
                    same(rm, id, r);
                    r.setPriority(priority);
                    m.put("priority", r.getPriority());
                    return m;
                };
            }
            case "set_parent" -> {
                ProtectedRegion r = Wg.region(rm, id);
                ProtectedRegion parent = a.has("parent") ? Wg.region(rm, a.nonBlank("parent").toLowerCase(Locale.ROOT)) : null;
                yield () -> {
                    same(rm, id, r);
                    if (parent != null) same(rm, parent.getId(), parent);
                    setParent(r, parent);
                    m.put("parent", r.getParent() == null ? null : r.getParent().getId());
                    return m;
                };
            }
            default -> throw new IllegalStateException(action);
        };
        return new Plan(rm, w.getName(), snap, apply);
    }

    /** The region may have been replaced while the backup was written (another edit, /rg redefine). */
    private static void same(RegionManager rm, String id, ProtectedRegion expected) {
        if (rm.getRegion(id) != expected) {
            throw new ToolError(ErrorCode.BUSY, "Region '" + id + "' changed while this call ran", "Try again.");
        }
    }

    private static void setParent(ProtectedRegion r, ProtectedRegion parent) {
        try {
            r.setParent(parent);
        } catch (ProtectedRegion.CircularInheritanceException e) {
            throw ToolError.invalid("That parent would create a cycle");
        }
    }

    private List<UUID> players(Args a) {
        List<UUID> out = new ArrayList<>();
        for (String n : Shapes.names(a.optString("player", null), cfg.maxNames(), "players")) out.add(Wg.playerUuid(n));
        return out;
    }

    /** min+max, center+radius or points, with y_min/y_max/full_height; checked against the module's limits. */
    private ProtectedRegion shape(Args a, String id, World w) {
        boolean full = a.bool("full_height", false);
        Integer yMin = a.has("y_min") ? a.integer("y_min") : null;
        Integer yMax = a.has("y_max") ? a.integer("y_max") : null;
        int wMin = w.getMinHeight();
        int wMax = w.getMaxHeight() - 1;
        if (a.has("points")) {
            List<Args> pts = a.objectList("points");
            int max = cfg.maxPolygonPoints();
            if (pts.size() < 3) throw ToolError.invalid("A polygon needs at least 3 points");
            if (pts.size() > max) {
                throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "At most " + max + " polygon points (got " + pts.size() + ")",
                        "edit.max-polygon-points in the module's config.yml");
            }
            List<BlockVector2> v = new ArrayList<>();
            for (Args p : pts) v.add(BlockVector2.at(p.integer("x"), p.integer("z")));
            int[] y = Shapes.yRange(yMin, yMax, full, wMin, wMax, wMin, wMax);
            return new ProtectedPolygonalRegion(id, v, y[0], y[1]);
        }
        if (a.has("center")) {
            Args c = a.object("center");
            int r = a.integer("radius");
            int max = cfg.maxRadius();
            if (r < 0) throw ToolError.invalid("radius must be 0 or more");
            if (r > max) {
                throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "radius is at most " + max + " (got " + r + ")",
                        "edit.max-radius in the module's config.yml; or give min and max");
            }
            int cx = c.integer("x");
            int cy = c.integer("y");
            int cz = c.integer("z");
            int[] y = Shapes.yRange(yMin, yMax, full, cy - r, cy + r, wMin, wMax);
            return new ProtectedCuboidRegion(id, BlockVector3.at(cx - r, y[0], cz - r), BlockVector3.at(cx + r, y[1], cz + r));
        }
        if (a.has("min") && a.has("max")) {
            Args lo = a.object("min");
            Args hi = a.object("max");
            int[] y = Shapes.yRange(yMin, yMax, full, Math.min(lo.integer("y"), hi.integer("y")),
                    Math.max(lo.integer("y"), hi.integer("y")), wMin, wMax);
            return new ProtectedCuboidRegion(id, BlockVector3.at(lo.integer("x"), y[0], lo.integer("z")),
                    BlockVector3.at(hi.integer("x"), y[1], hi.integer("z")));
        }
        throw ToolError.invalid("Give the shape: min and max, center and radius, or points");
    }

    // ------------------------------------------------------------------ flags

    /** One parsed flag change: the value (null clears) and, with applies_to, the region group. */
    private record FlagChange(Flag<?> flag, Object value, RegionGroup group) {
        @SuppressWarnings("unchecked")
        void apply(ProtectedRegion r) {
            r.setFlag((Flag<Object>) flag, value);
            RegionGroupFlag gf = flag.getRegionGroupFlag();
            if (gf == null) return;
            if (value == null) r.setFlag(gf, null);
            else if (group != null) r.setFlag(gf, group);
        }
    }

    private List<FlagChange> flagChanges(Args a, ProtectedRegion r, World w) {
        Map<String, Object> wanted = new LinkedHashMap<>();
        if (a.has("flags")) {
            if (a.has("flag")) throw ToolError.invalid("Give flag (with value) or flags, not both");
            Object raw = a.raw().get("flags");
            if (!(raw instanceof Map<?, ?> map)) throw ToolError.invalid("'flags' must be an object");
            for (Map.Entry<?, ?> e : map.entrySet()) wanted.put(String.valueOf(e.getKey()), e.getValue());
        } else {
            wanted.put(a.nonBlank("flag"), a.has("value") ? a.optString("value", null) : null);
        }
        if (wanted.isEmpty()) throw ToolError.invalid("'flags' is empty");
        int max = cfg.maxFlags();
        if (wanted.size() > max) {
            throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "At most " + max + " flags per call (got " + wanted.size() + ")",
                    "edit.max-flags in the module's config.yml");
        }
        String appliesTo = a.optString("applies_to", null);
        List<String> blockedWords = cfg.blockedFlagWords();
        List<FlagChange> out = new ArrayList<>();
        for (Map.Entry<String, Object> e : wanted.entrySet()) {
            Flag<?> flag = Wg.flag(e.getKey());
            if (Wg.blocked(flag, blockedWords)) {
                throw new ToolError(ErrorCode.TIER_DENIED, "Flag '" + flag.getName() + "' can run commands or is on the server's blocked list, and needs ADMIN.",
                        "Use command_run with /rg flag if ADMIN is enabled.");
            }
            if (flag instanceof RegionGroupFlag) throw ToolError.invalid("Set '" + flag.getName() + "' with applies_to on its flag");
            Object v = e.getValue();
            if (v != null && !(v instanceof String || v instanceof Number || v instanceof Boolean)) {
                throw ToolError.invalid("Value of flag " + flag.getName() + " must be a string");
            }
            Object value = v == null ? null : parse(flag, String.valueOf(v), r, w);
            RegionGroup group = null;
            if (appliesTo != null && value != null) {
                RegionGroupFlag gf = flag.getRegionGroupFlag();
                if (gf == null) throw ToolError.invalid("Flag " + flag.getName() + " takes no applies_to");
                group = gf.detectValue(appliesTo);
                if (group == null) throw ToolError.invalid("applies_to must be one of " + GROUPS);
            }
            out.add(new FlagChange(flag, value, group));
        }
        return out;
    }

    /** Parses a value as /rg flag does (from the console); location flags as x,y,z[,yaw,pitch] in the region's world. */
    private static Object parse(Flag<?> flag, String input, ProtectedRegion r, World w) {
        try {
            if (flag instanceof LocationFlag) return location(input, w);
            FlagContext fc = FlagContext.create()
                    .setSender(WorldGuardPlugin.inst().wrapCommandSender(Bukkit.getConsoleSender()))
                    .setInput(input)
                    .setObject("region", r)
                    .build();
            Object v = flag.parseInput(fc);
            if (v == null) throw new InvalidFlagFormat("no value");
            return v;
        } catch (InvalidFlagFormat e) {
            String type = Wg.typeKey(flag);
            throw ToolError.invalid("Invalid value for flag " + flag.getName() + ": " + e.getMessage()
                    + " Expected (" + type + "): " + FlagSyntax.syntax(type));
        }
    }

    private static com.sk89q.worldedit.util.Location location(String input, World w) throws InvalidFlagFormat {
        String[] p = input.split(",");
        if (p.length < 3 || p.length > 5) throw new InvalidFlagFormat("Expected x,y,z[,yaw,pitch].");
        try {
            double x = Double.parseDouble(p[0].trim());
            double y = Double.parseDouble(p[1].trim());
            double z = Double.parseDouble(p[2].trim());
            float yaw = p.length > 3 ? Float.parseFloat(p[3].trim()) : 0;
            float pitch = p.length > 4 ? Float.parseFloat(p[4].trim()) : 0;
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) throw new InvalidFlagFormat("Coordinates must be finite.");
            return new com.sk89q.worldedit.util.Location(BukkitAdapter.adapt(w), Vector3.at(x, y, z), yaw, pitch);
        } catch (NumberFormatException e) {
            throw new InvalidFlagFormat("Expected x,y,z[,yaw,pitch].");
        }
    }

    private void save(RegionManager rm) throws Exception {
        s.async(() -> {
            rm.saveChanges();
            return null;
        }, cfg.saveMs());
    }

    // ------------------------------------------------------------------ remove

    private Map<String, Object> removePreview(Args a, CallContext ctx) throws Exception {
        String id = a.nonBlank("region").toLowerCase(Locale.ROOT);
        return s.sync(() -> {
            RegionManager rm = Wg.manager(s.world(a.optString("world", null)));
            ProtectedRegion r = Wg.region(rm, id);
            if (r instanceof GlobalProtectedRegion) throw ToolError.invalid("__global__ cannot be removed");
            Map<String, Object> m = Wg.describe(r);
            long children = rm.getRegions().values().stream().filter(x -> x.getParent() == r).count();
            m.put("children_losing_parent", children);
            return m;
        });
    }

    private ToolResult remove(Args a, CallContext ctx) throws Exception {
        String id = a.nonBlank("region").toLowerCase(Locale.ROOT);
        World w = s.world(a.optString("world", null));
        Object[] found = new Object[2];
        Snapshots.Snap snap = s.sync(() -> {
            RegionManager rm = Wg.manager(w);
            ProtectedRegion r = Wg.region(rm, id);
            if (r instanceof GlobalProtectedRegion) throw ToolError.invalid("__global__ cannot be removed");
            found[0] = rm;
            found[1] = r;
            return Snapshots.take(w.getName(), rm, id);
        });
        RegionManager rm = (RegionManager) found[0];
        String backup = snapshots.save("worldguard_remove " + w.getName() + "/" + id, snap);
        s.sync(() -> {
            same(rm, id, (ProtectedRegion) found[1]);
            rm.removeRegion(id, RemovalStrategy.UNSET_PARENT_IN_CHILDREN);
            return null;
        });
        save(rm);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("removed", id);
        out.put("backup", backup);
        out.put("undo", "worldguard_restore {backup: \"" + backup + "\"}");
        return ToolResult.of(out);
    }

    // ------------------------------------------------------------------ restore

    private Map<String, Object> restorePreview(Args a, CallContext ctx) throws Exception {
        Snapshots.Loaded l = snapshots.load(a.nonBlank("backup"));
        return s.sync(() -> {
            World w = s.world(l.world());
            ProtectedRegion current = Wg.manager(w).getRegion(l.id());
            requireAdminFor(l, current, ctx);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("world", w.getName());
            m.put("backup_label", l.backup().label());
            if (l.region() == null) {
                if (current == null) throw ToolError.invalid("Region " + l.id() + " did not exist then and does not exist now: nothing to restore");
                m.put("will_remove", l.id());
                m.put("reason", "the region did not exist when this backup was taken");
            } else {
                Map<String, Object> d = Wg.describe(l.region());
                if (l.parent() != null) d.put("parent", l.parent());
                if (!l.children().isEmpty()) d.put("children", l.children());
                m.put("will_restore", d);
            }
            m.put("current", current == null ? null : Wg.describe(current));
            return m;
        });
    }

    private ToolResult restore(Args a, CallContext ctx) throws Exception {
        Snapshots.Loaded l = snapshots.load(a.nonBlank("backup"));
        World w = s.world(l.world());
        Object[] found = new Object[2];
        Snapshots.Snap before = s.sync(() -> {
            RegionManager rm = Wg.manager(w);
            ProtectedRegion current = rm.getRegion(l.id());
            requireAdminFor(l, current, ctx);
            if (l.region() == null && current == null) throw ToolError.invalid("Region " + l.id() + " does not exist: nothing to restore");
            found[0] = rm;
            found[1] = current;
            return Snapshots.take(w.getName(), rm, l.id());
        });
        RegionManager rm = (RegionManager) found[0];
        String backup = snapshots.save("worldguard_restore " + w.getName() + "/" + l.id(), before);
        Map<String, Object> out = s.sync(() -> {
            ProtectedRegion current = rm.getRegion(l.id());
            if (current != found[1]) throw new ToolError(ErrorCode.BUSY, "Region '" + l.id() + "' changed while this call ran", "Try again.");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("world", w.getName());
            if (l.region() == null) {
                rm.removeRegion(l.id(), RemovalStrategy.UNSET_PARENT_IN_CHILDREN);
                m.put("removed", l.id());
            } else {
                ProtectedRegion r = l.region();
                List<String> notes = new ArrayList<>();
                if (l.parent() != null) {
                    ProtectedRegion parent = rm.getRegion(l.parent());
                    if (parent == null) notes.add("parent " + l.parent() + " no longer exists; left without parent");
                    else {
                        try {
                            r.setParent(parent);
                        } catch (ProtectedRegion.CircularInheritanceException e) {
                            notes.add("parent " + l.parent() + " would now make a cycle; left without parent");
                        }
                    }
                }
                rm.addRegion(r); // replaces the current region; its children move over to r
                List<String> relinked = new ArrayList<>();
                for (String c : l.children()) {
                    ProtectedRegion child = rm.getRegion(c);
                    if (child == null || child.getParent() != null) continue;
                    try {
                        child.setParent(r);
                        relinked.add(child.getId());
                    } catch (ProtectedRegion.CircularInheritanceException e) {
                        notes.add("child " + c + " would make a cycle; left as is");
                    }
                }
                m.put("restored", Wg.describe(r));
                if (!relinked.isEmpty()) m.put("children_relinked", relinked);
                if (!notes.isEmpty()) m.put("notes", notes);
            }
            return m;
        });
        save(rm);
        out.put("backup_before_restore", backup);
        return ToolResult.of(out);
    }

    /**
     * Restoring flags on the blocked list (command flags) stores them again, which only ADMIN may do, unless the
     * region already has exactly those values now.
     */
    private void requireAdminFor(Snapshots.Loaded l, ProtectedRegion current, CallContext ctx) {
        if (l.region() == null || ctx.scope() == Effect.ADMIN) return;
        List<String> words = cfg.blockedFlagWords();
        for (Map.Entry<Flag<?>, Object> e : l.region().getFlags().entrySet()) {
            if (!Wg.blocked(e.getKey(), words)) continue;
            if (current != null && Objects.equals(current.getFlag(e.getKey()), e.getValue())) continue;
            throw new ToolError(ErrorCode.TIER_DENIED, "This backup holds flag '" + e.getKey().getName()
                    + "', which can run commands or is on the server's blocked list; restoring it needs ADMIN.");
        }
    }

    @Override
    public Map<String, Object> status() {
        return Map.of("protection_check", "active");
    }
}
