package net.angw.mmcp.modules.denizen.meta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders the meta as markdown pages for the docs pack: one page per entry, plus index pages. Page paths (without
 * {@code .md}) are what {@code mmcp://docs/denizen/<path>} and {@code denizen_meta} results point at.
 */
public final class MetaPages {
    public static final String URI = "mmcp://docs/denizen/";
    private static final Pattern LINK = Pattern.compile("<@link (\\w+) ([^>]*)>");

    private final Meta meta;
    private final Map<MetaEntry, String> paths = new LinkedHashMap<>();

    public MetaPages(Meta meta) {
        this.meta = meta;
        Set<String> used = new HashSet<>();
        for (MetaEntry e : meta.entries()) {
            String p = basePath(e);
            String unique = p;
            for (int n = 2; !used.add(unique); n++) unique = p + "-" + n;
            paths.put(e, unique);
        }
    }

    /** The page path of an entry, such as {@code commands/narrate} or {@code tags/playertag/name}. */
    public String path(MetaEntry e) {
        String p = paths.get(e);
        return p == null ? basePath(e) : p;
    }

    public String uri(MetaEntry e) {
        return URI + path(e);
    }

    static String basePath(MetaEntry e) {
        return switch (e.type) {
            case MetaEntry.COMMAND -> "commands/" + slug(e.name);
            case MetaEntry.TAG -> {
                String c = e.cleanName();
                if (c.startsWith("&")) yield "tags/symbols/" + slug(c);
                int dot = c.indexOf('.');
                yield dot < 0 ? "tags/" + slug(c) + "/_base" : "tags/" + slug(c.substring(0, dot)) + "/" + slug(c.substring(dot + 1));
            }
            case MetaEntry.EVENT -> "events/" + slug(e.name);
            case MetaEntry.MECHANISM -> "mechanisms/" + slug(e.object) + "/" + slug(e.name);
            case MetaEntry.OBJECT -> "objects/" + slug(e.name);
            case MetaEntry.LANGUAGE -> "languages/" + slug(e.name);
            case MetaEntry.ACTION -> "actions/" + slug(e.name);
            default -> "other/" + slug(e.name);
        };
    }

    /** Lower case; letters, digits, '.', '_' and '-' only. */
    static String slug(String s) {
        String low = s == null ? "unnamed" : s.toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder();
        for (char c : low.toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '.') b.append(c);
            else if (c == '&') b.append("amp_");
            else if (b.length() > 0 && b.charAt(b.length() - 1) != '-') b.append('-');
        }
        while (b.length() > 0 && (b.charAt(b.length() - 1) == '-' || b.charAt(b.length() - 1) == '.')) b.setLength(b.length() - 1);
        String out = b.toString().replace("..", ".");
        if (out.length() > 80) out = out.substring(0, 80);
        return out.isEmpty() ? "unnamed" : out;
    }

    /** Turns {@code <@link command narrate>} into readable text; URLs stay as links. */
    static String links(String text) {
        if (text == null) return "";
        Matcher m = LINK.matcher(text);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            String kind = m.group(1).toLowerCase(Locale.ROOT);
            String target = m.group(2).strip();
            String rep = kind.equals("url") ? "<" + target + ">" : "`" + target + "` (" + kind + ")";
            m.appendReplacement(b, Matcher.quoteReplacement(rep));
        }
        m.appendTail(b);
        return b.toString();
    }

    private static void field(StringBuilder b, String label, String value) {
        if (value == null || value.isBlank()) return;
        b.append("**").append(label).append(":** ").append(links(value)).append("\n\n");
    }

    private static void list(StringBuilder b, String title, List<String> items, boolean code) {
        if (items == null || items.isEmpty()) return;
        b.append("## ").append(title).append("\n\n");
        for (String i : items) b.append("- ").append(code ? "`" + i + "`" : links(i)).append('\n');
        b.append('\n');
    }

    private static void codeBlocks(StringBuilder b, String title, List<String> items) {
        if (items == null || items.isEmpty()) return;
        b.append("## ").append(title).append("\n\n");
        for (String i : items) {
            String[] lines = i.split("\n", 2);
            if (lines.length == 2 && !lines[0].strip().startsWith("-") && !lines[0].contains(":")) {
                b.append(links(lines[0])).append("\n\n").append("```dscript\n").append(lines[1]).append("\n```\n\n");
            } else {
                b.append("```dscript\n").append(i).append("\n```\n\n");
            }
        }
    }

    /** The markdown page of one entry. */
    public String page(MetaEntry e) {
        StringBuilder b = new StringBuilder();
        String typeLabel = switch (e.type) {
            case MetaEntry.OBJECT -> "Object type";
            default -> Character.toUpperCase(e.type.charAt(0)) + e.type.substring(1);
        };
        b.append("# ").append(MetaEntry.MECHANISM.equals(e.type) ? e.fullName() : e.name).append("\n\n");
        b.append("*").append(typeLabel).append(e.group == null ? "" : " · " + e.group)
                .append(e.plugin == null ? "" : " · requires " + e.plugin).append("*\n\n");
        if (e.deprecated != null) b.append("> **Deprecated:** ").append(links(e.deprecated)).append("\n\n");
        if (e.warnings != null) for (String w : e.warnings) b.append("> **Warning:** ").append(links(w)).append("\n\n");
        switch (e.type) {
            case MetaEntry.COMMAND -> {
                field(b, "Syntax", "`" + e.syntax + "`");
                field(b, "Short", e.shortDescription);
                b.append("**Arguments:** at least ").append(e.required == null ? 0 : e.required)
                        .append(e.maximum == null ? ", no maximum" : ", at most " + e.maximum).append("\n\n");
                if (e.description != null) b.append("## Description\n\n").append(links(e.description)).append("\n\n");
                list(b, "Related tags", e.tags, false);
                codeBlocks(b, "Usage", e.usages);
                field(b, "Guide", e.guide);
            }
            case MetaEntry.TAG -> {
                field(b, "Returns", e.returns);
                if (e.description != null) b.append(links(e.description)).append("\n\n");
                field(b, "Mechanism", e.mechanism);
                codeBlocks(b, "Examples", e.examples);
            }
            case MetaEntry.EVENT -> {
                b.append("## Event lines\n\n");
                for (String ev : e.events) b.append("- `").append(ev).append("`\n");
                b.append('\n');
                field(b, "Triggers", e.triggers);
                list(b, "Switches", e.switches, false);
                list(b, "Context", e.context, false);
                list(b, "Determine", e.determine, false);
                field(b, "Player", e.player);
                field(b, "NPC", e.npc);
                if (Boolean.TRUE.equals(e.cancellable)) b.append("Cancellable.\n\n");
                if (Boolean.TRUE.equals(e.location)) b.append("Has a location (`in:<area>` and `location_flagged:` work).\n\n");
                codeBlocks(b, "Examples", e.examples);
            }
            case MetaEntry.MECHANISM -> {
                field(b, "Object", e.object);
                field(b, "Input", e.input);
                if (e.description != null) b.append(links(e.description)).append("\n\n");
                list(b, "Tags", e.tags, false);
                codeBlocks(b, "Examples", e.examples);
            }
            case MetaEntry.OBJECT -> {
                field(b, "Prefix", e.prefix);
                field(b, "Base type", e.base);
                if (e.implementsTypes != null) field(b, "Implements", String.join(", ", e.implementsTypes));
                field(b, "Identity format", e.format);
                if (e.description != null) b.append(links(e.description)).append("\n\n");
                field(b, "Matchable", e.matchable);
                b.append("Its tags: `").append(URI).append("tags/").append(slug(e.name)).append("`. Its mechanisms: `")
                        .append(URI).append("mechanisms/").append(slug(e.name)).append("`.\n\n");
            }
            case MetaEntry.ACTION -> {
                b.append("## Action lines\n\n");
                for (String a : e.actions) b.append("- `on ").append(a).append("`\n");
                b.append('\n');
                field(b, "Triggers", e.triggers);
                list(b, "Context", e.context, false);
                list(b, "Determine", e.determine, false);
            }
            default -> {
                if (e.description != null) b.append(links(e.description)).append("\n\n");
            }
        }
        if (e.synonyms != null) field(b, "Also known as", String.join(", ", e.synonyms));
        if (e.source != null) b.append("Source: <").append(e.source).append(">\n");
        return b.toString();
    }

    /** Index pages: {@code index} paths to markdown. */
    public Map<String, String> indexes() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("commands", listPage("Denizen commands", MetaEntry.COMMAND, e -> e.shortDescription));
        out.put("events", listPage("Denizen events", MetaEntry.EVENT, e -> e.triggers));
        out.put("languages", listPage("Denizen language explanations", MetaEntry.LANGUAGE, e -> e.group));
        out.put("actions", listPage("Denizen assignment script actions", MetaEntry.ACTION, e -> e.triggers));
        out.put("objects", listPage("Denizen object types", MetaEntry.OBJECT, e -> e.prefix == null ? null : "prefix " + e.prefix));

        // tags and mechanisms: one page per type (or tag base), listed on a top-level page
        Map<String, List<MetaEntry>> tagGroups = new TreeMap<>();
        for (MetaEntry t : meta.all(MetaEntry.TAG)) tagGroups.computeIfAbsent(tagGroup(t), k -> new ArrayList<>()).add(t);
        StringBuilder top = new StringBuilder("# Denizen tags\n\nTags read data: `<player.name>`, `<server.online_players>`. "
                + "The first part is the tag base; each further part is a tag of the object the previous part returned. "
                + "One page per base or object type below; `denizen_meta tag` traces a whole tag.\n\n");
        for (var g : tagGroups.entrySet()) {
            top.append("- `").append(URI).append("tags/").append(g.getKey()).append("` (").append(g.getValue().size()).append(")\n");
            StringBuilder p = new StringBuilder("# Tags: " + g.getKey() + "\n\n");
            g.getValue().sort(Comparator.comparing(MetaEntry::cleanName));
            for (MetaEntry t : g.getValue()) {
                p.append("- `").append(t.name).append("` → ").append(t.returns == null ? "?" : t.returns)
                        .append(" · `").append(uri(t)).append("`\n");
            }
            out.put("tags/" + g.getKey(), p.toString());
        }
        out.put("tags", top.toString());

        Map<String, List<MetaEntry>> mechGroups = new TreeMap<>();
        for (MetaEntry m : meta.all(MetaEntry.MECHANISM)) mechGroups.computeIfAbsent(slug(m.object), k -> new ArrayList<>()).add(m);
        StringBuilder mtop = new StringBuilder("# Denizen mechanisms\n\nMechanisms change objects: `- adjust <player> health:20`, "
                + "or under `mechanisms:` in item and entity scripts. One page per object type.\n\n");
        for (var g : mechGroups.entrySet()) {
            mtop.append("- `").append(URI).append("mechanisms/").append(g.getKey()).append("` (").append(g.getValue().size()).append(")\n");
            StringBuilder p = new StringBuilder("# Mechanisms: " + g.getKey() + "\n\n");
            g.getValue().sort(Comparator.comparing(MetaEntry::cleanName));
            for (MetaEntry m : g.getValue()) {
                p.append("- `").append(m.fullName()).append("` (input ").append(m.input).append(") · `").append(uri(m)).append("`\n");
            }
            out.put("mechanisms/" + g.getKey(), p.toString());
        }
        out.put("mechanisms", mtop.toString());
        return out;
    }

    /** The tags index page a tag is listed on: its base or type, or {@code symbols} for {@code <&...>} character tags. */
    static String tagGroup(MetaEntry t) {
        String c = t.cleanName();
        return c.startsWith("&") ? "symbols" : slug(t.tagBase());
    }

    private String listPage(String title, String type, java.util.function.Function<MetaEntry, String> note) {
        StringBuilder b = new StringBuilder("# ").append(title).append("\n\n");
        List<MetaEntry> es = new ArrayList<>(meta.all(type));
        es.sort(Comparator.comparing(MetaEntry::cleanName));
        for (MetaEntry e : es) {
            String n = note.apply(e);
            b.append("- `").append(e.name).append("`");
            if (n != null && !n.isBlank()) b.append(": ").append(links(n.replace('\n', ' ')));
            b.append(" · `").append(uri(e)).append("`\n");
        }
        return b.toString();
    }
}
