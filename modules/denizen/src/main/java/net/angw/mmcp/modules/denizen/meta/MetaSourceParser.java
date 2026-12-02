package net.angw.mmcp.modules.denizen.meta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads Denizen's meta documentation out of Java source comments: blocks that start with {@code // <--[type]} and end
 * with {@code // -->}, holding {@code @key value} lines. A port of SharpDenizenTools' {@code MetaDocsLoader} and the
 * {@code ApplyValue} rules of its {@code MetaObjects} (MIT, commit 26db7feb):
 * <ul>
 *   <li>only lines that start with {@code //} (after trimming) count, with the {@code "// "} prefix removed;</li>
 *   <li>a value runs until the next {@code @key} line; continuation lines join with a newline; values are trimmed;</li>
 *   <li>{@code property} blocks become a mechanism plus a tag; {@code extension} blocks append to another entry;
 *       {@code data} blocks add to named value sets (such as {@code not_switches}).</li>
 * </ul>
 * Pure Java, so it runs at build time and in unit tests.
 */
public final class MetaSourceParser {
    private final List<MetaEntry> entries = new ArrayList<>();
    private final List<MetaEntry> extensions = new ArrayList<>();
    private final Map<String, List<String>> dataValues = new LinkedHashMap<>();
    private final List<String> errors = new ArrayList<>();
    /** Keys where every value adds one more item (each {@code @usage} is a usage); an extension's value is added as it is. */
    private static final Set<String> ADDING_KEYS = Set.of("warning", "synonyms", "usage", "example", "switch");

    /** One comment line of a source file. */
    private record Line(int number, String text) {}

    /**
     * Parses one source file.
     *
     * @param link where the file can be read, such as {@code https://github.com/DenizenScript/Denizen/blob/<commit>/path.java};
     *             each entry's {@code source} is this plus {@code #L<line>}
     */
    public void parseFile(String link, List<String> fileLines) {
        List<Line> lines = new ArrayList<>();
        int n = 0;
        for (String raw : fileLines) {
            n++;
            String t = raw.replace("\r", "").strip();
            if (t.startsWith("//")) lines.add(new Line(n, t.length() <= 3 ? "" : t.substring(3)));
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).text();
            if (line.startsWith("<--[") && line.endsWith("]")) {
                String type = line.substring(4, line.length() - 1).toLowerCase(Locale.ROOT);
                int start = lines.get(i).number();
                List<String> data = new ArrayList<>();
                boolean closed = false;
                for (i++; i < lines.size(); i++) {
                    String l = lines.get(i).text();
                    if (l.equals("-->")) {
                        closed = true;
                        break;
                    }
                    if (l.startsWith("<--[")) {
                        errors.add(link + "#L" + lines.get(i).number() + ": a meta block starts inside another one");
                        i--; // read the new block next
                        break;
                    }
                    data.add(l);
                }
                if (!closed && i >= lines.size()) errors.add(link + "#L" + start + ": meta block never ends");
                load(type, link + "#L" + start, data);
            } else if (line.startsWith("<--")) {
                errors.add(link + "#L" + lines.get(i).number() + ": '<--' that does not start a valid meta block");
            }
        }
    }

    private void load(String type, String source, List<String> data) {
        MetaEntry e = new MetaEntry();
        e.type = type;
        e.source = source;
        String key = null;
        StringBuilder value = null;
        List<String> all = new ArrayList<>(data);
        all.add("@end_meta");
        for (String line : all) {
            if (line.startsWith("@")) {
                if (key != null && value != null) apply(e, key, value.toString());
                key = null;
                value = null;
                int space = line.indexOf(' ');
                if (space < 0) {
                    key = line.substring(1);
                    if (key.equals("end_meta")) break;
                    continue;
                }
                key = line.substring(1, space);
                value = new StringBuilder(line.substring(space + 1));
            } else {
                if (value == null) value = new StringBuilder();
                value.append('\n').append(line);
            }
        }
        switch (type) {
            case "property" -> expandProperty(e);
            case "extension" -> extensions.add(e);
            case MetaEntry.DATA -> {
                if (e.name != null && e.values != null) dataValues.computeIfAbsent(e.name, k -> new ArrayList<>()).addAll(e.values);
            }
            case MetaEntry.COMMAND, MetaEntry.TAG, MetaEntry.EVENT, MetaEntry.MECHANISM, MetaEntry.OBJECT, MetaEntry.LANGUAGE,
                 MetaEntry.ACTION -> {
                if (e.name == null) errors.add(source + ": " + type + " without a name");
                else entries.add(e);
            }
            default -> errors.add(source + ": unknown meta type '" + type + "'");
        }
    }

    private static String trim(String v) {
        int a = 0;
        int b = v.length();
        while (a < b && " \t\n".indexOf(v.charAt(a)) >= 0) a++;
        while (b > a && " \t\n".indexOf(v.charAt(b - 1)) >= 0) b--;
        return v.substring(a, b);
    }

    private static List<String> lines(String v) {
        List<String> out = new ArrayList<>();
        for (String s : v.split("\n")) if (!s.isEmpty()) out.add(s);
        return out;
    }

    private void apply(MetaEntry e, String rawKey, String rawValue) {
        String key = rawKey.toLowerCase(Locale.ROOT);
        String v = trim(rawValue);
        if (!applyValue(e, key, v)) {
            errors.add(e.source + ": " + e.type + " '" + e.name + "' cannot take key '" + rawKey + "'");
            return;
        }
        e.raw.computeIfAbsent(key, k -> new ArrayList<>()).add(v);
    }

    /** The per-type key rules (SharpDenizenTools {@code ApplyValue}). Property keys are kept raw and expanded later. */
    private boolean applyValue(MetaEntry e, String key, String v) {
        switch (key) {
            case "group" -> e.group = v;
            case "warning" -> e.warnings = MetaEntry.add(e.warnings, v);
            case "plugin" -> e.plugin = v;
            case "deprecated" -> e.deprecated = v;
            case "synonyms" -> {
                for (String s : v.split(",")) if (!s.isBlank()) e.synonyms = MetaEntry.add(e.synonyms, s.strip().toLowerCase(Locale.ROOT));
            }
            default -> {
                return applyTyped(e, key, v);
            }
        }
        return true;
    }

    private boolean applyTyped(MetaEntry e, String key, String v) {
        switch (e.type) {
            case MetaEntry.COMMAND -> {
                switch (key) {
                    case "name" -> e.name = v;
                    case "required" -> e.required = parseInt(v);
                    case "maximum" -> {
                        Integer m = parseInt(v);
                        e.maximum = m == null || m == -1 ? null : m;
                        return m != null;
                    }
                    case "syntax" -> e.syntax = v;
                    case "short" -> e.shortDescription = v;
                    case "description" -> e.description = v;
                    case "tags" -> e.tags = lines(v);
                    case "usage" -> e.usages = MetaEntry.add(e.usages, v);
                    case "guide" -> e.guide = v;
                    default -> {
                        return false;
                    }
                }
                return !key.equals("required") || e.required != null;
            }
            case MetaEntry.TAG -> {
                switch (key) {
                    case "attribute" -> e.name = v;
                    case "returns" -> e.returns = v;
                    case "description" -> e.description = v;
                    case "mechanism" -> e.mechanism = v;
                    case "example" -> e.examples = MetaEntry.add(e.examples, v);
                    default -> {
                        return false;
                    }
                }
                return true;
            }
            case MetaEntry.EVENT -> {
                switch (key) {
                    case "events" -> {
                        e.events = lines(v);
                        e.name = e.events.isEmpty() ? null : e.events.getFirst();
                    }
                    case "triggers" -> e.triggers = v;
                    case "player" -> e.player = v;
                    case "npc" -> e.npc = v;
                    case "regex" -> { /* obsolete key, ignored as SharpDenizenTools does */ }
                    case "switch" -> {
                        for (String s : lines(v)) e.switches = MetaEntry.add(e.switches, s);
                    }
                    case "context" -> e.context = lines(v);
                    case "determine" -> e.determine = lines(v);
                    case "cancellable" -> e.cancellable = v.strip().equalsIgnoreCase("true");
                    case "location" -> e.location = v.strip().equalsIgnoreCase("true");
                    case "example" -> e.examples = MetaEntry.add(e.examples, v);
                    default -> {
                        return false;
                    }
                }
                return true;
            }
            case MetaEntry.MECHANISM -> {
                switch (key) {
                    case "object" -> e.object = v;
                    case "name" -> e.name = v;
                    case "input" -> e.input = v;
                    case "description" -> e.description = v;
                    case "tags" -> e.tags = lines(v);
                    case "example" -> e.examples = MetaEntry.add(e.examples, v);
                    default -> {
                        return false;
                    }
                }
                return true;
            }
            case MetaEntry.OBJECT -> {
                switch (key) {
                    case "name" -> e.name = v;
                    case "prefix" -> e.prefix = v.toLowerCase(Locale.ROOT);
                    case "base" -> e.base = v;
                    case "format" -> e.format = v;
                    case "description" -> e.description = v;
                    case "implements" -> e.implementsTypes = Arrays.asList(v.replace(" ", "").split(","));
                    case "matchable" -> e.matchable = v;
                    case "exampletagbase", "exampleadjustobject", "examplevalues", "exampleforreturns" -> {
                        // generated-example hints for the meta website; not needed here
                    }
                    default -> {
                        return false;
                    }
                }
                return true;
            }
            case MetaEntry.LANGUAGE -> {
                switch (key) {
                    case "name" -> e.name = v;
                    case "description" -> e.description = v;
                    default -> {
                        return false;
                    }
                }
                return true;
            }
            case MetaEntry.ACTION -> {
                switch (key) {
                    case "actions" -> {
                        e.actions = lines(v);
                        e.name = e.actions.isEmpty() ? null : e.actions.getFirst();
                    }
                    case "triggers" -> e.triggers = v;
                    case "context" -> e.context = lines(v);
                    case "determine" -> e.determine = lines(v);
                    default -> {
                        return false;
                    }
                }
                return true;
            }
            case MetaEntry.DATA -> {
                switch (key) {
                    case "name" -> e.name = v.toLowerCase(Locale.ROOT);
                    case "values" -> {
                        List<String> vals = new ArrayList<>();
                        for (String s : v.split(",")) vals.add(s.strip().toLowerCase(Locale.ROOT));
                        e.values = vals;
                    }
                    default -> {
                        return false;
                    }
                }
                return true;
            }
            case "property", "extension" -> {
                // kept in raw; handled after the block is complete
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private static Integer parseInt(String v) {
        try {
            return Integer.parseInt(v.strip());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String first(MetaEntry e, String key) {
        List<String> l = e.raw.get(key);
        return l == null || l.isEmpty() ? null : l.getLast();
    }

    private static List<String> all(MetaEntry e, String key) {
        List<String> l = e.raw.get(key);
        return l == null ? List.of() : l;
    }

    /** A {@code property} documents a mechanism and a tag of the same name (SharpDenizenTools {@code MetaProperty.AddTo}). */
    private void expandProperty(MetaEntry p) {
        String object = first(p, "object");
        String name = first(p, "name");
        String input = first(p, "input");
        String description = first(p, "description");
        if (object == null || name == null || input == null || description == null) {
            errors.add(p.source + ": property is missing object, name, input or description");
            return;
        }
        String full = object + "." + name;
        boolean controls = description.startsWith("Controls");
        String cleaned = controls ? description.substring("Controls".length()) : description;
        String mechExtra = first(p, "mechanism") == null ? "" : "\n" + first(p, "mechanism");
        String tagExtra = first(p, "tag") == null ? "" : "\n" + first(p, "tag");
        List<String> examples = all(p, "example");
        List<String> tagExamples = new ArrayList<>(examples);
        tagExamples.addAll(all(p, "tag-example"));
        List<String> mechExamples = new ArrayList<>(examples);
        mechExamples.addAll(all(p, "mechanism-example"));
        String group = p.group == null ? "Properties" : p.group;

        MetaEntry m = new MetaEntry();
        m.type = MetaEntry.MECHANISM;
        m.object = object;
        m.name = name;
        m.input = input;
        m.description = "(Property) " + (controls ? "Sets" : "") + cleaned + mechExtra;
        m.tags = new ArrayList<>(List.of("<" + full + ">"));
        common(p, m, group, mechExamples);
        // What an extension block appends to: without these it would replace the text instead.
        seed(m, "description", m.description);
        seed(m, "tags", "<" + full + ">");
        entries.add(m);

        MetaEntry t = new MetaEntry();
        t.type = MetaEntry.TAG;
        t.name = "<" + full + ">";
        t.returns = input;
        t.description = "(Property) " + (controls ? "Returns" : "") + cleaned + tagExtra;
        t.mechanism = full;
        common(p, t, group, tagExamples);
        seed(t, "description", t.description);
        entries.add(t);
    }

    private static void seed(MetaEntry e, String key, String value) {
        e.raw.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
    }

    private static void common(MetaEntry from, MetaEntry to, String group, List<String> examples) {
        to.group = group;
        to.plugin = from.plugin;
        to.deprecated = from.deprecated;
        to.warnings = from.warnings;
        to.synonyms = from.synonyms;
        to.source = from.source;
        to.examples = examples.isEmpty() ? null : new ArrayList<>(examples);
    }

    /** Applies {@code extension} blocks and returns everything parsed. Call once, after the last file. */
    public Result finish() {
        for (MetaEntry x : extensions) {
            String targetType = first(x, "target_type");
            String targetName = first(x, "target_name");
            boolean includeExisting = !"false".equalsIgnoreCase(first(x, "include_existing"));
            MetaEntry target = targetType == null || targetName == null ? null : find(targetType.toLowerCase(Locale.ROOT), targetName);
            if (target == null) {
                errors.add(x.source + ": extension target " + targetType + " '" + targetName + "' not found");
                continue;
            }
            for (Map.Entry<String, List<String>> kv : x.raw.entrySet()) {
                if (List.of("target_type", "target_name", "name", "include_existing").contains(kv.getKey())) continue;
                boolean merges = includeExisting && !ADDING_KEYS.contains(kv.getKey());
                for (String v : kv.getValue()) {
                    // Looked up for every value: apply() records the merged text, so a second value extends the first.
                    List<String> existing = target.raw.get(kv.getKey());
                    String current = merges && existing != null && !existing.isEmpty() ? existing.getLast() : null;
                    apply(target, kv.getKey(), current == null ? v : current + "\n\n" + v);
                }
            }
        }
        return new Result(List.copyOf(entries), dataValues, List.copyOf(errors));
    }

    private MetaEntry find(String type, String name) {
        String clean = name.toLowerCase(Locale.ROOT);
        for (MetaEntry e : entries) {
            if (e.type.equals(type) && e.cleanName().equals(clean)) return e;
        }
        return null;
    }

    public record Result(List<MetaEntry> entries, Map<String, List<String>> dataValues, List<String> errors) {}

    /** A tag attribute without {@code <>} and without anything inside {@code [...]} (SharpDenizenTools {@code CleanTag}). */
    public static String cleanTag(String text) {
        if (text == null) return "";
        StringBuilder b = new StringBuilder(text.length());
        boolean skipping = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '<' || c == '>') continue;
            if (c == '[') {
                skipping = true;
                continue;
            }
            if (c == ']') {
                skipping = false;
                continue;
            }
            if (!skipping) b.append(c);
        }
        return b.toString();
    }
}
