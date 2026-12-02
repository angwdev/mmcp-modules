package net.angw.mmcp.modules.denizen;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.angw.mmcp.modules.denizen.check.Finding;
import net.angw.mmcp.modules.denizen.check.ScriptChecker;
import net.angw.mmcp.modules.denizen.meta.Meta;
import net.angw.mmcp.modules.denizen.meta.MetaEntry;
import net.angw.mmcp.modules.denizen.meta.MetaPages;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;

/** {@code denizen_meta} and {@code denizen_script_check}: Denizen's own documentation, looked up and applied (READ). */
final class MetaTools {
    static final List<String> ACTIONS = List.of("command", "tag", "event", "mechanism", "object", "language", "action", "search");
    static final List<String> TYPES = List.of(MetaEntry.COMMAND, MetaEntry.TAG, MetaEntry.EVENT, MetaEntry.MECHANISM, "object",
            MetaEntry.LANGUAGE, MetaEntry.ACTION);

    private final DenizenHost host;

    MetaTools(DenizenHost host) {
        this.host = host;
    }

    private MetaPages pages() {
        return new MetaPages(host.meta());
    }

    ToolDef meta() {
        return ToolDef.builder("denizen_meta")
                .title("Denizen: look up commands, tags, events, mechanisms")
                .description("""
                        Denizen's official reference (meta docs of the installed build), for writing correct scripts. \
                        Actions, all with query:
                        - command {query: narrate}: syntax, argument counts, description, usage examples, related tags.
                        - tag {query: <player.inventory.size>}: follows the tag part by part and returns each part's return type \
                        and the last tag's documentation; a bare name ('flag') lists every object that has it.
                        - event {query: 'on player breaks block with:stone'}: which documented events the line matches, the \
                        switches they accept, context tags and determinations.
                        - mechanism {query: 'PlayerTag.health' or 'health'}; object {query: PlayerTag, player or a prefix}; \
                        language {query: 'script containers'}; action {query: 'on click'} (assignment scripts).
                        - search {query, type?, limit?}: name-first search over everything (limit default 10, at most 50 by \
                        default).
                        Each result has a uri for the full page (resources/read or docs_get).""")
                .schema(Schema.object()
                        .req("action", Schema.enumOf("What to look up", ACTIONS))
                        .req("query", Schema.string("Name, tag, event line or search text").maxLength(300))
                        .prop("type", Schema.enumOf("search: only this meta type", TYPES))
                        .prop("limit", Schema.integer("search: results (default 10)").min(1)))
                .effect(Effect.READ)
                .handler((a, ctx) -> ToolResult.of(lookup(a)));
    }

    private Map<String, Object> lookup(Args a) {
        String action = a.action("action", ACTIONS);
        String q = a.nonBlank("query");
        Meta m = host.meta();
        MetaPages p = pages();
        Settings cfg = host.cfg;
        Map<String, Object> out = new LinkedHashMap<>();
        switch (action) {
            case "command" -> {
                MetaEntry e = m.command(q.split("\\s+")[0]);
                if (e == null) throw notFound("command", q, MetaEntry.COMMAND);
                out.put("command", full(e, p));
            }
            case "tag" -> tag(q, m, p, out, cfg.metaTagsNamed());
            case "event" -> {
                List<Meta.EventMatch> ms = m.matchEvent(q);
                if (ms.isEmpty()) throw notFound("event matching", q, MetaEntry.EVENT);
                boolean full = ms.getFirst().score() > 3;
                out.put("matched", full);
                if (!full) out.put("note", "No documented event matches the whole line; these match its start (incomplete line?).");
                List<Object> list = new ArrayList<>();
                for (Meta.EventMatch em : ms.subList(0, Math.min(cfg.metaEventMatches(), ms.size()))) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("event", em.event().name);
                    x.put("matched_form", em.format());
                    if (!em.unknownSwitches().isEmpty()) x.put("unknown_switches", em.unknownSwitches());
                    x.put("uri", p.uri(em.event()));
                    list.add(x);
                }
                out.put("matches", list);
                out.put("best", full(ms.getFirst().event(), p));
            }
            case "mechanism" -> {
                List<MetaEntry> ms = m.mechanisms(q);
                if (ms.isEmpty()) throw notFound("mechanism", q, MetaEntry.MECHANISM);
                List<Object> list = new ArrayList<>();
                int max = cfg.metaMechanisms();
                for (MetaEntry e : ms.subList(0, Math.min(max, ms.size()))) list.add(full(e, p));
                out.put("mechanisms", list);
                if (ms.size() > max) out.put("more", ms.size() - max);
            }
            case "object" -> {
                MetaEntry e = m.objectType(q);
                if (e == null) throw notFound("object type", q, MetaEntry.OBJECT);
                Map<String, Object> d = full(e, p);
                d.put("applies_tags_of", m.typeChain(e.name));
                d.put("tags_page", MetaPages.URI + "tags/" + e.name.toLowerCase(Locale.ROOT));
                d.put("mechanisms_page", MetaPages.URI + "mechanisms/" + e.name.toLowerCase(Locale.ROOT));
                out.put("object", d);
            }
            case "language" -> {
                MetaEntry e = m.language(q);
                if (e == null) throw notFound("language explanation", q, MetaEntry.LANGUAGE);
                out.put("language", full(e, p));
            }
            case "action" -> {
                MetaEntry e = m.action(q);
                if (e == null) throw notFound("assignment action", q, MetaEntry.ACTION);
                out.put("action", full(e, p));
            }
            case "search" -> {
                String type = a.has("type") ? a.action("type", TYPES) : null;
                if ("object".equals(type)) type = MetaEntry.OBJECT;
                List<Meta.Hit> hits = m.search(q, type, a.intIn("limit", cfg.metaSearchDefaultLimit(), 1, cfg.metaSearchMaxLimit()));
                List<Object> list = new ArrayList<>();
                for (Meta.Hit h : hits) list.add(brief(h.entry(), p));
                out.put("results", list);
                if (hits.isEmpty()) out.put("hint", "Nothing matched by name; try docs_search for full-text search of the docs and the Beginner's Guide.");
            }
            default -> throw new IllegalStateException(action);
        }
        String w = host.versionWarning();
        if (w != null) out.put("version_warning", w);
        return out;
    }

    private void tag(String q, Meta m, MetaPages p, Map<String, Object> out, int maxNamed) {
        String t = q.strip();
        if (t.startsWith("<") && t.endsWith(">")) t = t.substring(1, t.length() - 1);
        if (!t.contains(".") && !t.contains("[") && m.tag(t) == null && !m.isTagBase(t.toLowerCase(Locale.ROOT))) {
            List<MetaEntry> named = m.tagsNamed(t);
            if (named.isEmpty()) throw notFound("tag", q, MetaEntry.TAG);
            List<Object> list = new ArrayList<>();
            for (MetaEntry e : named.subList(0, Math.min(maxNamed, named.size()))) list.add(brief(e, p));
            out.put("tags_named_" + t.toLowerCase(Locale.ROOT), list);
            return;
        }
        List<Meta.Step> steps = m.trace(t);
        List<Object> trace = new ArrayList<>();
        MetaEntry last = null;
        boolean complete = true;
        for (Meta.Step st : steps) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("part", st.part());
            if (st.tag() != null) {
                x.put("tag", st.tag().name);
                last = st.tag();
            }
            if (st.type() != null) x.put("returns", st.type());
            if (st.tag() == null && st.type() == null) {
                complete = false;
                x.put("unknown", true);
                if (!st.alsoOn().isEmpty()) x.put("exists_on", st.alsoOn().subList(0, Math.min(10, st.alsoOn().size())));
            }
            trace.add(x);
        }
        out.put("trace", trace);
        out.put("valid", complete);
        if (!complete) {
            out.put("note", "The last part is not a tag of the type before it. If 'exists_on' lists types, the object may need "
                    + "converting first (e.g. .as[player]); otherwise check the spelling with denizen_meta search.");
        }
        if (last != null) out.put("tag", full(last, p));
    }

    private ToolError notFound(String what, String q, String type) {
        List<Meta.Hit> hits = host.meta().search(q.split("\\s+")[0], type, 5);
        List<String> names = new ArrayList<>();
        for (Meta.Hit h : hits) names.add(h.entry().fullName());
        return ToolError.notFound("No " + what + " '" + q + "' in Denizen's meta",
                names.isEmpty() ? "denizen_meta action=search finds entries by partial name" : "Did you mean: " + String.join(", ", names));
    }

    static Map<String, Object> brief(MetaEntry e, MetaPages p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", MetaEntry.OBJECT.equals(e.type) ? "object" : e.type);
        m.put("name", e.fullName());
        String text = e.shortDescription != null ? e.shortDescription : e.triggers != null ? e.triggers : e.description;
        if (text != null) m.put("summary", firstSentence(text));
        if (e.returns != null) m.put("returns", e.returns);
        if (e.deprecated != null) m.put("deprecated", true);
        m.put("uri", p.uri(e));
        return m;
    }

    static String firstSentence(String text) {
        String t = text.replace('\n', ' ').strip();
        int dot = t.indexOf(". ");
        String s = dot > 0 && dot < 200 ? t.substring(0, dot + 1) : t;
        return s.length() > 200 ? s.substring(0, 197) + "..." : s;
    }

    /** Every documented field of an entry (null fields left out). */
    static Map<String, Object> full(MetaEntry e, MetaPages p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", MetaEntry.OBJECT.equals(e.type) ? "object" : e.type);
        m.put("name", e.fullName());
        put(m, "group", e.group);
        put(m, "requires_plugin", e.plugin);
        put(m, "deprecated", e.deprecated);
        put(m, "warnings", e.warnings);
        put(m, "syntax", e.syntax);
        put(m, "short", e.shortDescription);
        if (MetaEntry.COMMAND.equals(e.type)) {
            m.put("min_args", e.required == null ? 0 : e.required);
            m.put("max_args", e.maximum == null ? "unlimited" : e.maximum);
        }
        put(m, "events", e.events);
        put(m, "actions", e.actions);
        put(m, "triggers", e.triggers);
        put(m, "object", e.object);
        put(m, "input", e.input);
        put(m, "returns", e.returns);
        put(m, "prefix", e.prefix);
        put(m, "base", e.base);
        put(m, "implements", e.implementsTypes);
        put(m, "format", e.format);
        put(m, "description", e.description);
        put(m, "switches", e.switches);
        put(m, "context", e.context);
        put(m, "determine", e.determine);
        put(m, "player", e.player);
        put(m, "npc", e.npc);
        put(m, "cancellable", e.cancellable);
        put(m, "has_location", e.location);
        put(m, "mechanism", e.mechanism);
        put(m, "tags", e.tags);
        put(m, "usage", e.usages);
        put(m, "examples", e.examples);
        put(m, "synonyms", e.synonyms);
        m.put("uri", p.uri(e));
        put(m, "source", e.source);
        return m;
    }

    private static void put(Map<String, Object> m, String k, Object v) {
        if (v == null) return;
        if (v instanceof List<?> l && l.isEmpty()) return;
        m.put(k, v);
    }

    ToolDef check() {
        return ToolDef.builder("denizen_script_check")
                .title("Denizen: check a script without loading it")
                .description("""
                        Lints a Denizen script (.dsc text) against the installed build's meta and the running server, without \
                        loading it: YAML layout and indentation, container types and their keys, unknown or deprecated commands, \
                        argument counts, unknown tag bases and parts, event lines and switches, assignment actions, mechanism \
                        names, undefined <[definitions]>, script names already used by another loaded file, run/inject targets. \
                        Returns line-numbered findings: error (Denizen will refuse or misread it), warning (very likely a \
                        mistake), minor (style). ok=true means no errors. At most 200 findings are listed by default, the \
                        most severe first chosen; 'truncated' counts the rest. Pass path (as for denizen_script) when the text will \
                        replace that file, so its own scripts are not reported as duplicates.""")
                .schema(Schema.object()
                        .req("content", Schema.string("The script text (at most 256 KB by default)"))
                        .prop("path", Schema.string("File under plugins/Denizen/scripts/mmcp/ this text is for, e.g. shop/greeter.dsc").maxLength(200))
                        .prop("include_minor", Schema.bool("Also list minor (style) findings; default true")))
                .effect(Effect.READ)
                .handler((a, ctx) -> {
                    String content = a.string("content");
                    ScriptFiles.checkSize(content, host.cfg.scriptMaxBytes());
                    String own = null;
                    if (a.has("path")) own = ScriptFiles.resolve(DenizenHost.mmcpFolder(), a.string("path")).toFile().getCanonicalPath();
                    ScriptChecker.Result r = host.checker(own).check(content);
                    return ToolResult.of(result(r, a.bool("include_minor", true), host.versionWarning()));
                });
    }

    static Map<String, Object> result(ScriptChecker.Result r, boolean minor, String versionWarning) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", r.ok());
        m.put("errors", r.errors());
        m.put("warnings", r.warnings());
        m.put("minor", r.minor());
        m.put("scripts", r.scripts());
        List<Object> fs = new ArrayList<>();
        for (Finding f : r.findings()) if (minor || !f.severity().equals(Finding.MINOR)) fs.add(f.toMap());
        m.put("findings", fs);
        if (r.truncated() > 0) m.put("truncated", r.truncated());
        if (versionWarning != null) m.put("version_warning", versionWarning);
        return m;
    }
}
