package net.angw.mmcp.modules.worldguard;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.FlagValueCalculator;
import com.sk89q.worldguard.protection.association.RegionAssociable;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.RegionGroup;
import com.sk89q.worldguard.protection.flags.RegionGroupFlag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.Values;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** worldguard_query's actions. Everything but backups runs on the server thread. */
final class Queries {
    static final List<String> ACTIONS = List.of("list", "get", "at", "can", "test", "flags", "backups");
    static final List<String> CHECKS = Checks.ALL.stream().map(Checks.Check::name).toList();

    private final AddonServices s;
    private final Settings cfg;

    Queries(AddonServices s, Settings cfg) {
        this.s = s;
        this.cfg = cfg;
    }

    Map<String, Object> run(String action, Args a) {
        return switch (action) {
            case "list" -> list(a);
            case "get" -> get(a);
            case "at" -> at(a);
            case "can" -> can(a);
            case "test" -> test(a);
            case "flags" -> flags(a);
            default -> throw new IllegalStateException(action);
        };
    }

    // ------------------------------------------------------------------ list / get

    private Map<String, Object> list(Args a) {
        World w = s.world(a.optString("world", null));
        RegionManager rm = Wg.manager(w);
        String prefix = a.optString("prefix", "").toLowerCase(Locale.ROOT);
        int limit = a.intIn("limit", cfg.listDefaultLimit(), 1, cfg.listMaxLimit());
        UUID who = a.has("player") ? Wg.playerUuid(a.nonBlank("player")) : null;
        boolean near = a.has("x") || a.has("y") || a.has("z");
        int x = 0;
        int y = 0;
        int z = 0;
        Iterable<ProtectedRegion> candidates;
        if (near) {
            x = a.integer("x");
            y = a.integer("y");
            z = a.integer("z");
            int r = a.intIn("radius", cfg.nearDefaultRadius(), 1, cfg.nearMaxRadius());
            ProtectedCuboidRegion box = new ProtectedCuboidRegion("mmcp_near", true,
                    BlockVector3.at(x - r, y - r, z - r), BlockVector3.at(x + r, y + r, z + r));
            candidates = rm.getApplicableRegions(box, RegionQuery.QueryOption.NONE);
        } else {
            candidates = rm.getRegions().values();
        }
        record Hit(ProtectedRegion r, double d) {
        }
        List<Hit> hits = new ArrayList<>();
        for (ProtectedRegion r : candidates) {
            if (!r.getId().startsWith(prefix)) continue;
            if (near && r instanceof GlobalProtectedRegion) continue;
            if (who != null && !r.getOwners().contains(who) && !r.getMembers().contains(who)) continue;
            double d = 0;
            if (near) {
                BlockVector3 lo = r.getMinimumPoint();
                BlockVector3 hi = r.getMaximumPoint();
                d = Shapes.boxDistance(x, y, z, lo.x(), lo.y(), lo.z(), hi.x(), hi.y(), hi.z());
            }
            hits.add(new Hit(r, d));
        }
        hits.sort(near ? Comparator.comparingDouble(Hit::d).thenComparing(h -> h.r().getId())
                : Comparator.comparing(h -> h.r().getId()));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Hit h : hits) {
            if (out.size() >= limit) break;
            ProtectedRegion r = h.r();
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("id", r.getId());
            e.put("type", r.getType().getName());
            e.put("priority", r.getPriority());
            if (!(r instanceof GlobalProtectedRegion)) {
                e.put("min", Wg.vec(r.getMinimumPoint()));
                e.put("max", Wg.vec(r.getMaximumPoint()));
            }
            if (near) e.put("distance", Values.round(h.d()));
            if (who != null) e.put("role", r.getOwners().contains(who) ? "owner" : "member");
            out.add(e);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", w.getName());
        m.put("regions", out);
        m.put("total", hits.size());
        return m;
    }

    private Map<String, Object> get(Args a) {
        World w = s.world(a.optString("world", null));
        RegionManager rm = Wg.manager(w);
        ProtectedRegion r = Wg.region(rm, a.nonBlank("region").toLowerCase(Locale.ROOT));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", w.getName());
        Map<String, Object> d = Wg.describe(r);
        List<String> children = new ArrayList<>();
        int count = 0;
        for (ProtectedRegion x : rm.getRegions().values()) {
            if (x.getParent() != r) continue;
            count++;
            if (children.size() < cfg.maxChildrenListed()) children.add(x.getId());
        }
        if (count > 0) {
            d.put("children", children);
            if (count > children.size()) d.put("children_total", count);
        }
        m.put("region", d);
        return m;
    }

    // ------------------------------------------------------------------ at / can / test

    /** Where and as whom: x/y/z, else where {@code player} stands; the subject is {@code player} or a non-member. */
    private record Spot(World world, Location loc, Player who, RegionAssociable as) {
        com.sk89q.worldedit.util.Location weLoc() {
            return BukkitAdapter.adapt(loc);
        }

        Map<String, Object> pos() {
            return Map.of("x", loc.getBlockX(), "y", loc.getBlockY(), "z", loc.getBlockZ());
        }
    }

    private Spot spot(Args a) {
        Player who = a.has("player") ? Wg.subject(a.nonBlank("player")) : null;
        World w = a.has("world") || who == null ? s.world(a.optString("world", null)) : who.getWorld();
        Location loc;
        if (a.has("x") || a.has("y") || a.has("z")) {
            loc = new Location(w, a.integer("x"), a.integer("y"), a.integer("z"));
        } else if (who != null && who.getWorld().equals(w)) {
            Location l = who.getLocation();
            loc = new Location(w, l.getBlockX(), l.getBlockY(), l.getBlockZ());
        } else {
            throw ToolError.invalid("Give x, y, z (or player, to use the block they stand in)");
        }
        Wg.manager(w);
        LocalPlayer lp = who == null ? null : WorldGuardPlugin.inst().wrapPlayer(who);
        return new Spot(w, loc, who, lp == null ? Wg.NON_MEMBER : lp);
    }

    private static void putSubject(Map<String, Object> m, Spot sp) {
        if (sp.who() == null) {
            m.put("as", "non-member");
            return;
        }
        m.put("as", sp.who().getName());
        LocalPlayer lp = (LocalPlayer) sp.as();
        boolean npc = sp.who().hasMetadata("NPC");
        if (npc) {
            m.put("npc", true);
            m.put("note", "WorldGuard itself does not stop NPCs (regions.fake-player-build-override); MMCP's agent tools do enforce these results for the agent body.");
        } else if (WorldGuard.getInstance().getPlatform().getSessionManager().hasBypass(lp, BukkitAdapter.adapt(sp.world()))) {
            m.put("bypass", true);
            m.put("note", "This player bypasses regions (op or worldguard.region.bypass.*): WorldGuard lets them do all of this anyway.");
        }
    }

    /** The applicable regions, highest priority first, with the subject's role and whether only a child holds the spot. */
    private static List<Map<String, Object>> regionsAt(ApplicableRegionSet set, Spot sp) {
        BlockVector3 v = BlockVector3.at(sp.loc().getBlockX(), sp.loc().getBlockY(), sp.loc().getBlockZ());
        LocalPlayer lp = sp.as() instanceof LocalPlayer p ? p : null;
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProtectedRegion r : set) {
            if (r instanceof GlobalProtectedRegion) continue;
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("id", r.getId());
            e.put("priority", r.getPriority());
            if (r.getParent() != null) e.put("parent", r.getParent().getId());
            if (!r.contains(v)) e.put("applies_as_parent", true);
            if (lp != null) {
                if (r.isOwner(lp)) e.put("role", "owner");
                else if (r.isMember(lp)) e.put("role", "member");
            }
            out.add(e);
        }
        return out;
    }

    private Map<String, Object> at(Args a) {
        Spot sp = spot(a);
        ApplicableRegionSet set = Wg.query().getApplicableRegions(sp.weLoc());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", sp.world().getName());
        m.put("at", sp.pos());
        putSubject(m, sp);
        m.put("regions", regionsAt(set, sp));
        m.put("can_build", set.testState(sp.as(), Flags.BUILD));
        // The effective value of every flag some applicable region (or __global__) sets.
        Set<Flag<?>> flags = new LinkedHashSet<>();
        for (ProtectedRegion r : set) flags.addAll(r.getFlags().keySet());
        ProtectedRegion global = Wg.manager(sp.world()).getRegion("__global__");
        if (global != null) flags.addAll(global.getFlags().keySet());
        Map<String, Object> eff = new TreeMap<>();
        for (Flag<?> f : flags) {
            if (f instanceof RegionGroupFlag) continue;
            Object v = set.queryValue(sp.as(), f);
            if (v != null) eff.put(f.getName(), Wg.flagValue(f, v));
        }
        m.put("flags", eff);
        return m;
    }

    private Map<String, Object> can(Args a) {
        Spot sp = spot(a);
        RegionQuery q = Wg.query();
        ApplicableRegionSet set = q.getApplicableRegions(sp.weLoc());
        ProtectedRegion global = Wg.manager(sp.world()).getRegion("__global__");
        var attacker = sp.who() != null ? BukkitAdapter.adapt(sp.who().getLocation()) : sp.weLoc();
        List<Checks.Check> checks = a.has("check")
                ? List.of(Checks.named(a.action("check", CHECKS)))
                : Checks.ALL;
        Map<String, Object> can = new LinkedHashMap<>();
        Map<String, Object> why = new LinkedHashMap<>();
        for (Checks.Check c : checks) {
            boolean ok = Checks.test(q, sp.weLoc(), attacker, sp.as(), c);
            can.put(c.name(), ok);
            if (ok) continue;
            List<Map<String, Object>> reasons = new ArrayList<>();
            List<Map<String, Object>> all = new ArrayList<>();
            for (StateFlag f : c.deciding()) {
                StateFlag.State st = q.queryState(sp.weLoc(), sp.as(), f);
                Map<String, Object> e = explain(set, global, sp.as(), f, st == null ? null : st.name().toLowerCase(Locale.ROOT));
                all.add(e);
                if (st == StateFlag.State.DENY) reasons.add(e);
            }
            why.put(c.name(), reasons.isEmpty() ? all : reasons);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", sp.world().getName());
        m.put("at", sp.pos());
        putSubject(m, sp);
        m.put("regions", regionsAt(set, sp));
        m.put("can", can);
        if (!why.isEmpty()) m.put("why", why);
        return m;
    }

    private Map<String, Object> test(Args a) {
        Flag<?> flag = Wg.flag(a.nonBlank("flag"));
        Spot sp = spot(a);
        RegionQuery q = Wg.query();
        ApplicableRegionSet set = q.getApplicableRegions(sp.weLoc());
        ProtectedRegion global = Wg.manager(sp.world()).getRegion("__global__");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", sp.world().getName());
        m.put("at", sp.pos());
        putSubject(m, sp);
        String result;
        if (flag instanceof StateFlag sf) {
            StateFlag.State st = q.queryState(sp.weLoc(), sp.as(), sf);
            m.put("allowed", q.testState(sp.weLoc(), sp.as(), sf));
            result = st == null ? null : st.name().toLowerCase(Locale.ROOT);
            m.put("value", result == null ? "unset" : result);
        } else {
            Object v = q.queryValue(sp.weLoc(), sp.as(), flag);
            m.put("value", Wg.flagValue(flag, v));
            result = Wg.plain(flag, v);
        }
        Map<String, Object> e = explain(set, global, sp.as(), flag, result);
        m.put("via", e.get("via"));
        if (e.containsKey("regions")) m.put("regions", e.get("regions"));
        return m;
    }

    /** {@code {flag, value, via, regions?}}: which regions decided {@code flag} for the subject (see {@link Explain}). */
    private static Map<String, Object> explain(ApplicableRegionSet set, ProtectedRegion global, RegionAssociable as,
                                               Flag<?> flag, String result) {
        List<ProtectedRegion> order = new ArrayList<>();
        for (ProtectedRegion r : set) {
            if (!(r instanceof GlobalProtectedRegion)) order.add(r);
        }
        if (global != null) order.add(global);
        List<Explain.Entry> entries = new ArrayList<>();
        for (ProtectedRegion r : order) {
            Object v = FlagValueCalculator.getEffectiveFlagOf(r, flag, as);
            String setIn = null;
            if (v != null) {
                for (ProtectedRegion c = r; c != null; c = c.getParent()) {
                    if (c.getFlag(flag) != null) {
                        setIn = c.getId();
                        break;
                    }
                }
            }
            List<String> ancestors = new ArrayList<>();
            for (ProtectedRegion p = r.getParent(); p != null && ancestors.size() < 32; p = p.getParent()) ancestors.add(p.getId());
            boolean pass = FlagValueCalculator.getEffectiveFlagOf(r, Flags.PASSTHROUGH, as) == StateFlag.State.ALLOW;
            boolean member = RegionGroup.MEMBERS.contains(as.getAssociation(List.of(r)));
            entries.add(new Explain.Entry(r.getId(), FlagValueCalculator.getPriorityOf(r), ancestors, Wg.plain(flag, v), setIn, pass, member));
        }
        Explain.Decision d = Explain.decide(entries, result, flag.usesMembershipAsDefault(), flag.implicitlySetWithMembership(),
                !flag.hasConflictStrategy());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("flag", flag.getName());
        m.put("value", result == null ? "unset" : result);
        m.put("via", d.via());
        if (!d.regions().isEmpty()) m.put("regions", d.regions());
        return m;
    }

    // ------------------------------------------------------------------ flags / backups

    private Map<String, Object> flags(Args a) {
        String prefix = a.optString("prefix", "").trim().toLowerCase(Locale.ROOT);
        Map<String, Set<String>> byType = new TreeMap<>();
        Set<String> custom = new TreeSet<>();
        for (Flag<?> f : WorldGuard.getInstance().getFlagRegistry()) {
            if (!f.getName().startsWith(prefix)) continue;
            byType.computeIfAbsent(Wg.typeKey(f), k -> new TreeSet<>()).add(f.getName());
            if (!Flags.INBUILT_FLAGS.contains(f.getName())) custom.add(f.getName());
        }
        Map<String, Object> syntax = new TreeMap<>();
        for (String t : byType.keySet()) syntax.put(t, FlagSyntax.syntax(t));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("flags", byType);
        m.put("syntax", syntax);
        if (!custom.isEmpty()) m.put("custom", custom);
        m.put("applies_to", "most flags take applies_to (members|owners|nonmembers|nonowners|all) in worldguard_edit set_flag");
        return m;
    }

    /** Off the server thread. */
    Map<String, Object> backups(Args a) {
        String region = a.has("region") ? a.nonBlank("region").toLowerCase(Locale.ROOT) : null;
        int max = cfg.backupsListed();
        List<Object> out = new ArrayList<>();
        for (Backups.Backup b : s.backups().list()) {
            if (region != null && !b.label().toLowerCase(Locale.ROOT).endsWith("/" + region)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("backup", b.id());
            m.put("label", b.label());
            m.put("time", b.time().toString());
            out.add(m);
            if (out.size() >= max) break;
        }
        return Map.of("backups", out);
    }
}
