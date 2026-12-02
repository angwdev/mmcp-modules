package net.angw.mmcp.modules.executableitems;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;

/** Argument checks that need no server: item ids, text players will see, numbers. Unit-tested. */
final class Checks {
    private Checks() {}

    /** MiniMessage click and insertion tags, and JSON click events: they turn shown text into a command button. */
    private static final Pattern CLICK = Pattern.compile("(?i)(<\\s*/?\\s*(click|insert(ion)?)\\b|clickEvent|click_event)");
    private static final Pattern NEW_ID = Pattern.compile("[A-Za-z0-9_-]{1,48}");

    static boolean hasClickTag(String s) {
        return s != null && CLICK.matcher(s).find();
    }

    /**
     * An id for a new item: the file name {@code items/<folder>/<id>.yml} (folder: {@code items.folder}, default mmcp). ExecutableItems finds an item by file name in
     * every folder under {@code items/} and splits names on the regex {@code .yml}, so "yml" anywhere in the id would
     * break the lookup.
     */
    static String newId(String id) {
        if (id == null || !NEW_ID.matcher(id).matches()) {
            throw ToolError.invalid("Item id must be 1-48 letters, digits, '_' or '-' (got '" + id + "')");
        }
        if (id.toLowerCase(Locale.ROOT).contains("yml") || id.toLowerCase(Locale.ROOT).contains("txt")) {
            throw ToolError.invalid("Item id may not contain 'yml' or 'txt' (ExecutableItems would misread the file name)");
        }
        return id;
    }

    /** An existing item's id as given (looked up, never used to build a path). */
    static String existingId(String id) {
        if (id == null || id.isBlank() || id.length() > 128 || id.contains("/") || id.contains("\\")) {
            throw ToolError.invalid("'id' must be an ExecutableItems id (see ei_query list)");
        }
        return id;
    }

    /** Text a player will see (item names, lore, cooldown messages). Refuses click and insertion tags. */
    static String shownText(String field, String s, int max) {
        if (s == null) throw ToolError.invalid("'" + field + "' is required");
        if (s.length() > max) throw ToolError.invalid("'" + field + "' is longer than " + max + " characters");
        if (hasClickTag(s)) {
            throw new ToolError(ErrorCode.FORBIDDEN, "'" + field + "' contains a click or insertion tag",
                    "Shown text may not carry click actions; plain text, & colour codes and MiniMessage colours are fine");
        }
        if (s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) throw ToolError.invalid("'" + field + "' must be one line");
        return s;
    }

    /**
     * An item's display name. Beyond {@link #shownText}: SCore puts the name into command lines (the %item% and %name%
     * placeholders, and its 'ACTIONBAR ON' rewrite), where '+++' would split off a line of its own and '<+>' a nested
     * one. The lore is never put into a command line, so only the name is checked for these.
     */
    static String itemName(String field, String s, int max) {
        shownText(field, s, max);
        if (s.contains("+++") || s.contains("<+")) {
            throw new ToolError(ErrorCode.FORBIDDEN, "'" + field + "' contains '+++' or '<+', which SCore reads as a command separator",
                    "The item's name can end up inside command lines (%item%, %name%); leave these out of it");
        }
        return s;
    }

    static List<String> shownLines(String field, List<String> lines, int maxLines, int maxLen) {
        if (lines.size() > maxLines) throw ToolError.invalid("'" + field + "' has more than " + maxLines + " lines");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) out.add(shownText(field + "[" + i + "]", lines.get(i), maxLen));
        return out;
    }

    static int intIn(String field, Object v, int min, int max) {
        if (!(v instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())) throw ToolError.invalid("'" + field + "' must be a whole number");
        long l = n.longValue();
        if (l < min || l > max) throw ToolError.invalid("'" + field + "' must be between " + min + " and " + max);
        return (int) l;
    }

    static double numberIn(String field, Object v, double min, double max) {
        if (!(v instanceof Number n) || Double.isNaN(n.doubleValue())) throw ToolError.invalid("'" + field + "' must be a number");
        double d = n.doubleValue();
        if (d < min || d > max) throw ToolError.invalid("'" + field + "' must be between " + min + " and " + max);
        return d;
    }

    static boolean bool(String field, Object v) {
        if (!(v instanceof Boolean b)) throw ToolError.invalid("'" + field + "' must be true or false");
        return b;
    }

    static String upperWord(String field, Object v, int max) {
        if (!(v instanceof String s) || s.isBlank() || s.length() > max || !s.matches("[A-Za-z0-9_:.\\-]+")) {
            throw ToolError.invalid("'" + field + "' must be a name such as DIAMOND_SWORD");
        }
        return s;
    }
}
