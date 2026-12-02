package net.angw.mmcp.modules.sentinel;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonConfig;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import org.mcmonkey.sentinel.SentinelTrait;

/** Sentinel combat NPCs (never applied to MMCP agent bodies: Sentinel drives the navigator). */
public final class SentinelModule implements Addon {
    private static final List<String> EDIT = List.of("enable", "add_target", "remove_target", "add_ignore", "remove_ignore",
            "add_avoid", "remove_avoid", "stats", "guard", "unguard");
    private AddonServices s;


    @Override
    public String id() {
        return "sentinel";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("Citizens", "Sentinel");
    }

    /** Citizens is enabled before it has loaded its NPCs. */
    @Override
    public String readyEvent() {
        return "net.citizensnpcs.api.event.CitizensEnableEvent";
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() throws Exception {
        SentinelTrait.class.getField("allTargets");
        CitizensAPI.getTraitFactory().getTraitClass("sentinel");
    }

    private static NPC npc(Args a) {
        NPC n = CitizensAPI.getNPCRegistry().getById(a.integer("id"));
        if (n == null) throw ToolError.notFound("No Citizens NPC with id " + a.integer("id"));
        return n;
    }

    private static SentinelTrait trait(NPC n) {
        SentinelTrait t = n.getTraitNullable(SentinelTrait.class);
        if (t == null) throw ToolError.invalid("NPC " + n.getId() + " is not a Sentinel; use sentinel_edit action=enable first");
        return t;
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("sentinel_query")
                        .title("Sentinel: NPC combat settings")
                        .description("For a Citizens NPC with the Sentinel trait: health, damage, armor, range, attack rate, respawn time, invincibility, guarded player, and its target / ignore / avoid lists (e.g. \"monsters\", \"player:Steve\").")
                        .schema(Schema.object().req("id", Schema.integer("Citizens NPC id")))
                        .effect(Effect.READ)
                        .handler((a, ctx) -> ToolResult.of(s.sync(() -> describe(trait(npc(a)))))),
                ToolDef.builder("sentinel_edit")
                        .title("Sentinel: configure NPC")
                        .description("""
                                Makes a Citizens NPC a Sentinel guard and sets what it attacks. Actions on a Citizens NPC: enable (add the Sentinel trait); add_target / remove_target / add_ignore / \
                                remove_ignore / add_avoid / remove_avoid {value} using Sentinel's target syntax (monsters, \
                                players, npcs, zombie, player:NAME, ...); stats {health?, damage?, armor?, range?, attack_rate_ticks?, \
                                respawn_seconds?, invincible?, speed?}; guard {player}; unguard. The highest health, damage, \
                                range, attack rate, respawn time and speed are set in the module's config.yml (by default \
                                2048, 1000, 200, 2000 ticks, 86400 s, 10).""")
                        .schema(Schema.object()
                                .req("id", Schema.integer("Citizens NPC id"))
                                .req("action", Schema.enumOf("Action", EDIT))
                                .prop("value", Schema.string("Target expression"))
                                .prop("health", Schema.number(null).min(1)).prop("damage", Schema.number("-1 = automatic").min(-1))
                                .prop("armor", Schema.number(null).range(-1, 1)).prop("range", Schema.number(null).min(1))
                                .prop("attack_rate_ticks", Schema.integer(null).min(1))
                                .prop("respawn_seconds", Schema.integer("-1 = never").min(-1))
                                .prop("invincible", Schema.bool(null)).prop("speed", Schema.number(null).min(0))
                                .prop("player", Schema.string(null)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private static Map<String, Object> describe(SentinelTrait t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("health", t.health);
        m.put("damage", t.damage);
        m.put("armor", t.armor);
        m.put("range", t.range);
        m.put("attack_rate_ticks", t.attackRate);
        m.put("respawn_ticks", t.respawnTime);
        m.put("invincible", t.invincible);
        m.put("speed", t.speed);
        m.put("targets", t.allTargets.targets);
        m.put("ignores", t.allIgnores.targets);
        m.put("avoids", t.allAvoids.targets);
        UUID g = t.getGuarding();
        if (g != null) m.put("guarding", g.toString());
        return m;
    }

    /**
     * The stats limits from the module's config.yml (plugins/MMCP-Sentinel/config.yml), read per call so /mmcp reload
     * applies. Checked before any change, so a refused call changes nothing.
     */
    private void checkStats(Args a) {
        AddonConfig c = s.config();
        numberIn(a, "health", 1, c.getDouble("stats.max-health", 2048, 1, 1_000_000));
        numberIn(a, "damage", -1, c.getDouble("stats.max-damage", 1000, 0, 1_000_000));
        numberIn(a, "range", 1, c.getDouble("stats.max-range", 200, 1, 1000));
        a.intIn("attack_rate_ticks", 1, 1, c.getInt("stats.max-attack-rate-ticks", 2000, 1, 72_000));
        a.intIn("respawn_seconds", 0, -1, c.getInt("stats.max-respawn-seconds", 86_400, 1, 31_536_000));
        numberIn(a, "speed", 0, c.getDouble("stats.max-speed", 10, 0, 100));
    }

    private static void numberIn(Args a, String name, double min, double max) {
        if (!a.has(name)) return;
        double v = a.number(name);
        if (!(v >= min && v <= max)) {
            throw ToolError.invalid("'" + name + "' must be between " + num(min) + " and " + num(max) + " (got " + num(v) + ")");
        }
    }

    private static String num(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(d);
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", EDIT);
        if (action.equals("stats")) checkStats(a);
        return ToolResult.of(s.sync(() -> {
            NPC n = npc(a);
            if (n.getOwningRegistry() != CitizensAPI.getNPCRegistry()) throw ToolError.invalid("Only server NPCs, not MMCP agent bodies");
            if (action.equals("enable")) {
                return describe(n.getOrAddTrait(SentinelTrait.class));
            }
            SentinelTrait t = trait(n);
            switch (action) {
                case "add_target" -> t.addTarget(a.nonBlank("value"));
                case "remove_target" -> t.removeTarget(a.nonBlank("value"));
                case "add_ignore" -> t.addIgnore(a.nonBlank("value"));
                case "remove_ignore" -> t.removeIgnore(a.nonBlank("value"));
                case "add_avoid" -> t.addAvoid(a.nonBlank("value"));
                case "remove_avoid" -> t.removeAvoid(a.nonBlank("value"));
                case "stats" -> {
                    if (a.has("health")) t.setHealth(a.number("health"));
                    if (a.has("damage")) t.damage = a.number("damage");
                    if (a.has("armor")) t.armor = a.number("armor");
                    if (a.has("range")) t.range = a.number("range");
                    if (a.has("attack_rate_ticks")) t.attackRate = a.integer("attack_rate_ticks");
                    if (a.has("respawn_seconds")) t.respawnTime = a.integer("respawn_seconds") * 20L;
                    if (a.has("invincible")) t.setInvincible(a.bool("invincible", false));
                    if (a.has("speed")) t.speed = a.number("speed");
                }
                case "guard" -> t.setGuarding(s.player(a.string("player")).getUniqueId());
                case "unguard" -> t.setGuarding((UUID) null);
                default -> throw new IllegalStateException();
            }
            return describe(t);
        }));
    }
}
