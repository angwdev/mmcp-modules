package net.angw.mmcp.modules.worldguard;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Flag value types, their input syntax and "did you mean" names; no WorldGuard types, so it is unit-tested. */
final class FlagSyntax {
    private FlagSyntax() {
    }

    /** Input syntax by {@link #typeKey}; the same as WorldGuard's /rg flag. */
    static final Map<String, String> SYNTAX = Map.ofEntries(
            Map.entry("state", "allow|deny"),
            Map.entry("boolean", "true|false"),
            Map.entry("string", "text (& colour codes allowed)"),
            Map.entry("command", "a command line"),
            Map.entry("integer", "whole number"),
            Map.entry("double", "number"),
            Map.entry("location", "x,y,z[,yaw,pitch] in the region's world"),
            Map.entry("vector", "x,y,z"),
            Map.entry("set", "comma-separated values"),
            Map.entry("regiongroup", "members|owners|nonmembers|nonowners|all|none"),
            Map.entry("entitytype", "entity id, e.g. zombie"),
            Map.entry("gamemodetype", "survival|creative|adventure|spectator"),
            Map.entry("weathertype", "clear|rain|thunder_storm"),
            Map.entry("enum", "one of the flag's names"),
            Map.entry("registry", "a registry id, e.g. minecraft:..."),
            Map.entry("timestamp", "date and time (ISO-8601) or 'now'"),
            Map.entry("uuid", "a UUID"),
            Map.entry("map", "not settable here; use /rg flag"));

    /**
     * The type key of a flag class: the simple name of the nearest WorldGuard flag class it extends, lower case,
     * without "Flag" ({@code StateFlag} and {@code BuildFlag} are "state", {@code CommandStringFlag} is "command").
     */
    static String typeKey(String simpleName) {
        String n = simpleName.endsWith("Flag") ? simpleName.substring(0, simpleName.length() - 4) : simpleName;
        n = n.toLowerCase(Locale.ROOT);
        return switch (n) {
            case "build" -> "state";
            case "commandstring" -> "command";
            case "" -> "flag";
            default -> n;
        };
    }

    static String syntax(String typeKey) {
        return SYNTAX.getOrDefault(typeKey, "see the flag's documentation");
    }

    /** Up to {@code max} known names close to {@code name}: containing it or it containing them, else a typo away. */
    static List<String> similar(String name, Collection<String> known, int max) {
        String q = name.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String k : known) {
            String kl = k.toLowerCase(Locale.ROOT);
            if (q.length() >= 3 && (kl.contains(q) || q.contains(kl))) out.add(k);
            else if (distance(q, kl) <= Math.max(1, q.length() / 4)) out.add(k);
        }
        out.sort(Comparator.comparingInt((String k) -> distance(q, k.toLowerCase(Locale.ROOT))).thenComparing(k -> k));
        return out.size() > max ? out.subList(0, max) : out;
    }

    /** Levenshtein distance. */
    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
