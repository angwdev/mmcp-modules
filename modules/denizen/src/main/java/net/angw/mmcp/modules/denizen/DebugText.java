package net.angw.mmcp.modules.denizen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Denizen debug lines as plain text: colour codes, alignment markers and the boxes around queue output removed. */
final class DebugText {
    private static final Pattern COLOR = Pattern.compile("§[0-9a-fk-orx]", Pattern.CASE_INSENSITIVE);
    private static final Pattern MARKUP = Pattern.compile("<(FORCE_ALIGN|[A-Z]{1,2})>");
    /** Defaults of debug.max-lines and debug.max-line-length in the module's config.yml. */
    static final int DEFAULT_MAX_LINES = 300;
    static final int DEFAULT_MAX_LINE = 1000;

    private DebugText() {}

    /** One plain line, cut to {@code maxLine} characters. */
    static String clean(String raw, int maxLine) {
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
        return out.length() > maxLine ? out.substring(0, maxLine) + "…" : out;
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

    /** A bounded, thread-safe sink for captured lines: at most {@code maxLines} lines of {@code maxLine} characters. */
    static final class Sink implements java.util.function.Consumer<String> {
        private final List<String> lines = new ArrayList<>();
        private final int maxLines;
        private final int maxLine;
        private int dropped;

        Sink(int maxLines, int maxLine) {
            this.maxLines = maxLines;
            this.maxLine = maxLine;
        }

        @Override
        public synchronized void accept(String raw) {
            if (raw == null) return;
            String c = clean(raw, maxLine);
            if (decorative(c)) return;
            if (lines.size() >= maxLines) {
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
