package net.angw.mmcp.modules.squaremap;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Values;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import org.bukkit.World;
import xyz.jpenilla.squaremap.api.BukkitAdapter;
import xyz.jpenilla.squaremap.api.Key;
import xyz.jpenilla.squaremap.api.LayerProvider;
import xyz.jpenilla.squaremap.api.MapWorld;
import xyz.jpenilla.squaremap.api.Point;
import xyz.jpenilla.squaremap.api.SimpleLayerProvider;
import xyz.jpenilla.squaremap.api.Squaremap;
import xyz.jpenilla.squaremap.api.SquaremapProvider;
import xyz.jpenilla.squaremap.api.marker.Marker;
import xyz.jpenilla.squaremap.api.marker.MarkerOptions;

/**
 * squaremap: an "MMCP" layer per map world where markers (rectangle, circle, polygon, icon) can be
 * drawn. Markers live in memory (cleared on restart). Tooltip text is HTML-escaped.
 */
public final class SquaremapModule implements Addon {
    private static final Key LAYER = Key.of("mmcp");
    private static final Key PIN = Key.of("mmcp_pin");
    private static final Pattern MARKER_ID = Pattern.compile("[a-z0-9_\\-]{1,48}");

    private AddonServices s;
    private final Map<String, SimpleLayerProvider> layers = new ConcurrentHashMap<>();


    @Override
    public String id() {
        return "squaremap";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("squaremap");
    }

    @Override
    public void probe() {
        SquaremapProvider.get().mapWorlds();
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
        Squaremap api = SquaremapProvider.get();
        if (!api.iconRegistry().hasEntry(PIN)) api.iconRegistry().register(PIN, pin());
        for (MapWorld mw : api.mapWorlds()) {
            // Holds the markers only; the layer squaremap sees reads its label and options from the config.
            SimpleLayerProvider p = SimpleLayerProvider.builder("MMCP").build();
            if (mw.layerRegistry().hasEntry(LAYER)) mw.layerRegistry().unregister(LAYER);
            mw.layerRegistry().register(LAYER, new Layer(p));
            layers.put(mw.identifier().asString(), p);
        }
    }

    @Override
    public void disable() {
        try {
            for (MapWorld mw : SquaremapProvider.get().mapWorlds()) {
                if (mw.layerRegistry().hasEntry(LAYER)) mw.layerRegistry().unregister(LAYER);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // squaremap already gone
        }
        layers.clear();
    }

    /**
     * MMCP's layer as squaremap sees it: the markers of {@code markers}, with label and display options read from
     * the config each time squaremap publishes (its own thread), so /mmcp reload applies them.
     */
    private final class Layer implements LayerProvider {
        private final SimpleLayerProvider markers;

        Layer(SimpleLayerProvider markers) {
            this.markers = markers;
        }

        @Override
        public String getLabel() {
            String label = s.config().getString("layer.label", "MMCP");
            return label.isEmpty() ? "MMCP" : label;
        }

        @Override
        public boolean showControls() {
            return s.config().getBoolean("layer.show-controls", true);
        }

        @Override
        public boolean defaultHidden() {
            return s.config().getBoolean("layer.default-hidden", false);
        }

        @Override
        public int layerPriority() {
            return s.config().getInt("layer.priority", 50, 0, 10_000);
        }

        @Override
        public int zIndex() {
            return s.config().getInt("layer.z-index", 250, 0, 10_000);
        }

        @Override
        public Collection<Marker> getMarkers() {
            return markers.getMarkers();
        }
    }

    private static BufferedImage pin() {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0xE0, 0x3A, 0x3A));
        g.fillOval(2, 2, 12, 12);
        g.setColor(Color.WHITE);
        g.fillOval(6, 6, 4, 4);
        g.dispose();
        return img;
    }

    private SimpleLayerProvider layer(World w) {
        SimpleLayerProvider p = layers.get(BukkitAdapter.worldIdentifier(w).asString());
        if (p == null) throw ToolError.notFound("World " + w.getName() + " is not rendered by squaremap");
        return p;
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("squaremap_query")
                        .title("squaremap: worlds and markers")
                        .description("Lists squaremap web-map worlds and MMCP's markers. Actions: worlds (worlds rendered on the web map), markers {world?} (MMCP's markers on its 'MMCP' map layer).")
                        .schema(Schema.object().req("action", Schema.enumOf("Action", "worlds", "markers")).prop("world", Values.worldArg()))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("squaremap_edit")
                        .title("squaremap: draw markers")
                        .description("""
                                Draws on the web map's MMCP layer (in memory; cleared on restart). Actions:
                                - rectangle {id, x1, z1, x2, z2}; circle {id, x, z, radius}; polygon {id, points [[x,z],...]}; icon {id, x, z}
                                - remove {id}; clear
                                Options: tooltip (plain text, shown on hover), color (#RRGGBB), fill_opacity (0-1).""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "rectangle", "circle", "polygon", "icon", "remove", "clear"))
                                .prop("world", Values.worldArg())
                                .prop("id", Schema.string("Marker id (a-z 0-9 _ -)"))
                                .prop("x", Schema.number(null)).prop("z", Schema.number(null))
                                .prop("x1", Schema.number(null)).prop("z1", Schema.number(null))
                                .prop("x2", Schema.number(null)).prop("z2", Schema.number(null))
                                .prop("radius", Schema.number("Blocks (the server sets the max, 100000 by default)").min(1))
                                .prop("points", Schema.array(Schema.array(Schema.number(null), null).minItems(2).maxItems(2),
                                        "[[x,z], ...] (the server sets the most points, 500 by default)").minItems(3))
                                .prop("tooltip", Schema.string("The server sets the max length, 300 by default"))
                                .prop("color", Schema.string("#RRGGBB"))
                                .prop("fill_opacity", Schema.number(null).range(0, 1)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("worlds", "markers"));
        return ToolResult.of(s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            if (action.equals("worlds")) {
                List<String> ws = new ArrayList<>();
                for (MapWorld mw : SquaremapProvider.get().mapWorlds()) ws.add(mw.identifier().asString());
                m.put("worlds", ws);
            } else {
                SimpleLayerProvider p = layer(s.world(a.optString("world", null)));
                List<String> ids = new ArrayList<>();
                for (Key k : p.registeredMarkers().keySet()) ids.add(k.getKey().replaceFirst("^mmcp_", ""));
                m.put("markers", ids);
            }
            return m;
        }));
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("rectangle", "circle", "polygon", "icon", "remove", "clear"));
        return ToolResult.of(s.sync(() -> {
            SimpleLayerProvider p = layer(s.world(a.optString("world", null)));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            if (action.equals("clear")) {
                p.clearMarkers();
                return m;
            }
            String id = a.nonBlank("id").toLowerCase(Locale.ROOT);
            if (!MARKER_ID.matcher(id).matches()) throw ToolError.invalid("Marker ids are 1-48 of a-z 0-9 _ -");
            Key key = Key.of("mmcp_" + id);
            if (action.equals("remove")) {
                m.put("removed", p.removeMarker(key) != null);
                return m;
            }
            Marker marker = switch (action) {
                case "rectangle" -> Marker.rectangle(Point.of(a.number("x1"), a.number("z1")), Point.of(a.number("x2"), a.number("z2")));
                case "circle" -> {
                    double radius = a.number("radius");
                    double max = s.config().getDouble("markers.max-radius", 100_000, 1, 30_000_000);
                    if (!(radius >= 1) || radius > max) throw ToolError.invalid("'radius' must be between 1 and " + max + " (got " + radius + ")");
                    yield Marker.circle(Point.of(a.number("x"), a.number("z")), radius);
                }
                case "polygon" -> {
                    int maxPoints = s.config().getInt("markers.max-polygon-points", 500, 3, 10_000);
                    if (a.list("points").size() > maxPoints) throw ToolError.invalid("A polygon has at most " + maxPoints + " points");
                    List<Point> pts = new ArrayList<>();
                    for (Object o : a.list("points")) {
                        List<?> xy = (List<?>) o;
                        pts.add(Point.of(((Number) xy.get(0)).doubleValue(), ((Number) xy.get(1)).doubleValue()));
                    }
                    if (pts.size() < 3) throw ToolError.invalid("A polygon needs at least 3 points");
                    yield Marker.polygon(pts);
                }
                case "icon" -> Marker.icon(Point.of(a.number("x"), a.number("z")), PIN, 16);
                default -> throw new IllegalStateException();
            };
            MarkerOptions.Builder o = MarkerOptions.builder();
            if (a.has("tooltip")) {
                String tooltip = a.string("tooltip");
                int max = s.config().getInt("markers.max-tooltip-length", 300, 1, 10_000);
                if (tooltip.length() > max) throw ToolError.invalid("'tooltip' is longer than " + max + " characters");
                o.hoverTooltip(escape(tooltip));
            }
            if (a.has("color")) {
                try {
                    Color c = Color.decode(a.string("color"));
                    o.strokeColor(c).fillColor(c);
                } catch (NumberFormatException e) {
                    throw ToolError.invalid("color must be #RRGGBB");
                }
            }
            if (a.has("fill_opacity")) o.fillOpacity(a.number("fill_opacity"));
            marker.markerOptions(o);
            p.addMarker(key, marker);
            m.put("id", id);
            return m;
        }));
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
