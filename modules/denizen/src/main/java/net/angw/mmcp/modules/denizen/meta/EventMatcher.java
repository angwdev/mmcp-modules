package net.angw.mmcp.modules.denizen.meta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Matches a script's event line against one documented event format, a port of SharpDenizenTools'
 * {@code EventTools.ParseMatchers} and {@code ScriptEventCouldMatcher}. A format such as
 * {@code player breaks block (in <area>)} expands into one matcher per optional group. Each word is a literal
 * ({@code breaks}), a choice ({@code clicks|right_clicks}) or a fill-in ({@code <entity>}, {@code <'text'>}).
 *
 * <p>Unlike SharpDenizenTools, fill-ins accept any word: checking {@code <entity>} against every entity and script
 * name needs data this addon does not carry. Literals and choices still have to match, which catches typos and
 * unknown events.
 */
public final class EventMatcher {
    private static final int LITERAL = 10;
    private static final int FILL_IN = 1;

    private final String format;
    private final List<Set<String>> words = new ArrayList<>(); // null = fill-in
    private final int[] order;

    private EventMatcher(String format) {
        this.format = format;
        String[] parts = format.split(" ");
        List<Integer> literals = new ArrayList<>();
        List<Integer> fills = new ArrayList<>();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (p.startsWith("<") && p.endsWith(">")) {
                fills.add(words.size());
                words.add(null);
            } else {
                literals.add(words.size());
                words.add(new HashSet<>(Arrays.asList(p.toLowerCase(java.util.Locale.ROOT).split("\\|"))));
            }
        }
        literals.addAll(fills);
        order = literals.stream().mapToInt(Integer::intValue).toArray();
    }

    public String format() {
        return format;
    }

    public int size() {
        return words.size();
    }

    /** Every matcher a documented event line expands to (one per combination of its optional groups). */
    public static List<EventMatcher> parse(String format) {
        List<EventMatcher> out = new ArrayList<>();
        expand(out, format.strip(), 0);
        return out;
    }

    private static void expand(List<EventMatcher> out, String format, int depth) {
        int paren = format.indexOf('(');
        if (paren == -1 || depth > 8) {
            if (!format.isBlank()) out.add(new EventMatcher(format.replaceAll(" {2,}", " ").strip()));
            return;
        }
        int end = format.indexOf(')', paren);
        if (end == -1) {
            out.add(new EventMatcher(format.replace("(", "").strip()));
            return;
        }
        String before = format.substring(0, paren).strip();
        String after = end + 1 >= format.length() ? "" : format.substring(end + 1).strip();
        String optional = format.substring(paren + 1, end).strip();
        expand(out, join(before, after), depth + 1);
        expand(out, join(join(before, optional), after), depth + 1);
    }

    private static String join(String a, String b) {
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + " " + b;
    }

    /**
     * How well {@code parts} (an event line without its switches, split on spaces, lower case) match: 0 = no match,
     * 10 = a literal matched, 1 = only fill-ins. With {@code partial}, a line shorter than the format can match (at
     * most 3).
     */
    public int match(String[] parts, boolean partial) {
        if (parts.length != words.size() && (!partial || parts.length > words.size())) return 0;
        int max = 0;
        for (int i : order) {
            if (i >= parts.length) continue;
            Set<String> w = words.get(i);
            int score = w == null ? (parts[i].isEmpty() ? 0 : FILL_IN) : (w.contains(parts[i]) ? LITERAL : 0);
            if (score == 0) return 0;
            max = Math.max(max, score);
        }
        return parts.length != words.size() ? Math.min(max, 3) : max;
    }

    /** How many literal words this matcher has: among full matches, more literals is the more specific event. */
    public int literals() {
        int n = 0;
        for (Set<String> w : words) if (w != null) n++;
        return n;
    }
}
