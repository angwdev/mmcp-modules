package net.angw.mmcp.modules.worldguard;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;

/** Arithmetic and argument shapes for region bounds and names; no WorldGuard types, so it is unit-tested. */
final class Shapes {
    private Shapes() {
    }

    /**
     * The y range of a new region: the world's whole height with {@code full}, else {@code yMin}/{@code yMax} where
     * given and the defaults otherwise; swapped if reversed and clamped to the world's height.
     *
     * @return {min, max}
     */
    static int[] yRange(Integer yMin, Integer yMax, boolean full, int defMin, int defMax, int worldMin, int worldMax) {
        if (full) return new int[] {worldMin, worldMax};
        int lo = yMin != null ? yMin : defMin;
        int hi = yMax != null ? yMax : defMax;
        if (lo > hi) {
            int t = lo;
            lo = hi;
            hi = t;
        }
        return new int[] {clamp(lo, worldMin, worldMax), clamp(hi, worldMin, worldMax)};
    }

    /** Distance from a block to a box (0 inside it). */
    static double boxDistance(int x, int y, int z, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        double dx = Math.max(0, Math.max(minX - x, x - maxX));
        double dy = Math.max(0, Math.max(minY - y, y - maxY));
        double dz = Math.max(0, Math.max(minZ - z, z - maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** A comma-separated list of names, trimmed, blanks and repeats dropped; LIMIT_EXCEEDED beyond {@code max}. */
    static List<String> names(String csv, int max, String what) {
        if (csv == null) return List.of();
        Set<String> out = new LinkedHashSet<>();
        for (String part : csv.split(",")) {
            String t = part.trim();
            if (!t.isEmpty()) out.add(t);
        }
        if (out.size() > max) {
            throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "At most " + max + " " + what + " per call (got " + out.size() + ")",
                    "edit.max-names in the module's config.yml");
        }
        return new ArrayList<>(out);
    }

    /** A file-name-safe form of a world or region id (region ids may hold '/', ',', '\'' and '+'). */
    static String fileName(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            b.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' ? c : '_');
        }
        String out = b.toString();
        return out.isEmpty() || out.startsWith(".") ? "_" + out : out;
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
