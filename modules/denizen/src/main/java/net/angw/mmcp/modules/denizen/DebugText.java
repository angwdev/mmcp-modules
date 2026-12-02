package net.angw.mmcp.modules.denizen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Denizen debug lines as plain text: colour codes, alignment markers and the boxes around queue output removed. */
final class DebugText {
    private static final Pattern COLOR = Pattern.compile("§[0-9a-fk-orx]", Pattern.CASE_INSENSITIVE);
    private static final Pattern MARKUP = Pattern.compile("<(FORCE_ALIGN|[A-Z]{1,2})>");
    static final int MAX_LINES = 300;
    static final int MAX_LINE = 1000;

    private DebugText() {}

    static String clean(String raw) {
        String s = COLOR.matcher(raw).replaceAll("");
        s = MARKUP.matcher(s).replaceAll("");
        s = s.replace(' ', ' ');
        StringBuilder b = new StringBuilder();
        for (String l : s.split("\n")) {
            String t = l.strip();
            if (t.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(t);
        }
        String out = b.toString();
        return out.length() > MAX_LINE ? out.substring(0, MAX_LINE) + "…" : out;
    }

    /** Decorative lines (queue boxes) carry nothing. */
    static boolean decorative(String clean) {
        return clean.isEmpty() || clean.matches("[+\\-=| ]+") || clean.matches("\\+-+ .* -+\\+");
    }

    static boolean isError(String clean) {
        String l = clean.toLowerCase(Locale.ROOT);
        return l.contains("error") || l.contains("exception") || l.contains("could not") || l.contains("unknown ")
                || l.contains("invalid") || l.contains("failed");
    }

    static boolean isWarning(String clean) {
        return clean.toLowerCase(Locale.ROOT).contains("warning");
    }

    /** A bounded, thread-safe sink for captured lines. */
    static final class Sink implements java.util.function.Consumer<String> {
        private final List<String> lines = new ArrayList<>();
        private int dropped;

        @Override
        public synchronized void accept(String raw) {
            if (raw == null) return;
            String c = clean(raw);
            if (decorative(c)) return;
            if (lines.size() >= MAX_LINES) {
                dropped++;
                return;
            }
            lines.add(c);
        }

        synchronized List<String> lines() {
            return List.copyOf(lines);
        }

        synchronized int dropped() {
            return dropped;
        }
    }
}
