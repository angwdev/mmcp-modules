package net.angw.mmcp.modules.decentholograms;

import eu.decentsoftware.holograms.api.DHAPI;
import eu.decentsoftware.holograms.api.holograms.Hologram;
import eu.decentsoftware.holograms.api.holograms.HologramLine;
import eu.decentsoftware.holograms.api.holograms.HologramPage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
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
import net.angw.mmcp.api.Untrusted;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/** DecentHolograms via DHAPI, main thread. Lines only — click actions run commands (ADMIN) and are not offered. */
public final class DecentHologramsModule implements Addon {
    private static final List<String> EDIT = List.of("create", "move", "set_lines", "delete");
    private static final Pattern HOLOGRAM_NAME = Pattern.compile("[A-Za-z0-9_\\-]{1,64}");
    private AddonServices s;


    @Override
    public String id() {
        return "decentholograms";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("DecentHolograms");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        Hologram.getCachedHologramNames();
    }

    private static Hologram holo(String name) {
        Hologram h = DHAPI.getHologram(name);
        if (h == null) throw ToolError.notFound("No hologram '" + name + "'", "decentholograms_query action=list");
        return h;
    }

    @Override
    public List<ToolDef> tools() {
        Schema loc = Schema.object().req("x", Schema.number(null)).req("y", Schema.number(null)).req("z", Schema.number(null))
                .prop("world", Schema.string(null)).asSchema();
        return List.of(
                ToolDef.builder("decentholograms_query")
                        .title("Holograms: list / get")
                        .description("Lists and reads DecentHolograms floating-text holograms. Actions: list (names and locations), get {name} (location, pages and their lines; untrusted). Line syntax: plain text with & colors, #ICON: <item>, #HEAD: <player>.")
                        .schema(Schema.object().req("action", Schema.enumOf("Action", "list", "get")).prop("name", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("decentholograms_edit")
                        .title("Holograms: edit")
                        .description("""
                                Creates, moves, edits and deletes DecentHolograms holograms. Actions: create {name, location, lines[]}; move {name, location}; set_lines {name, lines[], page?=0}; \
                                delete {name} (returns its lines and location so it can be recreated). Saved to DecentHolograms' \
                                files. Click actions need ADMIN (command_run /dh).""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", EDIT))
                                .req("name", Schema.string(null))
                                .prop("location", loc)
                                .prop("lines", Schema.array(Schema.string(null), "The server sets the most lines and line length: 32 and 512 by default"))
                                .prop("page", Schema.integer(null).min(0)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("list", "get"));
        return ToolResult.of(s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            if (action.equals("list")) {
                List<Map<String, Object>> list = new ArrayList<>();
                for (Hologram h : Hologram.getCachedHolograms()) {
                    Map<String, Object> e = new LinkedHashMap<>();
                    e.put("name", h.getName());
                    e.put("location", Values.pos(h.getLocation()));
                    list.add(e);
                }
                m.put("holograms", list);
                return m;
            }
            return describe(holo(a.nonBlank("name")));
        }));
    }

    private static Map<String, Object> describe(Hologram h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", h.getName());
        m.put("location", Values.pos(h.getLocation()));
        List<Object> pages = new ArrayList<>();
        for (HologramPage p : h.getPages()) {
            StringBuilder sb = new StringBuilder();
            for (HologramLine l : p.getLines()) sb.append(l.getContent()).append('\n');
            pages.add(Untrusted.wrap("hologram", sb.toString().stripTrailing()));
        }
        m.put("pages", pages);
        return m;
    }

    private Location location(Args a) {
        Args l = a.object("location");
        World w = l.has("world") ? s.world(l.string("world")) : Bukkit.getWorlds().getFirst();
        return new Location(w, l.number("x"), l.number("y"), l.number("z"));
    }

    private List<String> lines(Args a) {
        List<String> ls = a.stringList("lines");
        int maxLines = s.config().getInt("lines.max-lines", 32, 1, 1000);
        int maxLength = s.config().getInt("lines.max-length", 512, 1, 10_000);
        if (ls.size() > maxLines) throw ToolError.invalid("At most " + maxLines + " lines (got " + ls.size() + ")");
        for (String l : ls) {
            if (l.length() > maxLength) throw ToolError.invalid("Lines are at most " + maxLength + " characters");
            String low = l.toLowerCase(Locale.ROOT);
            if (low.contains("run_command") || low.startsWith("#command")) {
                throw new ToolError(ErrorCode.TIER_DENIED, "Lines that run commands need ADMIN.");
            }
        }
        return ls;
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", EDIT);
        String name = a.nonBlank("name");
        if (!HOLOGRAM_NAME.matcher(name).matches()) throw ToolError.invalid("Hologram names are 1-64 of A-Z a-z 0-9 _ -");
        return ToolResult.of(s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            switch (action) {
                case "create" -> {
                    if (DHAPI.getHologram(name) != null) throw ToolError.invalid("Hologram '" + name + "' exists");
                    Hologram h = DHAPI.createHologram(name, location(a), true, lines(a));
                    m.put("hologram", describe(h));
                }
                case "move" -> {
                    Hologram h = holo(name);
                    DHAPI.moveHologram(h, location(a));
                    h.save();
                    m.put("hologram", describe(h));
                }
                case "set_lines" -> {
                    Hologram h = holo(name);
                    DHAPI.setHologramLines(h, a.optInt("page", 0), lines(a));
                    h.save();
                    m.put("hologram", describe(h));
                }
                case "delete" -> {
                    Hologram h = holo(name);
                    m.put("deleted", describe(h));
                    DHAPI.removeHologram(name);
                }
                default -> throw new IllegalStateException();
            }
            return m;
        }));
    }
}
