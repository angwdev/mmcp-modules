package net.angw.mmcp.modules.worldguard;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector2;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.domains.Association;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.association.RegionAssociable;
import com.sk89q.worldguard.protection.flags.CommandStringFlag;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.SetFlag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.StringFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import com.sk89q.worldguard.util.profile.Profile;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.Untrusted;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** WorldGuard lookups and the compact shapes the tools return. Main thread unless noted. */
final class Wg {
    /** Evaluates flags as someone who is neither owner nor member of any region. */
    static final RegionAssociable NON_MEMBER = regions -> Association.NON_MEMBER;
    private static final String FLAG_PACKAGE = Flag.class.getPackageName();

    private Wg() {
    }

    static RegionManager manager(World w) {
        RegionManager rm = WorldGuard.getInstance().getPlatform().getRegionContainer().get(BukkitAdapter.adapt(w));
        if (rm == null) throw new ToolError(ErrorCode.UNSUPPORTED, "WorldGuard regions are disabled in world " + w.getName());
        return rm;
    }

    static RegionQuery query() {
        return WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
    }

    static ProtectedRegion region(RegionManager rm, String id) {
        ProtectedRegion r = rm.getRegion(id);
        if (r == null) throw ToolError.notFound("No region '" + id + "'", "Use worldguard_query action=list.");
        return r;
    }

    /** A registered flag; NOT_FOUND names close matches. Any thread. */
    static Flag<?> flag(String name) {
        String n = name.trim().toLowerCase(Locale.ROOT);
        Flag<?> f = WorldGuard.getInstance().getFlagRegistry().get(n);
        if (f != null) return f;
        List<String> known = new ArrayList<>();
        for (Flag<?> x : WorldGuard.getInstance().getFlagRegistry()) known.add(x.getName());
        List<String> close = FlagSyntax.similar(n, known, 5);
        throw ToolError.notFound("Unknown flag '" + name + "'" + (close.isEmpty() ? "" : "; close: " + String.join(", ", close)),
                "worldguard_query action=flags lists them.");
    }

    /** {@link FlagSyntax#typeKey} of the nearest WorldGuard flag class the flag extends (custom flags subclass them). */
    static String typeKey(Flag<?> f) {
        Class<?> c = f.getClass();
        while (c != null && !c.getPackageName().equals(FLAG_PACKAGE)) c = c.getSuperclass();
        return FlagSyntax.typeKey(c == null ? f.getClass().getSimpleName() : c.getSimpleName());
    }

    static boolean blocked(Flag<?> f, List<String> words) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return words.stream().anyMatch(w -> n.contains(w.toLowerCase(Locale.ROOT)));
    }

    /**
     * A flag value as the tools return it: states and enums as lower-case names, text (anything a region owner may have
     * typed) wrapped as untrusted.
     */
    @SuppressWarnings("unchecked")
    static Object flagValue(Flag<?> flag, Object v) {
        if (v == null) return null;
        if (v instanceof StateFlag.State st) return st.name().toLowerCase(Locale.ROOT);
        if (v instanceof Enum<?> e) return e.name().toLowerCase(Locale.ROOT);
        Object m = ((Flag<Object>) flag).marshal(v);
        if (m instanceof String str) return Untrusted.wrap("region_flag", str);
        if (m instanceof List<?> l && flag instanceof SetFlag<?> sf
                && (sf.getType() instanceof StringFlag || sf.getType() instanceof CommandStringFlag)) {
            List<Object> out = new ArrayList<>();
            for (Object o : l) out.add(o instanceof String s ? Untrusted.wrap("region_flag", s) : o);
            return out;
        }
        return m;
    }

    /** The plain text of a value for comparing ({@link Explain}); null stays null. */
    @SuppressWarnings("unchecked")
    static String plain(Flag<?> flag, Object v) {
        if (v == null) return null;
        if (v instanceof StateFlag.State st) return st.name().toLowerCase(Locale.ROOT);
        if (v instanceof Enum<?> e) return e.name().toLowerCase(Locale.ROOT);
        return String.valueOf(((Flag<Object>) flag).marshal(v));
    }

    static Map<String, Object> vec(BlockVector3 v) {
        return Map.of("x", v.x(), "y", v.y(), "z", v.z());
    }

    static Map<String, Object> describe(ProtectedRegion r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("type", r.getType().getName());
        m.put("priority", r.getPriority());
        if (!(r instanceof GlobalProtectedRegion)) {
            m.put("min", vec(r.getMinimumPoint()));
            m.put("max", vec(r.getMaximumPoint()));
            if (!(r instanceof ProtectedCuboidRegion)) {
                List<Map<String, Object>> pts = new ArrayList<>();
                for (BlockVector2 p : r.getPoints()) pts.add(Map.of("x", p.x(), "z", p.z()));
                m.put("points", pts);
            }
        }
        if (r.getParent() != null) {
            List<String> chain = new ArrayList<>();
            for (ProtectedRegion p = r.getParent(); p != null && chain.size() < 32; p = p.getParent()) chain.add(p.getId());
            m.put("parent", chain.get(0));
            if (chain.size() > 1) m.put("ancestors", chain);
        }
        m.put("owners", domain(r.getOwners()));
        m.put("members", domain(r.getMembers()));
        Map<String, Object> flags = new LinkedHashMap<>();
        r.getFlags().forEach((f, v) -> flags.put(f.getName(), flagValue(f, v)));
        m.put("flags", flags);
        return m;
    }

    static Map<String, Object> domain(DefaultDomain d) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> players = new ArrayList<>();
        // WorldGuard's own name cache, one lookup for the whole domain; Bukkit.getOfflinePlayer(uuid).getName()
        // would read a playerdata file for every member who is offline.
        Map<UUID, Profile> names = d.getUniqueIds().isEmpty() ? Map.of()
                : WorldGuard.getInstance().getProfileCache().getAllPresent(d.getUniqueIds());
        for (UUID u : d.getUniqueIds()) {
            Profile known = names.get(u);
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("uuid", u.toString());
            if (known != null && known.getName() != null) p.put("name", known.getName());
            players.add(p);
        }
        for (String n : d.getPlayers()) players.add(Map.of("name", n));
        m.put("players", players);
        if (!d.getGroups().isEmpty()) m.put("groups", List.copyOf(d.getGroups()));
        return m;
    }

    /**
     * An online player, or a player-type NPC in a loaded world (the MMCP agent body is a Citizens NPC: not in the online
     * list, but a Player entity with metadata "NPC"); null if neither.
     */
    static Player findPlayer(String nameOrUuid) {
        String q = nameOrUuid.trim();
        UUID uuid = null;
        try {
            uuid = UUID.fromString(q);
        } catch (IllegalArgumentException ignored) {
            // a name
        }
        Player p = uuid != null ? Bukkit.getPlayer(uuid) : Bukkit.getPlayerExact(q);
        if (p != null) return p;
        for (World w : Bukkit.getWorlds()) {
            // Citizens player NPCs are entities of the world but not in its player list.
            for (Player x : w.getEntitiesByClass(Player.class)) {
                if (!x.hasMetadata("NPC")) continue;
                if (uuid != null ? x.getUniqueId().equals(uuid) : x.getName().equalsIgnoreCase(q)) return x;
            }
        }
        return null;
    }

    static Player subject(String nameOrUuid) {
        Player p = findPlayer(nameOrUuid);
        if (p == null) {
            throw ToolError.notFound("No online player or spawned NPC '" + nameOrUuid + "'",
                    "Omit player to ask for a non-member.");
        }
        return p;
    }

    /**
     * A player's UUID for owner/member lists: a UUID as given, an online player or spawned NPC (the agent body), or one
     * the server has seen. Never Bukkit.getOfflinePlayer(String): that can block on Mojang and is wrong behind Velocity.
     */
    static UUID playerUuid(String nameOrUuid) {
        try {
            return UUID.fromString(nameOrUuid.trim());
        } catch (IllegalArgumentException ignored) {
            // a name
        }
        Player p = findPlayer(nameOrUuid);
        if (p != null) return p.getUniqueId();
        OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(nameOrUuid.trim());
        if (op == null) throw ToolError.notFound("Unknown player '" + nameOrUuid + "' (never joined this server?)", "Pass the UUID instead.");
        return op.getUniqueId();
    }
}
