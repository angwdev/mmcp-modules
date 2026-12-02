package net.angw.mmcp.modules.executableitems;

import com.ssomar.executableitems.executableitems.ExecutableItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolResult;

/**
 * The first ExecutableItems module's tool names, kept for one release so existing clients and
 * {@code llm.tools} lists keep working. Same arguments and result shape as before.
 */
final class Legacy {
    private final Ei ei;
    private final GiveTool give;

    Legacy(Ei ei, GiveTool give) {
        this.ei = ei;
        this.give = give;
    }

    List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("executableitems_query")
                        .title("ExecutableItems: items (deprecated)")
                        .description("Deprecated: use ei_query. Actions: list {contains?} (configured item ids), inspect {id} (the built item).")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "list", "inspect"))
                                .prop("id", Schema.string(null)).prop("contains", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler((a, ctx) -> ToolResult.of(ei.s.sync(() -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            if (a.action("action", List.of("list", "inspect")).equals("list")) {
                                String q = a.optString("contains", "").toLowerCase(Locale.ROOT);
                                List<String> ids = new ArrayList<>();
                                for (ExecutableItem it : Ei.manager().getAllObjects()) {
                                    if (it.getId().toLowerCase(Locale.ROOT).contains(q)) ids.add(it.getId());
                                }
                                ids.sort(null);
                                m.put("items", ids);
                            } else {
                                String id = Checks.existingId(a.nonBlank("id"));
                                m.put("id", id);
                                m.put("item", ei.s.describeItem(Ei.item(id).buildItem(1, Optional.empty())));
                            }
                            return m;
                        }))),
                ToolDef.builder("executableitems_edit")
                        .title("ExecutableItems: give (deprecated)")
                        .description("Deprecated: use ei_give. Gives an online player a configured ExecutableItem (give {player, id, amount?=1}). "
                                + "Leftovers that do not fit are reported, not dropped.")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "give"))
                                .req("player", Schema.string(null)).req("id", Schema.string(null))
                                .prop("amount", Schema.integer(null).range(1, 64)))
                        .effect(Effect.WRITE)
                        .handler((a, ctx) -> {
                            a.action("action", List.of("give"));
                            Map<String, Object> raw = new HashMap<>(a.raw());
                            Map<String, Object> r = give.give(new Args(raw), "player");
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("player", r.get("to"));
                            m.put("given", r.get("given"));
                            if (r.containsKey("did_not_fit")) m.put("did_not_fit", r.get("did_not_fit"));
                            return ToolResult.of(m);
                        }));
    }
}
