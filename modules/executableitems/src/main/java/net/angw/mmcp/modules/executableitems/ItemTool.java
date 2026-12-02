package net.angw.mmcp.modules.executableitems;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;

/**
 * {@code ei_item} (WRITE): create, edit and clone items through {@link ItemModel}: appearance and stats only, never raw
 * YAML and never command lines. New items go to {@code items/<items.folder>/<id>.yml} (default items/mmcp); edits change the item's own file in place
 * and keep every key the model does not know. Each change is checked by ExecutableItems' own loader, backed up first
 * ({@code ei_restore}) and read back after ExecutableItems reloaded (and rewrote) the file.
 */
final class ItemTool {
    static final List<String> ACTIONS = List.of("create", "edit", "clone");

    private final Ei ei;
    private final QueryTool query;

    ItemTool(Ei ei, QueryTool query) {
        this.ei = ei;
        this.query = query;
    }

    /** Size limits are config.yml's (items.*) and checked when the call runs, so a reload applies; the schema names the defaults. */
    static Schema.ObjectSchema fields(Schema.ObjectSchema o) {
        return o.prop("name", Schema.string("Display name (& colours or MiniMessage colours); up to items.max-name-length characters (default 256)"))
                .prop("lore", Schema.array(Schema.string(null), "Lore lines; up to items.max-lore-lines lines (default 32) of "
                        + "items.max-lore-line-length characters (default 256)"))
                .prop("material", Schema.string("e.g. DIAMOND_SWORD"))
                .prop("glow", Schema.bool(null))
                .prop("unbreakable", Schema.bool(null))
                .prop("disable_stack", Schema.bool(null))
                .prop("keep_on_death", Schema.bool(null))
                .prop("usage", Schema.integer("-1 unlimited, or uses before it is used up (up to items.max-usage, default 1000000)").min(-1))
                .prop("custom_model_data", Schema.integer(null).range(0, 16_777_215))
                .prop("item_model", Schema.string("e.g. minecraft:diamond_sword"))
                .prop("durability", Schema.integer("Custom maximum durability (up to items.max-durability, default 1000000)").min(1))
                .prop("enchantments", Schema.anyObject("enchantment -> level, e.g. {\"sharpness\": 3}; replaces all (levels up to "
                        + "items.max-enchantment-level, default 255)"))
                .prop("attributes", Schema.array(Schema.anyObject("{attribute, amount, operation?, slot?}"), "Replaces all attributes (up to "
                        + "items.max-attributes, default 16)"))
                .prop("hide", Schema.array(Schema.enumOf(null, List.copyOf(ItemModel.HIDERS.keySet())), "Tooltip parts to hide"));
    }

    ToolDef tool() {
        return ToolDef.builder("ei_item")
                .title("ExecutableItems: create or edit an item")
                .description("""
                        Create, edit or clone an ExecutableItems item's appearance and stats (ei_query schema section=fields). \
                        Actions: create {id, material, name?, lore?, ...}: a new file items/mmcp/<id>.yml (the folder is \
                        items.folder in the module's config.yml; id: letters, digits, \
                        '_' or '-'; unique across all folders); edit {id, ...fields}: changes only the fields given, keeps \
                        everything else; clone {from, id, ...fields?}: a new item with another item's appearance and stats, \
                        without its activators and without the console commands its conditions run (not_cloned lists \
                        them). Abilities are activators (ei_activator). ExecutableItems checks every change first; force: \
                        true writes despite new load errors. Backed up before each change (ei_restore); the result is the \
                        item as ExecutableItems reloaded it. A name may not contain '+++' or '<+' (SCore puts the name \
                        into command lines). An item whose conditions run console commands can be edited only at ADMIN.""")
                .schema(fields(Schema.object()
                        .req("action", Schema.enumOf("Action", ACTIONS))
                        .req("id", Schema.string("The item id (the new id for create and clone)"))
                        .prop("from", Schema.string("clone: the item to copy"))
                        .prop("force", Schema.bool("Write even if ExecutableItems reports new load errors"))))
                .effect(Effect.WRITE)
                .handler((a, ctx) -> ToolResult.of(run(a, ctx)));
    }

    private Map<String, Object> run(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", ACTIONS);
        boolean force = a.bool("force", false);
        synchronized (ei.writeLock) {
            String id;
            Path file;
            Map<String, Object> before;
            Map<String, Object> tree;
            List<String> notCloned = List.of();
            if (action.equals("edit")) {
                id = Checks.existingId(a.nonBlank("id"));
                file = ei.s.sync(() -> Ei.requireFile(id));
                before = Ei.readTree(file);
                refuseConditionCommands(id, before, ctx);
                tree = ItemModel.deepCopy(before);
            } else {
                id = Checks.newId(a.nonBlank("id"));
                file = ei.s.sync(() -> {
                    if (Ei.manager().getLoadedObjectWithID(id).isPresent() || Ei.fileOf(id) != null) {
                        throw new ToolError(ErrorCode.INVALID_ARGUMENT, "An ExecutableItem '" + id + "' already exists",
                                "Pick another id, or edit it with action=edit");
                    }
                    return ei.newItemsDir().resolve(id + ".yml");
                });
                if (Files.exists(file)) throw ToolError.invalid(Ei.rel(file) + " already exists");
                before = null;
                if (action.equals("clone")) {
                    String from = Checks.existingId(a.nonBlank("from"));
                    Path src = ei.s.sync(() -> Ei.requireFile(from));
                    Map<String, Object> source = Ei.readTree(src);
                    tree = ItemModel.cloneOf(source);
                    notCloned = ItemModel.notCloned(source);
                } else {
                    if (!a.has("material")) throw ToolError.invalid("'material' is required for a new item");
                    tree = ItemModel.fresh();
                }
            }
            List<String> changed;
            boolean anyField = false;
            for (String f : ItemModel.FIELDS) anyField |= a.has(f);
            if (action.equals("clone") && !anyField) changed = List.of();
            else changed = ItemModel.apply(tree, a, ei.s.sync(Ei::names), ei.settings().items());

            Ei.Written w = ei.write("ei_item " + action + " " + id, id, file, before, tree, force);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("action", action);
            out.put("changed", changed);
            out.put("backup", w.backup());
            out.put("loaded", w.loaded());
            if (!w.loadErrors().isEmpty()) out.put("load_errors", Ei.wrapErrors(w.loadErrors()));
            if (!w.loaded()) out.put("warning", "ExecutableItems did not load the item; see the server log or ei_query get");
            if (!notCloned.isEmpty()) {
                // Key paths come from the source file: untrusted, like every other text read from it.
                List<Object> keys = new ArrayList<>();
                for (String k : notCloned) keys.add(Untrusted.wrap("ei_key", k));
                out.put("not_cloned", keys);
                out.put("not_cloned_note", "Console commands the source item's conditions run when they fail were left out; the "
                        + "conditions themselves were copied. An operator can add such commands in ExecutableItems' editor.");
            }
            out.put("item", query.describe(id, file, w.tree()));
            return out;
        }
    }

    /**
     * Like an activator that holds console lines: below ADMIN, an item whose conditions run console commands when they
     * fail is read-only, since its name, lore or usage can reach those lines through SCore's placeholders.
     */
    private static void refuseConditionCommands(String id, Map<String, Object> tree, CallContext ctx) {
        if (ctx.scope() == Effect.ADMIN) return;
        List<String> lists = ItemModel.notCloned(tree);
        if (lists.isEmpty()) return;
        List<Object> keys = new ArrayList<>();
        for (String k : lists) keys.add(Untrusted.wrap("ei_key", k));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("condition_command_lists", keys);
        throw new ToolError(ErrorCode.FORBIDDEN, "Item " + id + " has conditions that run console commands (" + lists.size()
                + " list" + (lists.size() == 1 ? "" : "s") + ", in details); the WRITE tier may not edit it",
                "An operator can edit it at ADMIN or in ExecutableItems' editor; clone copies it without those commands", details);
    }
}
