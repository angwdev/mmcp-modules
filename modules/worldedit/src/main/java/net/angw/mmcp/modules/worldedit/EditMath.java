package net.angw.mmcp.modules.worldedit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.angw.mmcp.api.ToolError;

/** The module's arithmetic, free of WorldEdit types so it can be unit-tested: boxes, transforms, palettes. */
final class EditMath {
    static final java.util.regex.Pattern SCHEMATIC_NAME =
            java.util.regex.Pattern.compile("[A-Za-z0-9_\\-]{1,64}(\\.(schem|schematic))?");
    static final List<String> DIRECTIONS = List.of("up", "down", "north", "south", "east", "west");

    private EditMath() {}

    record Vec(int x, int y, int z) {
        Vec plus(Vec o) {
            return new Vec(x + o.x, y + o.y, z + o.z);
        }

        Vec minus(Vec o) {
            return new Vec(x - o.x, y - o.y, z - o.z);
        }

        Vec times(Vec o) {
            return new Vec(x * o.x, y * o.y, z * o.z);
        }

        Vec times(int k) {
            return new Vec(x * k, y * k, z * k);
        }

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("x", x);
            m.put("y", y);
            m.put("z", z);
            return m;
        }
    }

    /** An inclusive block box with min <= max on every axis. */
    record Box(Vec min, Vec max) {
        static Box of(Vec a, Vec b) {
            return new Box(new Vec(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.min(a.z, b.z)),
                    new Vec(Math.max(a.x, b.x), Math.max(a.y, b.y), Math.max(a.z, b.z)));
        }

        Vec size() {
            return new Vec(max.x - min.x + 1, max.y - min.y + 1, max.z - min.z + 1);
        }

        long volume() {
            Vec s = size();
            return (long) s.x * s.y * s.z;
        }

        /** Columns (x by z): the most blocks overlay can change. */
        long area() {
            Vec s = size();
            return (long) s.x * s.z;
        }

        Box shift(Vec d) {
            return new Box(min.plus(d), max.plus(d));
        }

        Box union(Box o) {
            return of(new Vec(Math.min(min.x, o.min.x), Math.min(min.y, o.min.y), Math.min(min.z, o.min.z)),
                    new Vec(Math.max(max.x, o.max.x), Math.max(max.y, o.max.y), Math.max(max.z, o.max.z)));
        }

        /** Blocks on the six faces: the most faces can change. */
        long shell() {
            Vec s = size();
            long inner = (long) Math.max(0, s.x - 2) * Math.max(0, s.y - 2) * Math.max(0, s.z - 2);
            return volume() - inner;
        }

        /** Blocks on the four vertical sides: the most walls can change. */
        long walls() {
            Vec s = size();
            long inner = (long) Math.max(0, s.x - 2) * Math.max(0, s.z - 2) * s.y;
            return volume() - inner;
        }

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("min", min.json());
            m.put("max", max.json());
            Vec s = size();
            m.put("size", s.x + "x" + s.y + "x" + s.z);
            return m;
        }
    }

    /** One step in a compass direction (north is -z, east is +x). */
    static Vec direction(String d) {
        return switch (d.toLowerCase(Locale.ROOT)) {
            case "up" -> new Vec(0, 1, 0);
            case "down" -> new Vec(0, -1, 0);
            case "north" -> new Vec(0, 0, -1);
            case "south" -> new Vec(0, 0, 1);
            case "east" -> new Vec(1, 0, 0);
            case "west" -> new Vec(-1, 0, 0);
            default -> throw ToolError.invalid("'direction' must be one of " + DIRECTIONS + " (got '" + d + "')");
        };
    }

    /** The box the {@code count} copies of {@code src} fill when stacked side by side in {@code dir} (source excluded). */
    static Box stackTarget(Box src, Vec dir, int count) {
        Vec step = dir.times(src.size());
        return src.shift(step).union(src.shift(step.times(count)));
    }

    /** 0, 90, 180 or 270 from any multiple of 90 (negative turns counter-clockwise). */
    static int quarterTurns(int degrees) {
        if (degrees % 90 != 0) throw ToolError.invalid("'rotate' must be a multiple of 90 (got " + degrees + ")");
        return Math.floorMod(degrees / 90, 4);
    }

    /**
     * The 3x3 matrix that mirrors along {@code flip} ("x", "y", "z" or null) and then turns {@code degrees} clockwise
     * seen from above (east to south). Rows give x', y', z' from x, y, z.
     */
    static int[][] transform(int degrees, String flip) {
        int[][] m = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        if (flip != null && !flip.isBlank()) {
            int axis = switch (flip.trim().toLowerCase(Locale.ROOT)) {
                case "x" -> 0;
                case "y" -> 1;
                case "z" -> 2;
                default -> throw ToolError.invalid("'flip' must be x, y or z (got '" + flip + "')");
            };
            m[axis][axis] = -1;
        }
        int[][] quarter = {{0, 0, -1}, {0, 1, 0}, {1, 0, 0}};   // x' = -z, z' = x: east -> south
        for (int i = quarterTurns(degrees); i > 0; i--) m = multiply(quarter, m);
        return m;
    }

    static boolean isIdentity(int[][] m) {
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) if (m[r][c] != (r == c ? 1 : 0)) return false;
        return true;
    }

    static Vec apply(int[][] m, Vec v) {
        return new Vec(m[0][0] * v.x + m[0][1] * v.y + m[0][2] * v.z,
                m[1][0] * v.x + m[1][1] * v.y + m[1][2] * v.z,
                m[2][0] * v.x + m[2][1] * v.y + m[2][2] * v.z);
    }

    /** Where a box lands when its {@code origin} is placed at {@code at} after the transform {@code m}. */
    static Box placed(Box clip, Vec origin, Vec at, int[][] m) {
        // A signed permutation maps opposite corners to opposite corners, so two corners give the box.
        return Box.of(apply(m, clip.min.minus(origin)).plus(at), apply(m, clip.max.minus(origin)).plus(at));
    }

    private static int[][] multiply(int[][] a, int[][] b) {
        int[][] r = new int[3][3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) r[i][j] += a[i][k] * b[k][j];
        return r;
    }

    static String shortId(String id) {
        return id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
    }

    /**
     * The {@code top} most common entries as one ordered map (most first; ties by name), with the rest summed under
     * {@code "(other N types)"}. Never one entry per block.
     */
    static Map<String, Long> palette(Map<String, Long> counts, int top) {
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()));
        Map<String, Long> out = new LinkedHashMap<>();
        long rest = 0;
        int restTypes = 0;
        for (int i = 0; i < sorted.size(); i++) {
            if (i < top) {
                out.put(sorted.get(i).getKey(), sorted.get(i).getValue());
            } else {
                rest += sorted.get(i).getValue();
                restTypes++;
            }
        }
        if (restTypes > 0) out.put("(other " + restTypes + " types)", rest);
        return out;
    }

    static boolean isAir(String shortId) {
        return shortId.equals("air") || shortId.equals("cave_air") || shortId.equals("void_air");
    }

    /** Checks a schematic name and adds .schem when it has no extension. */
    static String schematicFile(String name) {
        if (!SCHEMATIC_NAME.matcher(name).matches()) {
            throw ToolError.invalid("Schematic names are 1-64 of A-Z a-z 0-9 _ - (optionally .schem or .schematic)");
        }
        return name.contains(".") ? name : name + ".schem";
    }
}
