package net.angw.mmcp.modules.chunky;

import com.google.gson.Gson;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Values;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;
import org.popcraft.chunky.api.ChunkyAPI;
import org.popcraft.chunky.api.event.task.GenerationCompleteEvent;
import org.popcraft.chunky.api.event.task.GenerationProgressEvent;

/**
 * Chunky pre-generation through its ServicesManager API (progress via its event callbacks), and
 * ChunkyBorder borders (read from its borders.json; changed with fixed, validated commands because
 * it exposes no API for that).
 */
public final class ChunkyModule implements Addon {
    // ChunkyAPI cannot remove a listener, so each API instance gets one pair that forwards to the
    // live module; registering per enable() would add a pair, and pin a dead module, on every reload.
    private static final AtomicReference<ChunkyModule> CURRENT = new AtomicReference<>();
    private static WeakReference<ChunkyAPI> hooked = new WeakReference<>(null); // main thread only

    private AddonServices s;
    private final Map<String, Map<String, Object>> progress = new ConcurrentHashMap<>();


    @Override
    public String id() {
        return "chunky";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("Chunky");
    }

    private static ChunkyAPI api() {
        ChunkyAPI api = Bukkit.getServicesManager().load(ChunkyAPI.class);
        if (api == null) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "Chunky's API is not registered");
        return api;
    }

    @Override
    public void probe() {
        api().version();
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
        ChunkyAPI api = api();
        CURRENT.set(this);
        if (hooked.get() == api) return;
        api.onGenerationProgress(e -> {
            ChunkyModule m = CURRENT.get();
            if (m != null) m.onProgress(e);
        });
        api.onGenerationComplete(e -> {
            ChunkyModule m = CURRENT.get();
            if (m != null) m.onComplete(e);
        });
        hooked = new WeakReference<>(api);
    }

    @Override
    public void disable() {
        CURRENT.compareAndSet(this, null);
    }

    private void onProgress(GenerationProgressEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("chunks", e.chunks());
        m.put("percent", Values.round(e.progress()));
        m.put("rate_chunks_per_s", Values.round(e.rate()));
        m.put("eta", e.hours() + "h" + e.minutes() + "m" + e.seconds() + "s");
        m.put("complete", e.complete());
        m.put("updated", Instant.now().toString());
        progress.put(e.world(), m);
    }

    private void onComplete(GenerationCompleteEvent e) {
        progress.computeIfPresent(e.world(), (k, v) -> {
            Map<String, Object> m = new LinkedHashMap<>(v);
            m.put("complete", true);
            return m;
        });
        s.publish("chunky.complete", Map.of("world", e.world()));
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("chunky_query")
                        .title("Chunky: pre-generation and borders")
                        .description("Chunky world pre-generation progress and world borders. Actions: tasks (per world: running?, last progress — percent, chunks, rate, ETA), borders (ChunkyBorder world borders: center, radius, shape).")
                        .schema(Schema.object().req("action", Schema.enumOf("Action", "tasks", "borders")))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("chunky_edit")
                        .title("Chunky: control")
                        .description("""
                                Starts, pauses or cancels Chunky world pre-generation. Actions: start {world, center_x?=0, center_z?=0, radius, shape?=square|circle, pattern?=concentric} \
                                generates terrain in the background (heavy on CPU; watch server_status); pause / continue / cancel \
                                {world}; border_set {world, center_x, center_z, radius, shape?} and border_remove {world} \
                                (ChunkyBorder).""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "start", "pause", "continue", "cancel", "border_set", "border_remove"))
                                .req("world", Schema.string(null))
                                .prop("center_x", Schema.number(null)).prop("center_z", Schema.number(null))
                                .prop("radius", Schema.number("Blocks (the server sets the range, 16 to 100000 by default)"))
                                .prop("shape", Schema.enumOf("Shape", "square", "circle"))
                                .prop("pattern", Schema.enumOf("Pattern", "concentric", "loop", "spiral", "region")))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("tasks", "borders"));
        Map<String, Object> m = new LinkedHashMap<>();
        if (action.equals("tasks")) {
            m.put("tasks", s.sync(() -> {
                ChunkyAPI api = api();
                Map<String, Object> tasks = new LinkedHashMap<>();
                for (World w : Bukkit.getWorlds()) {
                    Map<String, Object> t = new LinkedHashMap<>();
                    t.put("running", api.isRunning(w.getName()));
                    Map<String, Object> p = progress.get(w.getName());
                    if (p != null) t.put("last_progress", p);
                    tasks.put(w.getName(), t);
                }
                return tasks;
            }));
        } else {
            Plugin cb = Bukkit.getPluginManager().getPlugin("ChunkyBorder");
            if (cb == null || !cb.isEnabled()) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "ChunkyBorder is not installed");
            Path f = cb.getDataFolder().toPath().resolve("borders.json");
            m.put("borders", Files.exists(f) ? new Gson().fromJson(Files.readString(f), Object.class) : Map.of());
        }
        return ToolResult.of(m);
    }

    /** The radius argument within the configured range (read per call, so /mmcp reload applies). */
    private double radius(Args a) {
        double r = a.number("radius");
        double min = s.config().getDouble("radius.min", 16, 1, 30_000_000);
        double max = Math.max(min, s.config().getDouble("radius.max", 100_000, 1, 30_000_000));
        if (!(r >= min && r <= max)) {
            throw ToolError.invalid("'radius' must be between " + Values.round(min) + " and " + Values.round(max) + " (got " + r + ")");
        }
        return r;
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("start", "pause", "continue", "cancel", "border_set", "border_remove"));
        return ToolResult.of(s.sync(() -> {
            World w = s.world(a.string("world"));
            String wn = w.getName();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            m.put("world", wn);
            ChunkyAPI api = api();
            switch (action) {
                case "start" -> {
                    if (api.isRunning(wn)) throw ToolError.invalid("A task is already running in " + wn);
                    double r = radius(a);
                    boolean ok = api.startTask(wn, a.optString("shape", "square"), a.optDouble("center_x", 0), a.optDouble("center_z", 0),
                            r, r, a.optString("pattern", "concentric"));
                    m.put("started", ok);
                }
                case "pause" -> m.put("ok", api.pauseTask(wn));
                case "continue" -> m.put("ok", api.continueTask(wn));
                case "cancel" -> m.put("ok", api.cancelTask(wn));
                case "border_set", "border_remove" -> {
                    Plugin cb = Bukkit.getPluginManager().getPlugin("ChunkyBorder");
                    if (cb == null || !cb.isEnabled()) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "ChunkyBorder is not installed");
                    // Fixed command lines built only from validated values (world name exists; numbers are numbers).
                    CommandSender console = Bukkit.getConsoleSender();
                    Bukkit.dispatchCommand(console, "chunky world " + wn);
                    if (action.equals("border_set")) {
                        Bukkit.dispatchCommand(console, String.format(Locale.ROOT, "chunky center %.1f %.1f", a.number("center_x"), a.number("center_z")));
                        Bukkit.dispatchCommand(console, String.format(Locale.ROOT, "chunky radius %.1f", radius(a)));
                        Bukkit.dispatchCommand(console, "chunky shape " + a.optString("shape", "square"));
                        Bukkit.dispatchCommand(console, "chunky border add");
                    } else {
                        Bukkit.dispatchCommand(console, "chunky border remove");
                    }
                    m.put("note", "Applied through ChunkyBorder's commands; check with chunky_query action=borders.");
                }
                default -> throw new IllegalStateException();
            }
            return m;
        }));
    }
}
