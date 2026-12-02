package net.angw.mmcp.modules.citizens;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.Untrusted;
import net.citizensnpcs.Citizens;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.npc.NPCRegistry;
import net.citizensnpcs.api.persistence.PersistenceLoader;
import net.citizensnpcs.api.trait.Trait;
import net.citizensnpcs.api.trait.trait.Equipment;
import net.citizensnpcs.api.trait.trait.MobType;
import net.citizensnpcs.api.util.MemoryDataKey;
import net.citizensnpcs.trait.CommandTrait;
import net.citizensnpcs.trait.EntityPoseTrait;
import net.citizensnpcs.trait.Gravity;
import net.citizensnpcs.trait.HologramTrait;
import net.citizensnpcs.trait.LookClose;
import net.citizensnpcs.trait.ShopTrait;
import net.citizensnpcs.trait.SitTrait;
import net.citizensnpcs.trait.SkinTrait;
import net.citizensnpcs.trait.SleepTrait;
import net.citizensnpcs.trait.SneakTrait;
import net.citizensnpcs.trait.VillagerProfession;
import net.citizensnpcs.trait.text.Text;
import net.citizensnpcs.trait.waypoint.LinearWaypointProvider;
import net.citizensnpcs.trait.waypoint.WanderWaypointProvider;
import net.citizensnpcs.trait.waypoint.Waypoint;
import net.citizensnpcs.trait.waypoint.WaypointProvider;
import net.citizensnpcs.trait.waypoint.Waypoints;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

/**
 * Shared NPC plumbing: lookup in Citizens' main registry (never MMCP's agent bodies, which live in their own
 * registry), the read-back view, locations, and the backup-then-change-then-save sequence every mutating tool uses.
 */
final class Npcs {
    final AddonServices s;
    /** The module's config.yml; read at each use. */
    final Settings cfg;

    Npcs(AddonServices s) {
        this.s = s;
        this.cfg = new Settings(s.config());
    }

    static NPCRegistry reg() {
        return CitizensAPI.getNPCRegistry();
    }

    static Citizens citizens() {
        if (!(CitizensAPI.getPlugin() instanceof Citizens c)) {
            throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "Citizens is not enabled");
        }
        return c;
    }

    /** Main thread. */
    static NPC npc(int id) {
        NPC n = reg().getById(id);
        if (n == null) throw ToolError.notFound("No NPC with id " + id, "npc_query action=list");
        return n;
    }

    /** Server-relative paths of Citizens' NPC and shop files (what a backup holds). */
    static List<String> files() {
        Path data = citizens().getDataFolder().getAbsoluteFile().toPath();
        Path server = data.getParent().getParent();
        String dir = server.relativize(data).toString().replace('\\', '/');
        return List.of(dir + "/saves.yml", dir + "/shops.yml");
    }

    /** Main thread: writes every NPC and shop to disk now (Citizens' own periodic save runs only hourly). */
    static void saveNow() {
        citizens().storeNPCsNow();
    }

    /**
     * Saves Citizens' current state, snapshots saves.yml and shops.yml, runs {@code change} on the server thread and
     * saves again. A Citizens reload therefore never loses an MMCP change, and {@code npc_restore} can undo it.
     */
    <T> Changed<T> change(String label, Callable<T> change) throws Exception {
        s.sync(() -> {
            saveNow();
            return null;
        });
        Backups.Backup b = s.backups().save(label, files());
        T value = s.sync(() -> {
            T v = change.call();
            saveNow();
            return v;
        });
        return new Changed<>(value, b.id());
    }

    record Changed<T>(T value, String backup) {}

    /** {@code {x, y, z, world?, yaw?, pitch?}}; the chunk must be loaded. Main thread. */
    Location location(Args l, World fallback) {
        World w = l.has("world") ? s.world(l.string("world")) : fallback;
        if (w == null) throw ToolError.invalid("location.world is required here");
        Location loc = new Location(w, l.number("x"), l.number("y"), l.number("z"),
                (float) l.optDouble("yaw", 0), (float) l.optDouble("pitch", 0));
        if (Math.abs(loc.getX()) > 29_999_984 || Math.abs(loc.getZ()) > 29_999_984) throw ToolError.invalid("location is outside the world border");
        if (!w.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            throw new ToolError(ErrorCode.CHUNK_NOT_LOADED, "The chunk at " + loc.getBlockX() + ", " + loc.getBlockZ() + " in "
                    + w.getName() + " is not loaded", "Pick a place near a player or an agent body");
        }
        return loc;
    }

    static Map<String, Object> pos(Location l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", l.getWorld() == null ? null : l.getWorld().getName());
        m.put("x", round(l.getX()));
        m.put("y", round(l.getY()));
        m.put("z", round(l.getZ()));
        m.put("yaw", round(l.getYaw()));
        return m;
    }

    private static double round(double d) {
        return Math.round(d * 100) / 100d;
    }

    /** A trait's stored data as Citizens writes it to saves.yml, nested. Main thread. */
    static Map<String, Object> traitData(Trait t) {
        MemoryDataKey key = new MemoryDataKey();
        t.save(key);
        PersistenceLoader.save(t, key);
        return Checks.nest(key.getValuesDeep());
    }

    Map<String, Object> describe(NPC n, boolean full) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId());
        m.put("name", Untrusted.wrap("npc_name", n.getName()));
        m.put("type", n.getOrAddTrait(MobType.class).getType().getKey().getKey());
        m.put("spawned", n.isSpawned());
        Location l = n.isSpawned() ? n.getEntity().getLocation() : n.getStoredLocation();
        if (l != null && l.getWorld() != null) m.put("location", pos(l));
        ShopTrait shopTrait = n.getTraitNullable(ShopTrait.class);
        if (shopTrait != null) m.put("has_shop", true);
        if (n.hasTrait(CommandTrait.class)) m.put("has_click_commands", true);
        if (!full) return m;

        m.put("uuid", n.getUniqueId().toString());
        m.put("protected", n.isProtected());
        m.put("nameplate_visible", String.valueOf(n.data().<Object>get(NPC.Metadata.NAMEPLATE_VISIBLE, true)));
        m.put("collidable", String.valueOf(n.data().<Object>get(NPC.Metadata.COLLIDABLE, !n.isProtected())).equals("true"));
        Gravity g = n.getTraitNullable(Gravity.class);
        m.put("gravity", g == null || g.hasGravity());
        LookClose lc = n.getTraitNullable(LookClose.class);
        m.put("look_close", lc != null && lc.isEnabled());
        m.put("pose", pose(n));
        List<String> traits = new ArrayList<>();
        for (Trait t : n.getTraits()) traits.add(t.getName());
        m.put("traits", traits);

        SkinTrait skin = n.getTraitNullable(SkinTrait.class);
        if (skin != null && (skin.getSkinName() != null || skin.getTexture() != null)) {
            Map<String, Object> sk = new LinkedHashMap<>();
            if (skin.getSkinName() != null) sk.put("name", Untrusted.wrap("skin_name", skin.getSkinName()));
            sk.put("has_texture", skin.getTexture() != null);
            m.put("skin", sk);
        }
        VillagerProfession prof = n.getTraitNullable(VillagerProfession.class);
        if (prof != null && prof.getProfession() != null) m.put("profession", prof.getProfession().getKey().getKey());

        HologramTrait holo = n.getTraitNullable(HologramTrait.class);
        if (holo != null && !holo.getLines().isEmpty()) m.put("hologram_lines", wrapAll("hologram", holo.getLines()));

        Equipment eq = n.getTraitNullable(Equipment.class);
        if (eq != null) {
            Map<String, Object> gear = new LinkedHashMap<>();
            for (Equipment.EquipmentSlot sl : Equipment.EquipmentSlot.values()) {
                ItemStack it = eq.get(sl);
                if (it != null && !it.getType().isAir()) gear.put(sl.name().toLowerCase(Locale.ROOT), s.describeItem(it));
            }
            if (!gear.isEmpty()) m.put("equipment", gear);
        }

        Text text = n.getTraitNullable(Text.class);
        if (text != null && !text.getTexts().isEmpty()) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("lines", wrapAll("npc_text", text.getTexts()));
            t.put("random", text.isRandomTalker());
            t.put("talk_close", text.shouldTalkClose());
            t.put("speech_bubbles", text.useSpeechBubbles());
            t.put("to_chat", text.sendTextToChat());
            Object range = traitData(text).get("range");
            if (range != null) t.put("range", range);
            m.put("text", t);
        }

        Waypoints wp = n.getTraitNullable(Waypoints.class);
        if (wp != null && wp.getCurrentProvider() != null) m.put("waypoints", waypoints(wp));

        CommandTrait ct = n.getTraitNullable(CommandTrait.class);
        if (ct != null) m.put("click_commands", commands(ct));
        if (shopTrait != null) m.put("shop", Shops.summary(shopTrait, n));
        return m;
    }

    static String pose(NPC n) {
        SitTrait sit = n.getTraitNullable(SitTrait.class);
        if (sit != null && sit.isSitting()) return "sit";
        SleepTrait sleep = n.getTraitNullable(SleepTrait.class);
        if (sleep != null && sleep.isSleeping()) return "sleep";
        SneakTrait sneak = n.getTraitNullable(SneakTrait.class);
        if (sneak != null && sneak.isSneaking()) return "sneak";
        EntityPoseTrait ep = n.getTraitNullable(EntityPoseTrait.class);
        if (ep != null && ep.getPose() != null && ep.getPose() != EntityPoseTrait.EntityPose.STANDING) {
            return ep.getPose().name().toLowerCase(Locale.ROOT);
        }
        return "stand";
    }

    private static Map<String, Object> waypoints(Waypoints wp) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mode", wp.getCurrentProviderName());
        WaypointProvider p = wp.getCurrentProvider();
        if (p instanceof LinearWaypointProvider lin) {
            List<Object> pts = new ArrayList<>();
            for (Waypoint w : lin.waypoints()) pts.add(pos(w.getLocation()));
            m.put("points", pts);
            m.put("cycle", lin.cycleWaypoints());
        } else if (p instanceof WanderWaypointProvider wan) {
            m.put("x_range", wan.getXRange());
            m.put("y_range", wan.getYRange());
            List<Object> centres = new ArrayList<>();
            for (Location c : wan.getRegionCentres()) centres.add(pos(c));
            if (!centres.isEmpty()) m.put("centres", centres);
        }
        return m;
    }

    /** Click commands as stored, with who they run as. The lines are staff-written data: wrapped as untrusted. */
    static List<Map<String, Object>> commands(CommandTrait ct) {
        List<Map<String, Object>> out = new ArrayList<>();
        Object cmds = traitData(ct).get("commands");
        if (!(cmds instanceof Map<?, ?> all)) return out;
        for (Map.Entry<?, ?> e : all.entrySet()) {
            if (!(e.getValue() instanceof Map<?, ?> c)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("command_id", Integer.parseInt(String.valueOf(e.getKey())));
            m.put("command", Untrusted.wrap("npc_command", String.valueOf(c.get("command"))));
            m.put("hand", String.valueOf(c.get("hand")).toLowerCase(Locale.ROOT));
            boolean player = Boolean.TRUE.equals(c.get("player"));
            boolean op = Boolean.TRUE.equals(c.get("op"));
            Checks.RunAs as = Checks.RunAs.of(player, op);
            m.put("as", as.name().toLowerCase(Locale.ROOT));
            for (String k : List.of("cooldown", "globalcooldown", "delay", "cost", "experienceCost", "n", "gn")) {
                if (c.get(k) != null) m.put(k, c.get(k));
            }
            if (c.get("permissions") instanceof Map<?, ?> perms && !perms.isEmpty()) m.put("permissions", new ArrayList<>(perms.values()));
            out.add(m);
        }
        return out;
    }

    static List<Object> wrapAll(String source, List<String> lines) {
        List<Object> out = new ArrayList<>();
        for (String l : lines) out.add(Untrusted.wrap(source, l));
        return out;
    }

    /** Reads or writes a private Citizens field that has no API. PLUGIN_INCOMPATIBLE if this build lacks it. */
    static Object getField(Object target, String name) {
        try {
            Field f = field(target.getClass(), name);
            return f.get(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw incompatible(target, name, e);
        }
    }

    static void setField(Object target, String name, Object value) {
        try {
            Field f = field(target.getClass(), name);
            f.set(target, value);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw incompatible(target, name, e);
        }
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // try the superclass
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static ToolError incompatible(Object target, String name, Exception e) {
        return new ToolError(ErrorCode.PLUGIN_INCOMPATIBLE, "This Citizens build has no field " + target.getClass().getSimpleName() + "." + name
                + " (" + e.getClass().getSimpleName() + ")", "MMCP's citizens module was built against Citizens 2.0.44 b4278");
    }
}
