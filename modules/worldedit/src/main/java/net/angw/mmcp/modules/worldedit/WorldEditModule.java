package net.angw.mmcp.modules.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.MaxChangedBlocksException;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extension.input.ParserContext;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.function.mask.Mask;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.function.pattern.Pattern;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.session.ClipboardHolder;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.bukkit.plugin.Plugin;

/**
 * WorldEdit / FastAsyncWorldEdit. FAWE edits run off the main thread (that is how FAWE works);
 * stock WorldEdit edits run on it. Every session has an explicit block limit and fast mode off.
 * MMCP keeps its own recent sessions so it can undo only its own edits.
 */
public final class WorldEditModule implements Addon {
    private static final List<String> APPLY = List.of("set", "replace", "paste", "undo");
    // Fully qualified: Pattern here is WorldEdit's block pattern.
    private static final java.util.regex.Pattern SCHEMATIC_NAME =
            java.util.regex.Pattern.compile("[A-Za-z0-9_\\-]{1,64}(\\.(schem|schematic))?");

    private record Edit(int id, String what, EditSession session, World world) {}

    private AddonServices s;
    private final Deque<Edit> history = new ArrayDeque<>();
    private final AtomicInteger ids = new AtomicInteger();
    private volatile boolean fawe;


    @Override
    public String id() {
        return "worldedit";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("WorldEdit");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        WorldEdit we = WorldEdit.getInstance();
        we.getPatternFactory();
        we.getMaskFactory();
        Plugin f = Bukkit.getPluginManager().getPlugin("FastAsyncWorldEdit");
        fawe = f != null && f.isEnabled();
    }

    @Override
    public void disable() {
        synchronized (history) {
            history.clear();
        }
    }

    @Override
    public Map<String, Object> status() {
        return Map.of("implementation", fawe ? "FastAsyncWorldEdit" : "WorldEdit", "undoable_mmcp_edits", history.size(),
                "max_blocks", maxBlocks());
    }

    private int maxBlocks() {
        long max = (long) s.blockFillMax() * s.config().getInt("limits.max-blocks-multiplier", 8, 1, 64);
        return (int) Math.min(max, Integer.MAX_VALUE);
    }

    private Path schematicsDir() {
        Plugin p = Bukkit.getPluginManager().getPlugin(fawe ? "FastAsyncWorldEdit" : "WorldEdit");
        return p.getDataFolder().toPath().resolve("schematics");
    }

    private File schematic(String name, boolean mustExist) {
        if (!SCHEMATIC_NAME.matcher(name).matches()) throw ToolError.invalid("Schematic names are 1-64 of A-Z a-z 0-9 _ -");
        Path dir = schematicsDir();
        String base = name.contains(".") ? name : name + ".schem";
        Path f = dir.resolve(base).normalize();
        if (!f.startsWith(dir)) throw ToolError.invalid("Bad schematic path");
        if (mustExist && !Files.isRegularFile(f)) {
            Path legacy = dir.resolve(name + ".schematic");
            if (Files.isRegularFile(legacy)) return legacy.toFile();
            throw ToolError.notFound("No schematic '" + name + "'", "worldedit_query action=schematics lists them.");
        }
        return f.toFile();
    }

    /** FAWE: worker thread; stock WE: main thread. */
    private <T> T run(Callable<T> c) throws Exception {
        return fawe ? s.async(c, s.config().getLong("timeouts.fawe-ms", 120_000, 1_000, 600_000))
                : s.sync(c, s.config().getLong("timeouts.worldedit-ms", 60_000, 1_000, 600_000));
    }

    private ParserContext context(com.sk89q.worldedit.world.World w) {
        ParserContext pc = new ParserContext();
        pc.setActor(BukkitAdapter.adapt(Bukkit.getConsoleSender()));
        pc.setWorld(w);
        pc.setRestricted(false);
        pc.setPreferringWildcard(false);
        return pc;
    }

    private Pattern pattern(String in, com.sk89q.worldedit.world.World w) {
        String l = in.toLowerCase(Locale.ROOT);
        for (String word : s.config().getStringList("guard.blocked-pattern-words", List.of("command_block"))) {
            if (l.contains(word.toLowerCase(Locale.ROOT))) {
                throw new ToolError(ErrorCode.TIER_DENIED, word.equalsIgnoreCase("command_block")
                        ? "Command blocks need ADMIN." : "Patterns with '" + word + "' need ADMIN on this server.");
            }
        }
        try {
            return WorldEdit.getInstance().getPatternFactory().parseFromInput(in, context(w));
        } catch (Exception e) {
            throw ToolError.invalid("Invalid pattern '" + in + "': " + e.getMessage());
        }
    }

    private Mask mask(String in, com.sk89q.worldedit.world.World w) {
        try {
            return WorldEdit.getInstance().getMaskFactory().parseFromInput(in, context(w));
        } catch (Exception e) {
            throw ToolError.invalid("Invalid mask '" + in + "': " + e.getMessage());
        }
    }

    private EditSession session(com.sk89q.worldedit.world.World w) {
        return WorldEdit.getInstance().newEditSessionBuilder().world(w).maxBlocks(maxBlocks()).fastMode(false).build();
    }

    private static BlockVector3 vec(Args p) {
        return BlockVector3.at(p.integer("x"), p.integer("y"), p.integer("z"));
    }

    @Override
    public List<ToolDef> tools() {
        Schema pos = Schema.blockPos(null);
        return List.of(
                ToolDef.builder("worldedit_query")
                        .title("WorldEdit: query")
                        .description("""
                                Actions: info (FAWE or WorldEdit, limits, MMCP edits that can be undone), schematics (saved \
                                schematic files), schematic {name} (size and origin), validate {pattern?, mask?} (check \
                                WorldEdit syntax such as "50%stone,50%andesite" or "!air").""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "info", "schematics", "schematic", "validate"))
                                .prop("name", Schema.string("Schematic name"))
                                .prop("pattern", Schema.string(null)).prop("mask", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("worldedit_edit")
                        .title("WorldEdit: save schematic")
                        .description("Copies the box min..max into a new schematic file (never overwrites an existing one).")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "save_schematic"))
                                .req("name", Schema.string(null)).req("min", pos).req("max", pos)
                                .prop("world", Values.worldArg()))
                        .effect(Effect.WRITE)
                        .handler(this::save),
                ToolDef.builder("worldedit_apply")
                        .title("WorldEdit: apply")
                        .description("""
                                Bulk edits with WorldEdit syntax. DESTRUCTIVE, two-step (preview, then confirm_token):
                                - set {min, max, pattern}: fill the box, e.g. pattern "stone" or "70%grass_block,30%dirt"
                                - replace {min, max, mask, pattern}: only blocks matching mask, e.g. mask "dirt,gravel"
                                - paste {name, at, ignore_air?=true}: paste a schematic with its origin at 'at'
                                - undo {edit_id?}: undo one of MMCP's own recent edits (default: the latest)
                                Limited to a set number of changed blocks (worldedit_query action=info shows it); logged by CoreProtect if it logs WorldEdit.""")
                        .schema(s.withConfirm(Schema.object()
                                .req("action", Schema.enumOf("Action", APPLY))
                                .prop("min", pos).prop("max", pos).prop("at", pos)
                                .prop("world", Values.worldArg())
                                .prop("pattern", Schema.string(null)).prop("mask", Schema.string(null))
                                .prop("name", Schema.string("Schematic name"))
                                .prop("ignore_air", Schema.bool(null))
                                .prop("edit_id", Schema.integer(null))))
                        .effect(Effect.DESTRUCTIVE)
                        .longRunning()
                        .handler(s.twoStep("worldedit_apply", this::preview, this::apply)));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("info", "schematics", "schematic", "validate"));
        Map<String, Object> m = new LinkedHashMap<>();
        switch (action) {
            case "info" -> {
                m.putAll(status());
                List<Map<String, Object>> edits = new ArrayList<>();
                synchronized (history) {
                    for (Edit e : history) edits.add(Map.of("edit_id", e.id(), "what", e.what()));
                }
                m.put("recent_mmcp_edits", edits);
            }
            case "schematics" -> {
                Path dir = schematicsDir();
                List<String> names = new ArrayList<>();
                if (Files.isDirectory(dir)) {
                    try (var st = Files.list(dir)) {
                        st.filter(p -> p.toString().endsWith(".schem") || p.toString().endsWith(".schematic"))
                                .map(p -> p.getFileName().toString()).sorted().forEach(names::add);
                    }
                }
                m.put("schematics", names);
            }
            case "schematic" -> {
                Clipboard c = load(schematic(a.nonBlank("name"), true));
                BlockVector3 d = c.getDimensions();
                m.put("size", Map.of("x", d.x(), "y", d.y(), "z", d.z()));
                m.put("volume", (long) d.x() * d.y() * d.z());
                BlockVector3 off = c.getOrigin().subtract(c.getMinimumPoint());
                m.put("origin_offset", Map.of("x", off.x(), "y", off.y(), "z", off.z()));
            }
            case "validate" -> {
                var w = BukkitAdapter.adapt(Bukkit.getWorlds().getFirst());
                if (a.has("pattern")) {
                    pattern(a.string("pattern"), w);
                    m.put("pattern", "ok");
                }
                if (a.has("mask")) {
                    mask(a.string("mask"), w);
                    m.put("mask", "ok");
                }
            }
            default -> throw new IllegalStateException();
        }
        return ToolResult.of(m);
    }

    private static Clipboard load(File f) throws Exception {
        ClipboardFormat fmt = ClipboardFormats.findByFile(f);
        if (fmt == null) throw ToolError.invalid("Unknown schematic format: " + f.getName());
        try (FileInputStream in = new FileInputStream(f); ClipboardReader r = fmt.getReader(in)) {
            return r.read();
        }
    }

    private ToolResult save(Args a, CallContext ctx) throws Exception {
        File f = schematic(a.nonBlank("name"), false);
        if (f.exists()) throw ToolError.invalid("Schematic '" + f.getName() + "' already exists");
        World bw = s.sync(() -> s.world(a.optString("world", null)));
        var w = BukkitAdapter.adapt(bw);
        CuboidRegion region = new CuboidRegion(w, vec(a.object("min")), vec(a.object("max")));
        if (region.getVolume() > maxBlocks()) throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "Region exceeds " + maxBlocks() + " blocks");
        long n = run(() -> {
            BlockArrayClipboard clip = new BlockArrayClipboard(region);
            clip.setOrigin(region.getMinimumPoint());
            try (EditSession es = session(w)) {
                ForwardExtentCopy copy = new ForwardExtentCopy(es, region, clip, region.getMinimumPoint());
                Operations.complete(copy);
            }
            f.getParentFile().mkdirs();
            ClipboardFormat fmt = ClipboardFormats.findByAlias("schem");
            if (fmt == null) fmt = ClipboardFormats.findByFile(f);
            try (FileOutputStream out = new FileOutputStream(f); ClipboardWriter wr = fmt.getWriter(out)) {
                wr.write(clip);
            }
            return region.getVolume();
        });
        return ToolResult.of(Map.of("saved", f.getName(), "volume", n));
    }

    private Map<String, Object> preview(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", APPLY);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", action);
        switch (action) {
            case "set", "replace" -> {
                World bw = s.sync(() -> s.world(a.optString("world", null)));
                var w = BukkitAdapter.adapt(bw);
                CuboidRegion r = new CuboidRegion(w, vec(a.object("min")), vec(a.object("max")));
                pattern(a.string("pattern"), w);
                if (action.equals("replace")) mask(a.string("mask"), w);
                m.put("world", bw.getName());
                m.put("volume", r.getVolume());
                if (r.getVolume() > maxBlocks()) throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "Region exceeds " + maxBlocks() + " blocks");
                m.put("pattern", a.string("pattern"));
                if (action.equals("replace")) m.put("mask", a.string("mask"));
            }
            case "paste" -> {
                Clipboard c = load(schematic(a.nonBlank("name"), true));
                BlockVector3 d = c.getDimensions();
                m.put("schematic", a.string("name"));
                m.put("size", Map.of("x", d.x(), "y", d.y(), "z", d.z()));
                m.put("at", a.object("at").raw());
                if ((long) d.x() * d.y() * d.z() > maxBlocks()) throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "Schematic exceeds " + maxBlocks() + " blocks");
            }
            case "undo" -> {
                Edit e = findEdit(a);
                m.put("undo", Map.of("edit_id", e.id(), "what", e.what(), "changed_blocks", e.session().getBlockChangeCount()));
            }
            default -> throw new IllegalStateException();
        }
        return m;
    }

    private Edit findEdit(Args a) {
        synchronized (history) {
            if (history.isEmpty()) throw ToolError.notFound("MMCP has no recent WorldEdit edits to undo");
            if (!a.has("edit_id")) return history.peekLast();
            int id = a.integer("edit_id");
            for (Edit e : history) if (e.id() == id) return e;
        }
        throw ToolError.notFound("No recent MMCP edit " + a.integer("edit_id"));
    }

    private ToolResult apply(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", APPLY);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", action);
        if (action.equals("undo")) {
            Edit e = findEdit(a);
            run(() -> {
                try (EditSession undo = session(BukkitAdapter.adapt(e.world()))) {
                    e.session().undo(undo);
                }
                return null;
            });
            synchronized (history) {
                history.remove(e);
            }
            m.put("undone", e.id());
            return ToolResult.of(m);
        }
        World bw = s.sync(() -> action.equals("paste") && !a.has("world") ? Bukkit.getWorlds().getFirst() : s.world(a.optString("world", null)));
        var w = BukkitAdapter.adapt(bw);
        String what = action + " " + (action.equals("paste") ? a.string("name") : a.string("pattern")) + " in " + bw.getName();
        // Known before the edit starts, so an edit that outlasts this call can still be named and undone.
        int id = ids.incrementAndGet();
        int changed;
        try {
            changed = run(() -> {
                // The session lives and ends on the thread that runs the edit: closing it is what flushes
                // its changes, and it is recorded there, whether or not this call is still waiting.
                EditSession es = session(w);
                boolean done = false;
                try {
                    int n = switch (action) {
                        case "set" -> {
                            CuboidRegion r = new CuboidRegion(w, vec(a.object("min")), vec(a.object("max")));
                            yield es.setBlocks((Region) r, pattern(a.string("pattern"), w));
                        }
                        case "replace" -> {
                            CuboidRegion r = new CuboidRegion(w, vec(a.object("min")), vec(a.object("max")));
                            yield es.replaceBlocks((Region) r, mask(a.string("mask"), w), pattern(a.string("pattern"), w));
                        }
                        case "paste" -> {
                            Clipboard c = load(schematic(a.nonBlank("name"), true));
                            Operation op = new ClipboardHolder(c).createPaste(es).to(vec(a.object("at")))
                                    .ignoreAirBlocks(a.bool("ignore_air", true)).build();
                            Operations.complete(op);
                            yield es.getBlockChangeCount();
                        }
                        default -> throw new IllegalStateException();
                    };
                    done = true;
                    return n;
                } catch (MaxChangedBlocksException e) {
                    throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "The edit hit the block limit (" + maxBlocks() + ") and stopped part-way.",
                            "What it changed until then is undone with worldedit_apply action=undo edit_id=" + id + ".");
                } finally {
                    es.close();
                    // A failed edit that changed nothing leaves nothing to undo.
                    if (done || es.getBlockChangeCount() > 0) remember(new Edit(id, what, es, bw));
                }
            });
        } catch (ToolError e) {
            if (e.code() != ErrorCode.TIMEOUT_MAY_COMPLETE) throw e;
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, e.getMessage(),
                    "Once it has finished, worldedit_apply action=undo edit_id=" + id + " reverts it (worldedit_query action=info lists it).");
        }
        m.put("changed_blocks", changed);
        m.put("edit_id", id);
        m.put("undo", "worldedit_apply action=undo edit_id=" + id);
        return ToolResult.of(m);
    }

    /** Any thread. Keeps the edit among the recent ones that can be undone. */
    private void remember(Edit edit) {
        synchronized (history) {
            history.addLast(edit);
            int size = s.config().getInt("history.size", 10, 1, 100);
            while (history.size() > size) history.removeFirst();
        }
    }
}
