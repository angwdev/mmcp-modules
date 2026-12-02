package net.angw.mmcp.modules.jobs;

import com.gamingmesh.jobs.Jobs;
import com.gamingmesh.jobs.container.Job;
import com.gamingmesh.jobs.container.JobProgression;
import com.gamingmesh.jobs.container.JobsPlayer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

/** Jobs Reborn (needs CMILib). API read from the jar (its wiki documents little). Main thread. No boost API. */
public final class JobsModule implements Addon {
    private AddonServices s;


    @Override
    public String id() {
        return "jobs";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("Jobs", "CMILib");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        Jobs.getJobs();
        Jobs.getPlayerManager();
    }

    @Override
    public Map<String, Object> status() {
        return Map.of("boosts", "not exposed by Jobs' API (use command_search plugin=Jobs)");
    }

    private static Job job(Args a) {
        Job j = Jobs.getJob(a.nonBlank("job"));
        if (j == null) throw ToolError.notFound("No job '" + a.string("job") + "'", "jobs_query without player lists jobs.");
        return j;
    }

    private JobsPlayer jp(Args a) {
        OfflinePlayer op = s.player(a.string("player"));
        JobsPlayer p = Jobs.getPlayerManager().getJobsPlayer(op.getUniqueId());
        if (p == null) throw ToolError.notFound("Jobs has no data loaded for " + op.getName());
        return p;
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("jobs_query")
                        .title("Jobs: jobs and progress")
                        .description("Without player: all jobs (name, max level, max slots). With player: their jobs (level, XP / XP to next level), total levels and points.")
                        .schema(Schema.object().prop("player", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("jobs_edit")
                        .title("Jobs: change a player's jobs")
                        .description("Changes a player's Jobs Reborn jobs and levels. Actions: join / leave {player, job}; promote / demote {player, job, levels?=1}; add_xp {player, job, xp}.")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "join", "leave", "promote", "demote", "add_xp"))
                                .req("player", Schema.string(null))
                                .req("job", Schema.string(null))
                                .prop("levels", Schema.integer("Levels (the server sets the max, 1000 by default)").min(1))
                                .prop("xp", Schema.number("XP (the server sets the max, 1e9 by default)").min(0.01)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        return ToolResult.of(s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            if (!a.has("player")) {
                List<Map<String, Object>> list = new ArrayList<>();
                for (Job j : Jobs.getJobs()) {
                    Map<String, Object> e = new LinkedHashMap<>();
                    e.put("name", j.getName());
                    e.put("max_level", j.getMaxLevel());
                    e.put("max_slots", j.getMaxSlots());
                    list.add(e);
                }
                m.put("jobs", list);
                return m;
            }
            JobsPlayer p = jp(a);
            m.put("player", p.getName());
            List<Map<String, Object>> jobs = new ArrayList<>();
            for (JobProgression pr : p.getJobProgression()) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("job", pr.getJob().getName());
                e.put("level", pr.getLevel());
                e.put("xp", Math.round(pr.getExperience() * 100) / 100.0);
                e.put("xp_to_next", pr.getMaxExperience());
                jobs.add(e);
            }
            m.put("jobs", jobs);
            m.put("total_levels", p.getTotalLevels());
            if (p.getPointsData() != null) m.put("points", p.getPointsData().getCurrentPoints());
            return m;
        }));
    }

    /** The levels argument within the configured limit (read per call, so /mmcp reload applies). */
    private int levels(Args a) {
        return a.intIn("levels", 1, 1, s.config().getInt("limits.max-levels", 1000, 1, 1_000_000));
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("join", "leave", "promote", "demote", "add_xp"));
        return ToolResult.of(s.sync(() -> {
            JobsPlayer p = jp(a);
            ctx.requireOwner(p.getUniqueId(), "jobs");
            Job j = job(a);
            var pm = Jobs.getPlayerManager();
            switch (action) {
                case "join" -> {
                    if (p.isInJob(j)) throw ToolError.invalid(p.getName() + " already has " + j.getName());
                    pm.joinJob(p, j);
                }
                case "leave" -> {
                    if (!pm.leaveJob(p, j)) throw ToolError.invalid(p.getName() + " does not have " + j.getName());
                }
                case "promote" -> pm.promoteJob(p, j, levels(a));
                case "demote" -> pm.demoteJob(p, j, levels(a));
                case "add_xp" -> {
                    if (!p.isInJob(j)) throw ToolError.invalid(p.getName() + " does not have " + j.getName());
                    double xp = a.number("xp");
                    double max = s.config().getDouble("limits.max-xp", 1e9, 1, 1e12);
                    if (!(xp >= 0.01) || xp > max) throw ToolError.invalid("'xp' must be between 0.01 and " + max + " (got " + xp + ")");
                    pm.addExperience(p, j, xp);
                }
                default -> throw new IllegalStateException();
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            m.put("player", p.getName());
            m.put("job", j.getName());
            for (JobProgression pr : p.getJobProgression()) {
                if (pr.getJob() == j) m.put("level", pr.getLevel());
            }
            return m;
        }));
    }
}
