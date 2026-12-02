package net.angw.mmcp.modules.denizen.meta;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

/**
 * Denizen's meta documentation, indexed for lookups: commands, tags (with a type-aware tracer), events (with the
 * event-line matcher), mechanisms, object types, languages and actions. Built at build time from the pinned sources
 * ({@link MetaSourceParser}) and shipped in the addon jar as {@value #RESOURCE}. Immutable and thread-safe once built.
 */
public final class Meta {
    public static final String RESOURCE = "mmcp/denizen/meta.json.gz";
    public static final int FORMAT = 1;

    /** What goes into the JSON file. */
    public static final class Data {
        public int format = FORMAT;
        public Map<String, String> sources = new TreeMap<>();
        public List<MetaEntry> entries = new ArrayList<>();
        public Map<String, List<String>> data = new TreeMap<>();
    }

    private final Data data;
    private final Map<String, List<MetaEntry>> byType = new HashMap<>();
    private final Map<String, MetaEntry> commands = new HashMap<>();
    private final Map<String, MetaEntry> tags = new HashMap<>();
    private final Map<String, List<MetaEntry>> tagsByPart = new HashMap<>();
    private final Set<String> tagBases = new HashSet<>();
    private final Set<String> tagParts = new HashSet<>();
    private final Map<String, String> tagDeprecations = new HashMap<>();
    private final Map<String, MetaEntry> mechanisms = new HashMap<>();
    private final Map<String, List<MetaEntry>> mechanismsByName = new HashMap<>();
    private final Map<String, MetaEntry> objects = new HashMap<>();
    private final Map<String, MetaEntry> languages = new HashMap<>();
    private final Map<MetaEntry, List<EventMatcher>> eventMatchers = new LinkedHashMap<>();
    private final Map<MetaEntry, Set<String>> eventSwitches = new HashMap<>();

    public Meta(Data data) {
        this.data = data;
        // Tag parts (after the base) that some tag that is not deprecated has: those names are in use.
        Set<String> liveTagParts = new HashSet<>();
        for (MetaEntry e : data.entries) {
            byType.computeIfAbsent(e.type, k -> new ArrayList<>()).add(e);
            String clean = e.cleanName();
            switch (e.type) {
                case MetaEntry.COMMAND -> commands.put(clean, e);
                case MetaEntry.TAG -> {
                    tags.putIfAbsent(clean, e);
                    int dot = clean.indexOf('.');
                    tagBases.add(dot < 0 ? clean : clean.substring(0, dot));
                    if (dot >= 0) {
                        String rest = clean.substring(dot + 1);
                        boolean deprecated = e.deprecated != null && !e.deprecated.isBlank();
                        for (String p : rest.split("\\.")) {
                            tagParts.add(p);
                            if (deprecated) tagDeprecations.put(p, e.deprecated);
                            else liveTagParts.add(p);
                        }
                        tagsByPart.computeIfAbsent(rest, k -> new ArrayList<>()).add(e);
                    }
                }
                case MetaEntry.MECHANISM -> {
                    mechanisms.putIfAbsent(clean, e);
                    mechanismsByName.computeIfAbsent(e.name.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(e);
                }
                case MetaEntry.OBJECT -> objects.put(clean, e);
                case MetaEntry.LANGUAGE -> languages.put(clean, e);
                case MetaEntry.EVENT -> {
                    List<EventMatcher> ms = new ArrayList<>();
                    for (String line : e.events) ms.addAll(EventMatcher.parse(line));
                    eventMatchers.put(e, ms);
                    Set<String> sw = new HashSet<>();
                    if (e.switches != null) {
                        for (String s : e.switches) sw.add(before(before(s, " "), ":").toLowerCase(Locale.ROOT));
                    }
                    eventSwitches.put(e, sw);
                }
                default -> { /* actions are scanned linearly */ }
            }
        }
        // A part name is only known to be deprecated when every tag that has it is: a deprecated ElementTag.type must
        // not flag the .type of every other object.
        tagDeprecations.keySet().removeAll(liveTagParts);
        // Bases that exist in every script but have no tag entry of their own: event context, save entries, and
        // definitions (<[name]>, whose base is empty).
        tagBases.addAll(List.of("context", "entry", ""));
    }

    public static Meta load(InputStream gz) throws IOException {
        try (Reader r = new InputStreamReader(new GZIPInputStream(gz), StandardCharsets.UTF_8)) {
            return new Meta(gson().fromJson(r, Data.class));
        }
    }

    public static void write(Data d, Writer w) {
        gson().toJson(d, w);
    }

    private static Gson gson() {
        return new GsonBuilder().disableHtmlEscaping().create();
    }

    public Map<String, String> sources() {
        return data.sources;
    }

    public List<MetaEntry> all(String type) {
        return byType.getOrDefault(type, List.of());
    }

    public int count(String type) {
        return all(type).size();
    }

    public Collection<MetaEntry> entries() {
        return data.entries;
    }

    public Set<String> dataValues(String set) {
        return new HashSet<>(data.data.getOrDefault(set, List.of()));
    }

    // ---- commands -------------------------------------------------------------------------------------------------

    public MetaEntry command(String name) {
        String n = name.toLowerCase(Locale.ROOT).strip();
        if (n.startsWith("-")) n = n.substring(1).strip();
        if (n.startsWith("~") || n.startsWith("^")) n = n.substring(1);
        return commands.get(n);
    }

    // ---- tags -----------------------------------------------------------------------------------------------------

    public boolean isTagBase(String base) {
        return tagBases.contains(base);
    }

    public boolean isTagPart(String part) {
        return tagParts.contains(part);
    }

    /** The deprecation note for a tag part, or null. Only for part names that no tag in use shares (parts are looked up by name alone). */
    public String tagDeprecation(String part) {
        return tagDeprecations.get(part);
    }

    /** A documented tag by its clean name ({@code playertag.name}), or null. */
    public MetaEntry tag(String clean) {
        return tags.get(clean.toLowerCase(Locale.ROOT));
    }

    /** Every documented tag whose name after the type is {@code rest} ({@code name} → PlayerTag.name, NPCTag.name, ...). */
    public List<MetaEntry> tagsNamed(String rest) {
        return tagsByPart.getOrDefault(rest.toLowerCase(Locale.ROOT), List.of());
    }

    /** One step of {@link #trace}. */
    public record Step(String part, MetaEntry tag, String type, List<String> alsoOn) {}

    /**
     * Follows a tag part by part ({@code player.inventory.size}): the base tag's return type decides where the next
     * part is looked up, through the type's base types, the types it implements, then ObjectTag and ElementTag (where
     * Denizen falls back for any object). A part not found on the traced type ends the trace with {@code tag == null}
     * and {@code alsoOn} listing the types that do have it.
     */
    public List<Step> trace(String tagText) {
        String t = tagText.strip();
        if (t.startsWith("<") && t.endsWith(">")) t = t.substring(1, t.length() - 1);
        TagText parsed = TagText.parse(t);
        List<Step> out = new ArrayList<>();
        if (parsed.parts.isEmpty()) return out;
        String base = parsed.parts.getFirst().text;
        String type;
        MetaEntry baseTag = tags.get(base);
        MetaEntry asType = objects.get(base);
        int i = 1;
        if (baseTag != null && baseTag.returns != null) {
            type = returnType(baseTag.returns);
            out.add(new Step(base, baseTag, type, List.of()));
        } else if (asType != null) {
            // documentation notation, "PlayerTag.name"
            type = asType.name;
            out.add(new Step(base, null, type, List.of()));
        } else if (tagBases.contains(base)) {
            // pseudo-bases documented only with sub-tags, such as "server" and "util"
            type = null;
            boolean found = false;
            for (int len = Math.min(3, parsed.parts.size() - 1); len >= 1 && !found; len--) {
                String key = base + "." + join(parsed.parts, 1, len);
                MetaEntry e = tags.get(key);
                if (e != null) {
                    type = e.returns == null ? null : returnType(e.returns);
                    out.add(new Step(base + "." + join(parsed.parts, 1, len), e, type, List.of()));
                    i = 1 + len;
                    found = true;
                }
            }
            if (!found) {
                out.add(new Step(base + (parsed.parts.size() > 1 ? "." + parsed.parts.get(1).text : ""), null, null, List.of()));
                return out;
            }
        } else {
            out.add(new Step(base, null, null, List.of()));
            return out;
        }
        while (i < parsed.parts.size()) {
            MetaEntry found = null;
            int used = 0;
            for (int len = Math.min(3, parsed.parts.size() - i); len >= 1 && found == null; len--) {
                String rest = join(parsed.parts, i, len);
                for (String ty : typeChain(type)) {
                    MetaEntry e = tags.get(ty.toLowerCase(Locale.ROOT) + "." + rest);
                    if (e != null) {
                        found = e;
                        used = len;
                        break;
                    }
                }
            }
            if (found == null) {
                String part = parsed.parts.get(i).text;
                List<String> on = new ArrayList<>();
                for (MetaEntry e : tagsNamed(part)) on.add(e.name);
                out.add(new Step(part, null, null, on));
                return out;
            }
            type = found.returns == null ? null : returnType(found.returns);
            out.add(new Step(join(parsed.parts, i, used), found, type, List.of()));
            i += used;
        }
        return out;
    }

    private static String join(List<TagText.Part> parts, int from, int len) {
        StringBuilder b = new StringBuilder();
        for (int k = from; k < from + len; k++) {
            if (k > from) b.append('.');
            b.append(parts.get(k).text);
        }
        return b.toString();
    }

    /** {@code ListTag(PlayerTag)} → {@code ListTag}. */
    static String returnType(String returns) {
        int p = returns.indexOf('(');
        return (p < 0 ? returns : returns.substring(0, p)).strip();
    }

    /** The types whose tags apply to an object of {@code type}, most specific first. Unknown type: every type. */
    public List<String> typeChain(String type) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (type == null || objects.get(type.toLowerCase(Locale.ROOT)) == null) {
            for (MetaEntry o : all(MetaEntry.OBJECT)) out.add(o.name);
            return new ArrayList<>(out);
        }
        addChain(type, out, 0);
        out.add("ObjectTag");
        out.add("ElementTag");
        return new ArrayList<>(out);
    }

    private void addChain(String type, Set<String> out, int depth) {
        MetaEntry o = objects.get(type.toLowerCase(Locale.ROOT));
        if (o == null || depth > 12 || !out.add(o.name)) return;
        if (o.implementsTypes != null) for (String impl : o.implementsTypes) addChain(impl, out, depth + 1);
        if (o.base != null && !o.base.equalsIgnoreCase("none")) addChain(o.base, out, depth + 1);
    }

    // ---- mechanisms -----------------------------------------------------------------------------------------------

    /** {@code PlayerTag.health}, {@code player.health} or just {@code health} (every object's mechanism of that name). */
    public List<MetaEntry> mechanisms(String query) {
        String q = query.toLowerCase(Locale.ROOT).strip();
        MetaEntry exact = mechanisms.get(q);
        if (exact != null) return List.of(exact);
        int dot = q.lastIndexOf('.');
        if (dot > 0) {
            MetaEntry type = objectType(q.substring(0, dot));
            String name = q.substring(dot + 1);
            if (type != null) {
                List<MetaEntry> out = new ArrayList<>();
                for (String ty : typeChain(type.name)) {
                    MetaEntry e = mechanisms.get(ty.toLowerCase(Locale.ROOT) + "." + name);
                    if (e != null) out.add(e);
                }
                return out;
            }
            q = name;
        }
        return mechanismsByName.getOrDefault(q, List.of());
    }

    public boolean isMechanismName(String name) {
        return mechanismsByName.containsKey(name.toLowerCase(Locale.ROOT));
    }

    // ---- object types, languages ----------------------------------------------------------------------------------

    /** By name ({@code PlayerTag}, {@code player}) or prefix ({@code p}). */
    public MetaEntry objectType(String query) {
        String q = query.toLowerCase(Locale.ROOT).strip();
        MetaEntry e = objects.get(q);
        if (e == null) e = objects.get(q + "tag");
        if (e == null) {
            for (MetaEntry o : all(MetaEntry.OBJECT)) if (q.equals(o.prefix)) return o;
        }
        return e;
    }

    public MetaEntry language(String query) {
        String q = query.toLowerCase(Locale.ROOT).strip();
        MetaEntry e = languages.get(q);
        if (e != null) return e;
        for (MetaEntry l : all(MetaEntry.LANGUAGE)) if (l.cleanName().contains(q)) return l;
        return null;
    }

    // ---- events ---------------------------------------------------------------------------------------------------

    /** An event line split into words and switches ({@code with:diamond_pickaxe}). */
    public record EventLine(String[] words, Map<String, String> switches) {}

    /** Splits an event line (without {@code on}/{@code after}) into words and switches (SharpDenizenTools rules). */
    public EventLine eventLine(String line) {
        Set<String> notSwitches = dataValues("not_switches");
        List<String> words = new ArrayList<>();
        Map<String, String> switches = new LinkedHashMap<>();
        for (String part : line.strip().split(" +")) {
            if (part.isEmpty()) continue;
            int c = part.indexOf(':');
            String before = c < 0 ? "" : part.substring(0, c);
            if (c >= 0 && !notSwitches.contains(before.toLowerCase(Locale.ROOT)) && !before.chars().allMatch(Character::isDigit)) {
                switches.put(before.toLowerCase(Locale.ROOT), part.substring(c + 1));
            } else {
                words.add(part.toLowerCase(Locale.ROOT));
            }
        }
        return new EventLine(words.toArray(new String[0]), switches);
    }

    /** Strips {@code on }/{@code after } from a world script's event key. */
    public static String stripOn(String key) {
        String k = key.strip();
        String low = k.toLowerCase(Locale.ROOT);
        if (low.startsWith("on ")) return k.substring(3).strip();
        if (low.startsWith("after ")) return k.substring(6).strip();
        return k;
    }

    /** A documented event an event line matches, with the switches it does not know. */
    public record EventMatch(MetaEntry event, String format, int score, List<String> unknownSwitches) {}

    /**
     * The documented events that match {@code line} (without {@code on}): full matches first (fewest unknown switches,
     * most literal words), or, with no full match, partial matches (score at most 3).
     */
    public List<EventMatch> matchEvent(String line) {
        EventLine el = eventLine(stripOn(line));
        List<EventMatch> full = new ArrayList<>();
        List<EventMatch> partial = new ArrayList<>();
        for (Map.Entry<MetaEntry, List<EventMatcher>> en : eventMatchers.entrySet()) {
            EventMatcher best = null;
            int bestScore = 0;
            boolean bestFull = false;
            for (EventMatcher m : en.getValue()) {
                int s = m.match(el.words(), false);
                if (s > 0 && (!bestFull || m.literals() > best.literals())) {
                    best = m;
                    bestScore = s;
                    bestFull = true;
                } else if (!bestFull && s == 0) {
                    int p = m.match(el.words(), true);
                    if (p > bestScore) {
                        best = m;
                        bestScore = p;
                    }
                }
            }
            if (best == null) continue;
            EventMatch match = new EventMatch(en.getKey(), best.format(), bestFull ? 10 + best.literals() : bestScore,
                    unknownSwitches(en.getKey(), el.switches()));
            (bestFull ? full : partial).add(match);
        }
        Comparator<EventMatch> order = Comparator.<EventMatch>comparingInt(m -> m.unknownSwitches().size())
                .thenComparing(Comparator.comparingInt(EventMatch::score).reversed());
        if (!full.isEmpty()) {
            full.sort(order);
            return full;
        }
        partial.sort(order);
        return partial;
    }

    private List<String> unknownSwitches(MetaEntry ev, Map<String, String> switches) {
        List<String> out = new ArrayList<>();
        Set<String> global = dataValues("global_switches");
        for (String s : switches.keySet()) {
            boolean ok = switch (s) {
                case "flagged", "permission" -> ev.player != null && !ev.player.isBlank();
                case "assigned" -> ev.npc != null && !ev.npc.isBlank();
                case "in", "location_flagged" -> Boolean.TRUE.equals(ev.location);
                case "cancelled", "ignorecancelled" -> Boolean.TRUE.equals(ev.cancellable);
                case "priority", "chance", "server_flagged" -> true;
                default -> eventSwitches.get(ev).contains(s) || global.contains(s);
            };
            if (!ok) out.add(s);
        }
        return out;
    }

    // ---- actions --------------------------------------------------------------------------------------------------

    /** The action an assignment script's {@code on <action>} key names, or null. Fill-ins ({@code <name>}) match a word. */
    public MetaEntry action(String key) {
        String k = key.toLowerCase(Locale.ROOT).strip();
        if (k.startsWith("on ")) k = k.substring(3).strip();
        for (MetaEntry a : all(MetaEntry.ACTION)) {
            for (String form : a.actions) {
                String f = form.toLowerCase(Locale.ROOT).strip();
                if (f.equals(k)) return a;
                int lt = f.indexOf('<');
                int gt = f.indexOf('>', lt + 1);
                if (lt >= 0 && gt > lt) {
                    String regex = java.util.regex.Pattern.quote(f.substring(0, lt)) + "\\S+" + java.util.regex.Pattern.quote(f.substring(gt + 1));
                    if (k.matches(regex)) return a;
                }
            }
        }
        return null;
    }

    // ---- search ---------------------------------------------------------------------------------------------------

    public record Hit(MetaEntry entry, int score) {}

    /**
     * Name-first search in the spirit of DenizenMetaBot: an exact name scores highest, then a name containing the
     * query, a synonym, the group or short text, then the description. {@code type} limits it to one meta type.
     */
    public List<Hit> search(String query, String type, int limit) {
        String q = query.toLowerCase(Locale.ROOT).strip();
        if (q.startsWith("<") && q.endsWith(">")) q = q.substring(1, q.length() - 1);
        if (q.isEmpty()) return List.of();
        List<Hit> hits = new ArrayList<>();
        for (MetaEntry e : data.entries) {
            if (type != null && !type.equals(e.type)) continue;
            int s = score(e, q);
            if (s > 0) hits.add(new Hit(e, s));
        }
        hits.sort(Comparator.comparingInt(Hit::score).reversed().thenComparing(h -> h.entry().cleanName().length()));
        return hits.size() > limit ? hits.subList(0, limit) : hits;
    }

    private static int score(MetaEntry e, String q) {
        String clean = e.cleanName();
        List<String> names = new ArrayList<>();
        names.add(clean);
        if (e.events != null) for (String ev : e.events) names.add(ev.toLowerCase(Locale.ROOT));
        if (e.actions != null) for (String a : e.actions) names.add(a.toLowerCase(Locale.ROOT));
        if (MetaEntry.MECHANISM.equals(e.type)) names.add(e.name.toLowerCase(Locale.ROOT));
        if (MetaEntry.TAG.equals(e.type)) {
            int dot = clean.indexOf('.');
            if (dot >= 0) names.add(clean.substring(dot + 1));
        }
        for (String n : names) if (n.equals(q)) return 100;
        for (String n : names) if (n.contains(q)) return 90 - Math.min(30, n.length() - q.length());
        if (e.synonyms != null) {
            for (String s : e.synonyms) if (s.equals(q)) return 80;
            for (String s : e.synonyms) if (s.contains(q)) return 70;
        }
        if (contains(e.group, q) || contains(e.shortDescription, q) || contains(e.triggers, q)) return 50;
        if (contains(e.description, q)) return 30;
        // every word somewhere
        String[] words = q.split("\\s+");
        if (words.length > 1) {
            String all = (clean + " " + e.group + " " + e.shortDescription + " " + e.triggers + " " + e.description).toLowerCase(Locale.ROOT);
            for (String w : words) if (!all.contains(w)) return 0;
            return 20;
        }
        return 0;
    }

    private static boolean contains(String text, String q) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(q);
    }

    static String before(String s, String sep) {
        int i = s.indexOf(sep);
        return i < 0 ? s : s.substring(0, i);
    }
}
