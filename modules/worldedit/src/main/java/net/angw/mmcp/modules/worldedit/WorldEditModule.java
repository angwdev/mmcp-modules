package net.angw.mmcp.modules.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.EditSessionBuilder;
import com.sk89q.worldedit.MaxChangedBlocksException;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extension.input.ParserContext;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.function.mask.ExistingBlockMask;
import com.sk89q.worldedit.function.mask.Mask;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.function.pattern.Pattern;
import com.sk89q.worldedit.internal.registry.AbstractFactory;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.math.convolution.GaussianKernel;
import com.sk89q.worldedit.math.convolution.HeightMap;
import com.sk89q.worldedit.math.convolution.HeightMapFilter;
import com.sk89q.worldedit.math.transform.AffineTransform;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.util.Countable;
import com.sk89q.worldedit.world.block.BlockState;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Values;
import net.angw.mmcp.modules.worldedit.EditMath.Box;
import net.angw.mmcp.modules.worldedit.EditMath.Vec;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * WorldEdit / FastAsyncWorldEdit. FAWE edits run off the main thread (that is how FAWE works); stock WorldEdit edits
 * run on it. Every session has MMCP's change cap (under FAWE its own FaweLimit, see {@link Fawe}) and keeps history,
 * and MMCP keeps its own recent sessions so it can undo only its own edits. Outside {@link Fawe} only API that
 * WorldEdit 7.3+ and FAWE 2.x share is called.
 */
public final class WorldEditModule implements Addon {
    private static final List<String> QUERY = List.of("info", "schematics", "schematic", "count", "validate");
    private static final List<String> APPLY = List.of("set", "replace", "walls", "faces", "overlay", "naturalize", "smooth",
            "stack", "move", "copy", "paste", "undo");
    /** Actions on the box min..max in 'world'. */
    private static final List<String> BOX = List.of("set", "replace", "walls", "faces", "overlay", "naturalize", "smooth",
            "stack", "move", "copy");
    private static final int DEFAULT_TOP = 10;
    private static final int PREVIEW_TOP = 8;

    private record Edit(int id, String what, EditSession session, World world) {}

    /** A listed schematic's size, kept while the file is unchanged. */
    private record Listed(long modified, long bytes, String size) {}

    /** Where an action writes and the most blocks it may change; checked by both preview and apply. */
    private record Plan(Box target, long maxChanges) {}

    private AddonServices s;
    private final Deque<Edit> history = new ArrayDeque<>();
    private final AtomicInteger ids = new AtomicInteger();
    private final Map<Path, Listed> listed = new ConcurrentHashMap<>();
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
        listed.clear();
    }

    @Override
    public Map<String, Object> status() {
        return Map.of("implementation", fawe ? "FastAsyncWorldEdit" : "WorldEdit", "undoable_mmcp_edits", history.size(),
                "max_blocks", maxBlocks());
    }

    // ---- settings (read where used, so /mmcp reload applies them) ----------------------------------------------------

    private int maxBlocks() {
        long max = (long) s.blockFillMax() * s.config().getInt("limits.max-blocks-multiplier", 8, 1, 64);
        return (int) Math.min(max, Integer.MAX_VALUE);
    }

    private int limit(String key, int def, int min, int max) {
        return s.config().getInt("limits." + key, def, min, max);
    }

    private int countMax() {
        return limit("count-max-blocks", 1_000_000, 1_000, 100_000_000);
    }

    private int scanMax() {
        return limit("preview-scan-max-blocks", 250_000, 0, 10_000_000);
    }

    private int top(Args a) {
        int max = limit("palette-max-entries", 30, 1, 200);
        return a.intIn("top", Math.min(DEFAULT_TOP, max), 1, max);
    }

    private int iterations(Args a) {
        return a.intIn("iterations", 1, 1, limit("smooth-max-iterations", 10, 1, 100));
    }

    private void checkChanges(long n) {
        if (n > maxBlocks()) {
            throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "This may change up to " + n + " blocks; the limit is " + maxBlocks() + ".",
                    "Split it into smaller boxes.");
        }
    }

    // ---- WorldEdit plumbing ------------------------------------------------------------------------------------------

    private Path schematicsDir() {
        Plugin p = Bukkit.getPluginManager().getPlugin(fawe ? "FastAsyncWorldEdit" : "WorldEdit");
        return p.getDataFolder().toPath().resolve("schematics");
    }

    private File schematic(String name, boolean mustExist) {
        Path dir = schematicsDir();
        Path f = dir.resolve(EditMath.schematicFile(name)).normalize();
        if (!f.startsWith(dir)) throw ToolError.invalid("Bad schematic path");
        if (mustExist && !Files.isRegularFile(f)) {
            Path legacy = dir.resolve(name + ".schematic");
            if (!name.contains(".") && Files.isRegularFile(legacy)) return legacy.toFile();
            throw ToolError.notFound("No schematic '" + name + "'", "worldedit_query action=schematics lists them.");
        }
        return f.toFile();
    }

    /** FAWE: worker thread; stock WE: main thread. */
    private <T> T run(Callable<T> c) throws Exception {
        return fawe ? s.async(c, s.config().getLong("timeouts.fawe-ms", 120_000, 1_000, 600_000))
                : s.sync(c, s.config().getLong("timeouts.worldedit-ms", 60_000, 1_000, 600_000));
    }

    /** Masks and patterns that read blocks (#existing, !air, ...) read them through {@code extent} (the edit session). */
    private ParserContext context(com.sk89q.worldedit.world.World w, Extent extent) {
        ParserContext pc = new ParserContext();
        pc.setActor(BukkitAdapter.adapt(Bukkit.getConsoleSender()));
        pc.setWorld(w);
        pc.setExtent(extent == null ? w : extent);
        pc.setRestricted(false);
        pc.setPreferringWildcard(false);
        return pc;
    }

    private Pattern pattern(String in, com.sk89q.worldedit.world.World w, Extent extent) {
        String l = in.toLowerCase(Locale.ROOT);
        for (String word : s.config().getStringList("guard.blocked-pattern-words", List.of("command_block"))) {
            if (l.contains(word.toLowerCase(Locale.ROOT))) {
                throw new ToolError(ErrorCode.TIER_DENIED, word.equalsIgnoreCase("command_block")
                        ? "Command blocks need ADMIN." : "Patterns with '" + word + "' need ADMIN on this server.");
            }
        }
        try {
            // Through AbstractFactory: FAWE's PatternFactory redeclares parseFromInput returning Pattern, a method
            // stock WorldEdit does not have (NoSuchMethodError there); the inherited one exists in both.
            AbstractFactory<Pattern> patterns = WorldEdit.getInstance().getPatternFactory();
            return patterns.parseFromInput(in, context(w, extent));
        } catch (Exception e) {
            throw ToolError.invalid("Invalid pattern '" + in + "': " + e.getMessage());
        }
    }

    private Mask mask(String in, com.sk89q.worldedit.world.World w, Extent extent) {
        try {
            AbstractFactory<Mask> masks = WorldEdit.getInstance().getMaskFactory();
            return masks.parseFromInput(in, context(w, extent));
        } catch (Exception e) {
            throw ToolError.invalid("Invalid mask '" + in + "': " + e.getMessage());
        }
    }

    private EditSession session(com.sk89q.worldedit.world.World w) {
        return session(w, maxBlocks());
    }

    /** {@code cap} -1: no change cap (undo must restore all of an edit, even after the limit was lowered). */
    private EditSession session(com.sk89q.worldedit.world.World w, int cap) {
        EditSessionBuilder b = WorldEdit.getInstance().newEditSessionBuilder().world(w).maxBlocks(cap);
        if (fawe) Fawe.tune(b, cap);
        return b.build();
    }

    private static Vec vec(Args p) {
        return new Vec(p.integer("x"), p.integer("y"), p.integer("z"));
    }

    private static Vec vec(BlockVector3 v) {
        return new Vec(v.x(), v.y(), v.z());
    }

    private static BlockVector3 bv(Vec v) {
        return BlockVector3.at(v.x(), v.y(), v.z());
    }

    private static Box box(Args a) {
        return Box.of(vec(a.object("min")), vec(a.object("max")));
    }

    private static Box box(Clipboard c) {
        return Box.of(vec(c.getRegion().getMinimumPoint()), vec(c.getRegion().getMaximumPoint()));
    }

    private static CuboidRegion region(com.sk89q.worldedit.world.World w, Box b) {
        return new CuboidRegion(w, bv(b.min()), bv(b.max()));
    }

    private static int[][] transform(Args a) {
        return EditMath.transform(a.optInt("rotate", 0), a.optString("flip", null));
    }

    private static AffineTransform affine(int[][] m) {
        return new AffineTransform(m[0][0], m[0][1], m[0][2], 0, m[1][0], m[1][1], m[1][2], 0, m[2][0], m[2][1], m[2][2], 0);
    }

    private static String shortId(BlockState b) {
        return EditMath.shortId(b.getBlockType().id());
    }

    /**
     * Frees a clipboard. FAWE's clipboards can be backed by files (its clipboard.use-disk setting) and are Closeable;
     * stock WorldEdit's are plain objects, so this goes through AutoCloseable rather than Clipboard.close().
     */
    private static void free(Object clipboard) {
        if (clipboard instanceof AutoCloseable c) {
            try {
                c.close();
            } catch (Exception ignored) {
                // nothing more to free
            }
        }
    }

    private static Clipboard load(File f) throws Exception {
        ClipboardFormat fmt = ClipboardFormats.findByFile(f);
        if (fmt == null) throw ToolError.invalid("Unknown schematic format: " + f.getName());
        try (FileInputStream in = new FileInputStream(f); ClipboardReader r = fmt.getReader(in)) {
            return r.read();
        }
    }

    // ---- counting (compact: counts per block type, never per block) --------------------------------------------------

    /** Counts by block id in a world box: every block, or with {@code maskIn} only the matching ones. */
    private Map<String, Long> census(com.sk89q.worldedit.world.World w, Box box, String maskIn) throws Exception {
        return run(() -> {
            Map<String, Long> counts = new HashMap<>();
            try (EditSession es = session(w)) {
                CuboidRegion r = region(w, box);
                if (maskIn == null) {
                    for (Countable<BlockState> c : es.getBlockDistribution(r, false)) {
                        counts.merge(shortId(c.getID()), (long) c.getAmount(), Long::sum);
                    }
                } else {
                    Mask mk = mask(maskIn, w, es);
                    for (BlockVector3 p : r) {
                        if (mk.test(p)) counts.merge(shortId(es.getBlock(p)), 1L, Long::sum);
                    }
                }
            }
            return counts;
        });
    }

    /** Counts by block id in a clipboard, or null when it is larger than {@code max} blocks. */
    private static Map<String, Long> census(Clipboard c, long max) {
        if (box(c).volume() > max) return null;
        Map<String, Long> counts = new HashMap<>();
        for (BlockVector3 p : c.getRegion()) counts.merge(shortId(c.getBlock(p)), 1L, Long::sum);
        return counts;
    }

    private static long nonAir(Map<String, Long> counts) {
        long n = 0;
        for (var e : counts.entrySet()) if (!EditMath.isAir(e.getKey())) n += e.getValue();
        return n;
    }

    private static long total(Map<String, Long> counts) {
        long n = 0;
        for (long v : counts.values()) n += v;
        return n;
    }

    /** The most blocks a paste may change: its non-air blocks when air is skipped and the schematic was counted. */
    private static long pasteChanges(Clipboard c, Map<String, Long> counts, boolean ignoreAir) {
        return ignoreAir && counts != null ? nonAir(counts) : box(c).volume();
    }

    // ---- tools -------------------------------------------------------------------------------------------------------

    @Override
    public List<ToolDef> tools() {
        Schema pos = Schema.blockPos(null);
        return List.of(
                ToolDef.builder("worldedit_query")
                        .title("WorldEdit: query")
                        .description("""
                                Reads WorldEdit data: limits, schematics, block counts in a box. Actions:
                                - info: FAWE or WorldEdit, limits, MMCP edits that can be undone
                                - schematics {name?}: saved files as "name WxHxL (size)"; name filters
                                - schematic {name, top?}: size, origin, block palette
                                - count {min, max, world?, mask?, top?}: block palette of a box; with mask, only matching blocks
                                - validate {pattern?, mask?}: check syntax such as "50%stone,50%andesite" or "!air\"""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", QUERY))
                                .prop("name", Schema.string("Schematic name, or a filter for schematics"))
                                .prop("min", pos).prop("max", pos)
                                .prop("world", Values.worldArg())
                                .prop("pattern", Schema.string(null)).prop("mask", Schema.string(null))
                                .prop("top", Schema.integer("Palette entries (default 10)")))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("worldedit_edit")
                        .title("WorldEdit: save schematic")
                        .description("""
                                Saves the blocks in a box as a new schematic file (never overwrites). save_schematic \
                                {name, min, max, at?, world?}: at is the origin, the point a paste puts at its 'at' (default min).""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "save_schematic"))
                                .req("name", Schema.string(null)).req("min", pos).req("max", pos)
                                .prop("at", pos)
                                .prop("world", Values.worldArg()))
                        .effect(Effect.WRITE)
                        .handler(this::save),
                ToolDef.builder("worldedit_apply")
                        .title("WorldEdit: apply")
                        .description("""
                                Bulk block edits with WorldEdit: fill, replace, shapes, copy, paste, undo. DESTRUCTIVE, \
                                two-step (preview, then confirm_token).
                                Box actions take min, max (inclusive corners) and world?:
                                - set {pattern}: fill, e.g. "stone" or "70%grass_block,30%dirt"
                                - replace {mask, pattern}: only blocks matching mask, e.g. "dirt,gravel", "!air", "#existing"
                                - walls {pattern}: 4 sides; faces {pattern}: all 6 sides; overlay {pattern}: a layer on top of each column
                                - naturalize: grass, dirt, stone layers; smooth {iterations?=1, mask?}: smooth terrain heights
                                - stack {direction, count, ignore_air?=false}: repeat the box beside itself
                                - move {at, pattern?=air, ignore_air?=false}: move the box so its min corner is at 'at'; pattern fills what it leaves
                                - copy {at, to_world?, rotate?, flip?, ignore_air?=true}: copy the box so its min corner lands on 'at'
                                Other:
                                - paste {name, at, world?, rotate?, flip?, ignore_air?=true}: paste a schematic with its origin at 'at'
                                - undo {edit_id?}: undo one of MMCP's own recent edits (default: the latest)
                                rotate: 90/180/270, clockwise seen from above; flip: x, y or z, mirrored before rotating. The \
                                preview gives the target box, the most blocks that may change and, for small boxes, how many \
                                blocks match or are overwritten. Changes are capped (worldedit_query action=info); each edit \
                                returns an edit_id for undo.""")
                        .schema(s.withConfirm(Schema.object()
                                .req("action", Schema.enumOf("Action", APPLY))
                                .prop("min", pos).prop("max", pos).prop("at", pos)
                                .prop("world", Values.worldArg())
                                .prop("to_world", Schema.string("copy: target world (default: world)"))
                                .prop("pattern", Schema.string(null)).prop("mask", Schema.string(null))
                                .prop("name", Schema.string("Schematic name"))
                                .prop("rotate", Schema.integer(null)).prop("flip", Schema.enumOf(null, "x", "y", "z"))
                                .prop("direction", Schema.enumOf(null, EditMath.DIRECTIONS))
                                .prop("count", Schema.integer(null)).prop("iterations", Schema.integer(null))
                                .prop("ignore_air", Schema.bool(null))
                                .prop("edit_id", Schema.integer(null))))
                        .effect(Effect.DESTRUCTIVE)
                        .longRunning()
                        .handler(s.twoStep("worldedit_apply", this::preview, this::apply)));
    }

    // ---- worldedit_query ---------------------------------------------------------------------------------------------

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", QUERY);
        Map<String, Object> m = new LinkedHashMap<>();
        switch (action) {
            case "info" -> {
                m.putAll(status());
                Plugin p = Bukkit.getPluginManager().getPlugin(fawe ? "FastAsyncWorldEdit" : "WorldEdit");
                if (p != null) m.put("version", p.getPluginMeta().getVersion());
                m.put("count_max_blocks", countMax());
                m.put("preview_scan_max_blocks", scanMax());
                List<Map<String, Object>> edits = new ArrayList<>();
                synchronized (history) {
                    for (Edit e : history) edits.add(Map.of("edit_id", e.id(), "what", e.what()));
                }
                m.put("recent_mmcp_edits", edits);
            }
            case "schematics" -> listSchematics(a.optString("name", "").trim().toLowerCase(Locale.ROOT), m);
            case "schematic" -> {
                Clipboard c = load(schematic(a.nonBlank("name"), true));
                try {
                    Box b = box(c);
                    m.put("size", b.json().get("size"));
                    m.put("volume", b.volume());
                    m.put("origin_offset", vec(c.getOrigin()).minus(b.min()).json());
                    Map<String, Long> counts = census(c, countMax());
                    if (counts != null) {
                        m.put("non_air", nonAir(counts));
                        m.put("palette", EditMath.palette(counts, top(a)));
                    }
                } finally {
                    free(c);
                }
            }
            case "count" -> {
                World bw = s.world(a.optString("world", null));
                var w = BukkitAdapter.adapt(bw);
                Box b = box(a);
                if (b.volume() > countMax()) {
                    throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "The box has " + b.volume() + " blocks; count reads at most "
                            + countMax() + ".", "Count a smaller box.");
                }
                String maskIn = a.has("mask") ? a.string("mask") : null;
                if (maskIn != null) mask(maskIn, w, null);
                int top = top(a);
                Map<String, Long> counts = census(w, b, maskIn);
                m.put("world", bw.getName());
                m.put("volume", b.volume());
                if (maskIn != null) m.put("matching", total(counts));
                else m.put("non_air", nonAir(counts));
                m.put("palette", EditMath.palette(counts, top));
            }
            case "validate" -> {
                var w = BukkitAdapter.adapt(s.world(a.optString("world", null)));
                if (a.has("pattern")) {
                    pattern(a.string("pattern"), w, null);
                    m.put("pattern", "ok");
                }
                if (a.has("mask")) {
                    mask(a.string("mask"), w, null);
                    m.put("mask", "ok");
                }
            }
            default -> throw new IllegalStateException();
        }
        return ToolResult.of(m);
    }

    /**
     * Schematic files the tools accept, as "name WxHxL (size)". A file's dimensions are read once per version of the
     * file and only when it is below the size cap.
     */
    private void listSchematics(String filter, Map<String, Object> m) throws Exception {
        Path dir = schematicsDir();
        List<Path> files = new ArrayList<>();
        if (Files.isDirectory(dir)) {
            try (var st = Files.list(dir)) {
                st.filter(p -> {
                    String n = p.getFileName().toString();
                    return n.contains(".") && EditMath.SCHEMATIC_NAME.matcher(n).matches()
                            && (filter.isEmpty() || n.toLowerCase(Locale.ROOT).contains(filter));
                }).sorted().forEach(files::add);
            }
        }
        int max = limit("schematics-listed", 200, 1, 5_000);
        long readMax = limit("schematic-read-max-kb", 2_048, 0, 1_048_576) * 1024L;
        long readUntil = System.nanoTime() + limit("schematic-read-budget-ms", 2_000, 0, 60_000) * 1_000_000L;
        List<String> out = new ArrayList<>();
        for (Path p : files.subList(0, Math.min(max, files.size()))) {
            long bytes = Files.size(p);
            long modified = Files.getLastModifiedTime(p).toMillis();
            Listed l = listed.get(p);
            boolean current = l != null && l.modified() == modified && l.bytes() == bytes;
            if (!current && bytes <= readMax && System.nanoTime() < readUntil) {
                String dims;
                try {
                    Clipboard c = load(p.toFile());
                    try {
                        dims = (String) box(c).json().get("size");
                    } finally {
                        free(c);
                    }
                } catch (Exception e) {
                    dims = "unreadable";
                }
                l = new Listed(modified, bytes, dims);
                listed.put(p, l);
                current = true;
            }
            // No dimensions: too big to read, or not read yet (out of time; a later listing reads it).
            String kb = bytes < 1024 ? bytes + "B" : (bytes + 1023) / 1024 + "KB";
            out.add(p.getFileName() + (current ? " " + l.size() : "") + " (" + kb + ")");
        }
        m.put("schematics", out);
        if (files.size() > out.size()) m.put("more", files.size() - out.size());
    }

    // ---- worldedit_edit ----------------------------------------------------------------------------------------------

    private ToolResult save(Args a, CallContext ctx) throws Exception {
        File f = schematic(a.nonBlank("name"), false);
        if (f.exists()) throw ToolError.invalid("Schematic '" + f.getName() + "' already exists");
        World bw = s.world(a.optString("world", null));
        var w = BukkitAdapter.adapt(bw);
        Box b = box(a);
        if (b.volume() > maxBlocks()) throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "Region exceeds " + maxBlocks() + " blocks");
        Vec origin = a.has("at") ? vec(a.object("at")) : b.min();
        CuboidRegion region = region(w, b);
        run(() -> {
            BlockArrayClipboard clip = new BlockArrayClipboard(region);
            try {
                clip.setOrigin(bv(origin));
                try (EditSession es = session(w)) {
                    Operations.complete(new ForwardExtentCopy(es, region, clip, region.getMinimumPoint()));
                }
                f.getParentFile().mkdirs();
                ClipboardFormat fmt = ClipboardFormats.findByAlias("schem");
                if (fmt == null) fmt = ClipboardFormats.findByFile(f);
                try (FileOutputStream out = new FileOutputStream(f); ClipboardWriter wr = fmt.getWriter(out)) {
                    wr.write(clip);
                }
            } finally {
                free(clip);
            }
            return null;
        });
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("saved", f.getName());
        m.put("size", b.json().get("size"));
        m.put("origin_offset", origin.minus(b.min()).json());
        return ToolResult.of(m);
    }

    // ---- worldedit_apply: what an action touches ---------------------------------------------------------------------

    private Plan plan(String action, Args a, Box box) {
        return switch (action) {
            case "set", "replace", "naturalize", "smooth" -> new Plan(box, box.volume());
            case "walls" -> new Plan(box, box.walls());
            case "faces" -> new Plan(box, box.shell());
            case "overlay" -> new Plan(box, box.area());
            case "stack" -> {
                int count = a.intIn("count", 1, 1, limit("stack-max-count", 32, 1, 1_000));
                yield new Plan(EditMath.stackTarget(box, EditMath.direction(a.string("direction")), count), box.volume() * count);
            }
            // Writes the target and clears what the box leaves behind.
            case "move" -> new Plan(box.shift(vec(a.object("at")).minus(box.min())), box.volume() * 2);
            case "copy" -> new Plan(EditMath.placed(box, box.min(), vec(a.object("at")), transform(a)), box.volume());
            default -> throw new IllegalStateException(action);
        };
    }

    /** Parses everything an action takes, so a bad argument fails in the preview. */
    private void checkSyntax(String action, Args a, com.sk89q.worldedit.world.World w) {
        switch (action) {
            case "set", "walls", "faces", "overlay" -> pattern(a.string("pattern"), w, null);
            case "replace" -> {
                mask(a.string("mask"), w, null);
                pattern(a.string("pattern"), w, null);
            }
            case "smooth" -> {
                iterations(a);
                if (a.has("mask")) mask(a.string("mask"), w, null);
            }
            case "move" -> pattern(a.optString("pattern", "air"), w, null);
            default -> {
                // naturalize, stack and copy take no pattern
            }
        }
    }

    private Map<String, Object> preview(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", APPLY);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", action);
        if (BOX.contains(action)) {
            World bw = s.world(a.optString("world", null));
            var w = BukkitAdapter.adapt(bw);
            Box box = box(a);
            checkSyntax(action, a, w);
            Plan plan = plan(action, a, box);
            m.put("world", bw.getName());
            m.put("box", box.json());
            World tw = bw;
            if (action.equals("copy") && a.has("to_world")) {
                tw = s.world(a.string("to_world"));
                m.put("to_world", tw.getName());
            }
            if (!plan.target().equals(box)) m.put("target", plan.target().json());
            m.put("max_changes", plan.maxChanges());
            checkChanges(plan.maxChanges());
            // What is there now, when the box is small enough to read quickly.
            int scan = scanMax();
            if (action.equals("replace") && box.volume() <= scan) {
                m.put("matching", total(census(w, box, a.string("mask"))));
            } else if (action.equals("set") && box.volume() <= scan) {
                m.put("non_air_now", nonAir(census(w, box, null)));
            } else if (List.of("stack", "move", "copy").contains(action) && plan.target().volume() <= scan) {
                m.put("non_air_in_target", nonAir(census(BukkitAdapter.adapt(tw), plan.target(), null)));
            }
            return m;
        }
        switch (action) {
            case "paste" -> {
                World bw = s.world(a.optString("world", null));
                Clipboard c = load(schematic(a.nonBlank("name"), true));
                Box target;
                Map<String, Long> counts;
                long changes;
                try {
                    target = EditMath.placed(box(c), vec(c.getOrigin()), vec(a.object("at")), transform(a));
                    counts = census(c, scanMax());
                    changes = pasteChanges(c, counts, a.bool("ignore_air", true));
                } finally {
                    free(c);
                }
                m.put("schematic", a.string("name"));
                m.put("world", bw.getName());
                m.put("target", target.json());
                if (counts != null) {
                    m.put("non_air", nonAir(counts));
                    m.put("palette", EditMath.palette(counts, PREVIEW_TOP));
                }
                m.put("max_changes", changes);
                checkChanges(changes);
                if (target.volume() <= scanMax()) m.put("non_air_in_target", nonAir(census(BukkitAdapter.adapt(bw), target, null)));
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

    // ---- worldedit_apply: doing it -----------------------------------------------------------------------------------

    private ToolResult apply(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", APPLY);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", action);
        if (action.equals("undo")) {
            Edit e = findEdit(a);
            run(() -> {
                try (EditSession undo = session(BukkitAdapter.adapt(e.world()), -1)) {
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
        World bw = s.world(a.optString("world", null));
        World tw = action.equals("copy") && a.has("to_world") ? s.world(a.string("to_world")) : bw;
        var source = BukkitAdapter.adapt(bw);
        var target = BukkitAdapter.adapt(tw);
        String what;
        Clipboard schem = null;
        if (action.equals("paste")) {
            schem = load(schematic(a.nonBlank("name"), true));
            try {
                // The limit may have changed since the preview: check again.
                checkChanges(pasteChanges(schem, census(schem, scanMax()), a.bool("ignore_air", true)));
            } catch (RuntimeException e) {
                free(schem);
                throw e;
            }
            what = "paste " + a.string("name") + " at " + vec(a.object("at")).json().values() + " in " + bw.getName();
        } else {
            Box box = box(a);
            Plan plan = plan(action, a, box);
            checkChanges(plan.maxChanges());
            what = action + (a.has("pattern") ? " " + a.string("pattern") : "") + " " + box.json().get("size")
                    + (plan.target().equals(box) ? "" : " to " + plan.target().min().json().values()) + " in " + tw.getName();
        }
        Clipboard pasting = schem;
        // Known before the edit starts, so an edit that outlasts this call can still be named and undone.
        int id = ids.incrementAndGet();
        int changed;
        try {
            changed = run(() -> {
                // The session lives and ends on the thread that runs the edit: closing it is what flushes its
                // changes, and it is recorded there, whether or not this call is still waiting.
                EditSession es = session(target);
                boolean done = false;
                int n = 0;
                try {
                    try {
                        n = edit(action, a, es, source, pasting);
                        done = true;
                    } finally {
                        try {
                            es.close();   // FAWE writes here, so its limits can also stop the edit here
                        } finally {
                            // A failed edit that changed nothing leaves nothing to undo.
                            if (done || es.getBlockChangeCount() > 0) remember(new Edit(id, what, es, tw));
                            free(pasting);
                        }
                    }
                } catch (MaxChangedBlocksException e) {
                    throw limitError(id);
                } catch (RuntimeException e) {
                    String why = fawe ? Fawe.failure(e) : null;
                    if (why == null) throw e;
                    throw faweError(why, id);
                }
                return Math.max(n, es.getBlockChangeCount());
            });
        } catch (ToolError e) {
            if (e.code() == ErrorCode.TIMEOUT_NOT_STARTED) free(pasting);   // the edit never ran
            if (e.code() != ErrorCode.TIMEOUT_MAY_COMPLETE) throw e;
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, e.getMessage(),
                    "Once it has finished, worldedit_apply action=undo edit_id=" + id + " reverts it (worldedit_query action=info lists it).");
        }
        m.put("changed_blocks", changed);
        m.put("edit_id", id);
        m.put("undo", "worldedit_apply action=undo edit_id=" + id);
        return ToolResult.of(m);
    }

    /**
     * Runs one action in {@code es}, the target world's session ({@code source} is the box's world; they differ only
     * for a copy to another world). Returns WorldEdit's count of affected blocks.
     */
    private int edit(String action, Args a, EditSession es, com.sk89q.worldedit.world.World source, Clipboard schem) throws Exception {
        if (action.equals("paste")) return paste(new ClipboardHolder(schem), es, a);
        Box box = box(a);
        CuboidRegion r = region(source, box);
        Mask onlyBlocks = a.bool("ignore_air", false) ? new ExistingBlockMask(es) : null;
        return switch (action) {
            case "set" -> es.setBlocks((Region) r, pattern(a.string("pattern"), source, es));
            case "replace" -> es.replaceBlocks((Region) r, mask(a.string("mask"), source, es), pattern(a.string("pattern"), source, es));
            case "walls" -> es.makeCuboidWalls(r, pattern(a.string("pattern"), source, es));
            case "faces" -> es.makeCuboidFaces(r, pattern(a.string("pattern"), source, es));
            case "overlay" -> es.overlayCuboidBlocks(r, pattern(a.string("pattern"), source, es));
            case "naturalize" -> es.naturalizeCuboidBlocks(r);
            case "smooth" -> {
                // A null mask means solid blocks (both implementations); only the 3-argument constructor is in both.
                HeightMap map = new HeightMap(es, r, a.has("mask") ? mask(a.string("mask"), source, es) : null);
                yield map.applyFilter(new HeightMapFilter(new GaussianKernel(5, 1.0)), iterations(a));
            }
            // Count and direction were checked by plan(); the direction is in units of the box's size.
            case "stack" -> es.stackCuboidRegion(r, bv(EditMath.direction(a.string("direction"))), a.optInt("count", 1),
                    false, false, onlyBlocks);
            case "move" -> es.moveRegion(r, bv(vec(a.object("at")).minus(box.min())), 1, false, false, onlyBlocks,
                    pattern(a.optString("pattern", "air"), source, es));
            case "copy" -> {
                BlockArrayClipboard clip = new BlockArrayClipboard(r);
                try {
                    clip.setOrigin(r.getMinimumPoint());
                    try (EditSession from = session(source)) {
                        ForwardExtentCopy copy = new ForwardExtentCopy(from, r, clip, r.getMinimumPoint());
                        copy.setCopyingEntities(false);
                        Operations.complete(copy);
                    }
                    yield paste(new ClipboardHolder(clip), es, a);
                } finally {
                    free(clip);
                }
            }
            default -> throw new IllegalStateException(action);
        };
    }

    private int paste(ClipboardHolder holder, EditSession es, Args a) throws Exception {
        int[][] m = transform(a);
        if (!EditMath.isIdentity(m)) holder.setTransform(affine(m));
        Operations.complete(holder.createPaste(es).to(bv(vec(a.object("at")))).ignoreAirBlocks(a.bool("ignore_air", true)).build());
        return es.getBlockChangeCount();
    }

    private ToolError limitError(int id) {
        return new ToolError(ErrorCode.LIMIT_EXCEEDED, "The edit hit the block limit (" + maxBlocks() + ") and stopped part-way.",
                "What it changed until then is undone with worldedit_apply action=undo edit_id=" + id + ".");
    }

    private ToolError faweError(String why, int id) {
        if (why.equals("MAX_CHANGES")) return limitError(id);
        ErrorCode code = why.startsWith("MAX_") || why.equals("LOW_MEMORY") ? ErrorCode.LIMIT_EXCEEDED : ErrorCode.INTERNAL;
        return new ToolError(code, "FastAsyncWorldEdit stopped the edit (" + why + ").",
                "Anything it changed is undone with worldedit_apply action=undo edit_id=" + id + ".");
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
