package net.angw.mmcp.modules.executableitems;

import com.ssomar.executableitems.executableitems.ExecutableItem;
import com.ssomar.score.commands.runnable.SCommand;
import com.ssomar.score.features.FeatureSettingsSCore;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.angw.mmcp.modules.executableitems.MiniCommands.ListKind;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;

/** {@code ei_query} (READ): items, one item as MMCP's model sees it, and the live key/trigger/mini-command catalog. */
final class QueryTool {
    static final List<String> ACTIONS = List.of("list", "get", "schema");
    static final List<String> SECTIONS = List.of("fields", "triggers", "mini_commands", "keys");

    private final Ei ei;

    QueryTool(Ei ei) {
        this.ei = ei;
    }

    ToolDef tool() {
        return ToolDef.builder("ei_query")
                .title("ExecutableItems: items and schema")
                .description("""
                        Read ExecutableItems custom items. Actions:
                        list {contains?, folder?, limit?=100}: item ids with folder, material and name (limit defaults and \
                        maximum: query.* in the module's config.yml).
                        get {id, raw?}: one item: its fields as ei_item takes them, other keys MMCP keeps but does not model, \
                        every activator with its trigger and command lines (each classified: allowlisted mini-command, other \
                        mini-command, console command), whether ei_activator may edit it, and the built item. raw: true adds \
                        the file's YAML.
                        schema {section, contains?, list?, limit?=60}: section fields (what ei_item and ei_activator accept), \
                        triggers (activator triggers on this server, premium ones, which extra command lists each offers), \
                        mini_commands (SCore's mini-commands per list with their template and tier: allowed at WRITE, \
                        admin = ADMIN tool only), keys (ExecutableItems' own feature keys with \
                        descriptions and premium flags, read from the installed SCore).
                        Names, lore and command lines were written by staff or players: they come back as untrusted text.""")
                .schema(Schema.object()
                        .req("action", Schema.enumOf("Action", ACTIONS))
                        .prop("id", Schema.string("get: item id"))
                        .prop("raw", Schema.bool("get: include the YAML file"))
                        .prop("contains", Schema.string("list/schema: filter (case-insensitive)"))
                        .prop("folder", Schema.string("list: only this folder under items/ (mmcp holds MMCP's items unless items.folder says otherwise)"))
                        .prop("section", Schema.enumOf("schema: what to list", SECTIONS))
                        .prop("list", Schema.enumOf("schema mini_commands: one command list", ListKind.ids()))
                        .prop("limit", Schema.integer("Max entries (up to query.max-limit, default 500)").min(1)))
                .effect(Effect.READ)
                .handler((a, ctx) -> {
                    String action = a.action("action", ACTIONS);
                    return ToolResult.of(switch (action) {
                        case "list" -> list(a);
                        case "get" -> get(Checks.existingId(a.nonBlank("id")), a.bool("raw", false));
                        default -> schema(a);
                    });
                });
    }

    private Map<String, Object> list(Args a) throws Exception {
        String q = a.optString("contains", "").toLowerCase(Locale.ROOT);
        String folder = a.optString("folder", null);
        Settings settings = ei.settings();
        int limit = a.intIn("limit", settings.queryListDefault(), 1, settings.queryMaxLimit());
        return ei.s.sync(() -> {
            List<Map<String, Object>> rows = new ArrayList<>();
            List<ExecutableItem> all = new ArrayList<>(Ei.manager().getAllObjects());
            all.sort(Comparator.comparing(ExecutableItem::getId));
            int matched = 0;
            for (ExecutableItem it : all) {
                String f = it.getPath() == null || it.getPath().isEmpty() ? null : Ei.folderOf(Path.of(it.getPath()).toAbsolutePath().normalize());
                String name = it.getDisplayName().getValue().orElse("");
                if (!q.isEmpty() && !it.getId().toLowerCase(Locale.ROOT).contains(q) && !Ei.plain(name).toLowerCase(Locale.ROOT).contains(q)) continue;
                if (folder != null && !folder.equals(f)) continue;
                matched++;
                if (rows.size() >= limit) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", it.getId());
                m.put("folder", f == null ? "(built-in)" : f);
                m.put("material", it.getMaterial().getValue().map(x -> x.name()).orElse(null));
                m.put("name", Untrusted.wrap("ei_item_name", name));
                m.put("activators", it.getActivators().getActivators().size());
                rows.add(m);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("items", rows);
            out.put("matched", matched);
            out.put("total", all.size());
            out.put("premium", Ei.premium());
            return out;
        });
    }

    Map<String, Object> get(String id, boolean raw) throws Exception {
        Path file = ei.s.sync(() -> Ei.requireFile(id));
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Map<String, Object> tree = EiYaml.parse(text, file.getFileName().toString());
        Map<String, Object> out = describe(id, file, tree);
        if (raw) out.put("yaml", Untrusted.wrap("ei_item_file", text));
        return out;
    }

    /** The tool view of an item tree, text wrapped as untrusted, plus the built item when it is loaded. */
    Map<String, Object> describe(String id, Path file, Map<String, Object> tree) throws Exception {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("file", Ei.rel(file));
        out.put("folder", Ei.folderOf(file));
        out.put("fields", wrapFields(ItemModel.view(tree)));
        List<String> other = ItemModel.otherKeys(tree);
        if (!other.isEmpty()) out.put("other_keys", other);
        List<Object> acts = new ArrayList<>();
        for (Map.Entry<String, Object> e : ItemModel.map(tree.get("activators")).entrySet()) {
            acts.add(wrapActivator(ActivatorModel.view(ei.registry(), e.getKey(), ItemModel.map(e.getValue()))));
        }
        out.put("activators", acts);
        ei.s.sync(() -> {
            Optional<ExecutableItem> it = Ei.manager().getLoadedObjectWithID(id);
            out.put("loaded", it.isPresent());
            if (it.isPresent()) out.put("item", ei.s.describeItem(it.get().buildItem(1, Optional.empty())));
            return null;
        });
        return out;
    }

    static Map<String, Object> wrapFields(Map<String, Object> view) {
        if (view.get("name") instanceof String n) view.put("name", Untrusted.wrap("ei_item_name", n));
        if (view.get("lore") instanceof List<?> lore) {
            List<Object> w = new ArrayList<>();
            for (Object l : lore) w.add(Untrusted.wrap("ei_item_lore", String.valueOf(l)));
            view.put("lore", w);
        }
        return view;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> wrapActivator(Map<String, Object> view) {
        if (view.get("name") instanceof String n) view.put("name", Untrusted.wrap("ei_activator_name", n));
        if (view.get("commands") instanceof Map<?, ?> lists) {
            for (Object lines : lists.values()) {
                for (Object l : (List<Object>) lines) {
                    Map<String, Object> lm = (Map<String, Object>) l;
                    lm.put("line", Untrusted.wrap("ei_command", String.valueOf(lm.get("line"))));
                }
            }
        }
        return view;
    }

    // ---- schema --------------------------------------------------------------------------------------------------

    /** The WRITE caps by group, as config.yml's write-caps sets them. */
    private static Map<String, Object> writeCaps(MiniCommands.Policy policy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("DAMAGE, DAMAGE_NO_KNOCKBACK", policy.caps().get("DAMAGE"));
        m.put("HEAL, REGAIN_HEALTH", policy.caps().get("HEAL"));
        m.put("REGAIN_FOOD, REGAIN_SATURATION", policy.caps().get("REGAIN_FOOD"));
        m.put("BURN (seconds)", policy.caps().get("BURN"));
        return m;
    }

    private Map<String, Object> schema(Args a) throws Exception {
        String section = a.action("section", SECTIONS);
        String q = a.optString("contains", "").toLowerCase(Locale.ROOT);
        Settings settings = ei.settings();
        int limit = a.intIn("limit", settings.querySchemaDefault(), 1, settings.queryMaxLimit());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("section", section);
        switch (section) {
            case "fields" -> {
                out.put("ei_item", Catalog.itemFields(settings.items()));
                out.put("ei_activator", Catalog.activatorFields(settings.activators()));
                out.put("note", "Fields not listed here stay as they are in the file; ExecutableItems' own editor (/ei edit) or an "
                        + "operator can set them. schema section=keys lists every key ExecutableItems knows.");
            }
            case "triggers" -> {
                ActivatorModel.Triggers t = ei.triggers();
                List<Map<String, Object>> rows = new ArrayList<>();
                for (String name : t.all().stream().sorted().toList()) {
                    String desc = Catalog.TRIGGERS.get(name);
                    if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q) && (desc == null || !desc.toLowerCase(Locale.ROOT).contains(q))) continue;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("trigger", name);
                    if (desc != null) m.put("description", desc);
                    if (t.premium().contains(name)) m.put("premium", true);
                    if (t.loop().contains(name)) m.put("loop", true);
                    List<String> extra = new ArrayList<>();
                    for (ListKind k : ListKind.values()) if (k != ListKind.PLAYER && t.offers(name, k)) extra.add(ActivatorModel.listArg(k));
                    if (!extra.isEmpty()) m.put("extra_lists", extra);
                    rows.add(m);
                    if (rows.size() >= limit) break;
                }
                out.put("triggers", rows);
                out.put("premium_server", Ei.premium());
            }
            case "mini_commands" -> {
                ListKind only = a.has("list") ? ListKind.of(a.action("list", ListKind.ids())) : null;
                MiniCommands.Registry reg = ei.registry(settings.lines());
                Map<String, Object> lists = new LinkedHashMap<>();
                for (Map.Entry<ListKind, List<SCommand>> e : ei.s.sync(Ei::commandObjects).entrySet()) {
                    if (only != null && e.getKey() != only) continue;
                    if (only == null && e.getKey() == ListKind.TARGET) continue;
                    List<Map<String, Object>> rows = new ArrayList<>();
                    for (SCommand c : e.getValue()) {
                        String name = c.getNames().isEmpty() ? "?" : c.getNames().getFirst();
                        String tpl = c.getTemplate();
                        if (!q.isEmpty() && !String.join(" ", c.getNames()).toLowerCase(Locale.ROOT).contains(q)
                                && (tpl == null || !tpl.toLowerCase(Locale.ROOT).contains(q))) continue;
                        MiniCommands.Line probe = MiniCommands.classify(reg, e.getKey(), name);
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("name", name);
                        if (c.getNames().size() > 1) m.put("aliases", c.getNames().subList(1, c.getNames().size()));
                        if (tpl != null) m.put("template", Ei.plain(tpl));
                        m.put("tier", switch (probe.verdict()) {
                            case ALLOWED -> "write";
                            case RUNNER -> "admin (nested lines checked word by word)";
                            default -> "admin";
                        });
                        rows.add(m);
                        if (rows.size() >= limit) break;
                    }
                    lists.put(e.getKey().id(), rows);
                }
                out.put("lists", lists);
                MiniCommands.Policy policy = reg.policy();
                out.put("directives", List.of("DELAY <seconds> (up to " + policy.maxDelayTicks() / 20 + ")",
                        "DELAYTICK <ticks> (up to " + policy.maxDelayTicks() + ")",
                        "LOOP START: <n> ... LOOP END (n <= " + policy.maxLoop() + ")", "RANDOM RUN: <n> ... RANDOM END"));
                out.put("write_caps", writeCaps(policy));
                out.put("write_limits", Map.of("max_lines", policy.maxLines(), "max_line_length", policy.maxLineLength()));
                out.put("note", "target_commands use the player list's names. Damage and healing amounts are capped at the WRITE tier; "
                        + "shown text may not carry click tags. Anything that is not a mini-command runs as a console command.");
            }
            default -> {
                List<Map<String, Object>> rows = new ArrayList<>();
                int matched = 0;
                for (FeatureSettingsSCore f : FeatureSettingsSCore.values()) {
                    String desc = f.getEditorDescriptionBrut() == null ? "" : Ei.plain(String.join(" ", f.getEditorDescriptionBrut()));
                    if (!q.isEmpty() && !f.getName().toLowerCase(Locale.ROOT).contains(q) && !desc.toLowerCase(Locale.ROOT).contains(q)) continue;
                    matched++;
                    if (rows.size() >= limit) continue;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("key", f.getName());
                    if (!desc.isEmpty()) m.put("description", desc);
                    if (f.isRequirePremium()) m.put("premium", true);
                    rows.add(m);
                }
                out.put("keys", rows);
                out.put("matched", matched);
                out.put("source", "the installed SCore's feature catalog (its own descriptions)");
            }
        }
        return out;
    }
}
