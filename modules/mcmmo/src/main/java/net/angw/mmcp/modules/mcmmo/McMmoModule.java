package net.angw.mmcp.modules.mcmmo;

import com.gmail.nossr50.api.ExperienceAPI;
import com.gmail.nossr50.api.PartyAPI;
import com.gmail.nossr50.datatypes.player.PlayerProfile;
import com.gmail.nossr50.datatypes.skills.PrimarySkillType;
import com.gmail.nossr50.mcMMO;
import com.gmail.nossr50.util.skills.SkillTools;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/**
 * mcMMO skills through ExperienceAPI / PartyAPI. Online players on the main thread; an offline
 * player's stored profile is loaded (and saved) on a worker, because that is a database round trip.
 */
public final class McMmoModule implements Addon {
    private record OfflineEdit(UUID id, PrimarySkillType skill) {}

    private AddonServices s;


    @Override
    public String id() {
        return "mcmmo";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("mcMMO");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        ExperienceAPI.isValidSkillType("mining");
        mcMMO.p.getSkillTools();
        mcMMO.getDatabaseManager();
        PartyAPI.isPartySystemEnabled();
    }

    private static PrimarySkillType skill(Args a) {
        String name = a.nonBlank("skill");
        PrimarySkillType sk = mcMMO.p.getSkillTools().matchSkill(name);
        if (sk == null) throw ToolError.invalid("Unknown mcMMO skill '" + name + "'");
        return sk;
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("mcmmo_query")
                        .title("mcMMO: skills")
                        .description("A player's mcMMO skill levels (every skill), power level, and party (online players). Works for offline players by stored data.")
                        .schema(Schema.object().req("player", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("mcmmo_edit")
                        .title("mcMMO: XP and levels")
                        .description("Gives mcMMO skill XP or sets a skill level. add_xp {player, skill, xp} (raw XP, online or offline) or set_level {player, skill, level}.")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "add_xp", "set_level"))
                                .req("player", Schema.string(null))
                                .req("skill", Schema.string("e.g. mining, woodcutting, swords"))
                                .prop("xp", Schema.number("Raw XP (the server sets the max, 10000000 by default)").min(1))
                                .prop("level", Schema.integer("Level (the server sets the max, 100000 by default)").min(0)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private long dbTimeoutMs() {
        return s.config().getLong("timeouts.database-ms", 15_000, 1_000, 300_000);
    }

    /** Reads mcMMO's database: worker thread only (mcMMO itself loads and saves profiles asynchronously). */
    private static PlayerProfile storedProfile(UUID id, Object name) {
        PlayerProfile prof = mcMMO.getDatabaseManager().loadPlayerProfile(id);
        if (!prof.isLoaded()) throw ToolError.notFound("mcMMO has no stored profile for " + (name != null ? name : id));
        return prof;
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        Map<String, Object> levels = new LinkedHashMap<>();
        UUID offline = s.sync(() -> {
            OfflinePlayer op = s.player(a.string("player"));
            Player p = op.getPlayer();
            m.put("player", op.getName());
            m.put("levels", levels);
            if (p == null) return op.getUniqueId();
            for (PrimarySkillType st : PrimarySkillType.values()) {
                try {
                    levels.put(st.name().toLowerCase(Locale.ROOT), ExperienceAPI.getLevel(p, st));
                } catch (RuntimeException ignored) {
                    // child skills / disabled skills throw
                }
            }
            try {
                m.put("power_level", ExperienceAPI.getPowerLevel(p));
            } catch (RuntimeException ignored) {
                // profile not loaded yet
            }
            if (PartyAPI.isPartySystemEnabled() && PartyAPI.inParty(p)) m.put("party", PartyAPI.getPartyName(p));
            return null;
        });
        if (offline != null) {
            // One profile load for every skill, instead of ExperienceAPI's one load per call.
            PlayerProfile prof = s.async(() -> storedProfile(offline, m.get("player")), dbTimeoutMs());
            int power = 0;
            for (PrimarySkillType st : PrimarySkillType.values()) {
                int level = prof.getSkillLevel(st);
                levels.put(st.name().toLowerCase(Locale.ROOT), level);
                if (!SkillTools.isChildSkill(st)) power += level;
            }
            m.put("power_level", power);
        }
        return ToolResult.of(m);
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        boolean addXp = a.action("action", List.of("add_xp", "set_level")).equals("add_xp");
        float xp = addXp ? (float) a.number("xp") : 0;
        int lvl = addXp ? 0 : a.integer("level");
        if (addXp) {
            double maxXp = s.config().getDouble("limits.max-xp", 10_000_000, 1, 1_000_000_000);
            double raw = a.number("xp");
            if (!(raw >= 1) || raw > maxXp) throw ToolError.invalid("'xp' must be between 1 and " + (long) maxXp + " (got " + raw + ")");
        } else {
            int maxLevel = s.config().getInt("limits.max-level", 100_000, 1, 10_000_000);
            if (lvl < 0 || lvl > maxLevel) throw ToolError.invalid("'level' must be between 0 and " + maxLevel + " (got " + lvl + ")");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        OfflineEdit offline = s.sync(() -> {
            OfflinePlayer op = s.player(a.string("player"));
            ctx.requireOwner(op.getUniqueId(), "skills");
            Player p = op.getPlayer();
            PrimarySkillType sk = skill(a);
            m.put("player", op.getName());
            m.put("skill", sk.name().toLowerCase(Locale.ROOT));
            if (p == null) return new OfflineEdit(op.getUniqueId(), sk);
            if (addXp) ExperienceAPI.addRawXP(p, sk.name(), xp, "UNKNOWN");
            else ExperienceAPI.setLevel(p, sk.name(), lvl);
            m.put("level", ExperienceAPI.getLevel(p, sk));
            return null;
        });
        if (offline != null) {
            m.put("level", s.async(() -> {
                // What ExperienceAPI.addRawXPOffline / setLevelOffline do, on one loaded profile.
                PlayerProfile prof = storedProfile(offline.id(), m.get("player"));
                if (addXp) prof.addXp(offline.skill(), (float) Math.floor(xp));
                else prof.modifySkill(offline.skill(), lvl);
                prof.save(false); // written here; false = a failed save is retried async, not on the server thread
                return prof.getSkillLevel(offline.skill());
            }, dbTimeoutMs()));
        }
        return ToolResult.of(m);
    }
}
