package net.angw.mmcp.modules.citizens;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;

/**
 * The first Citizens module's tool names, kept for one release so existing clients and {@code llm.tools}
 * lists keep working. Same arguments as before; each call runs the matching {@code npc_*} handler.
 */
final class Legacy {
    private static final List<String> EDIT = List.of("create", "spawn", "despawn", "teleport", "rename", "skin", "equip",
            "hologram_lines", "look_close", "protected");

    private final NpcTools tools;
    private final RemoveRestore removal;
    private final Npcs npcs;

    Legacy(Npcs npcs, NpcTools tools, RemoveRestore removal) {
        this.npcs = npcs;
        this.tools = tools;
        this.removal = removal;
    }

    List<ToolDef> tools() {
        ToolDef query = tools.query();
        ToolDef create = tools.create();
        ToolDef edit = tools.edit();
        return List.of(
                ToolDef.builder("citizens_query")
                        .title("Citizens: NPCs (deprecated)")
                        .description("Deprecated: use npc_query. Actions: list {name_contains?}; get {id}.")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "list", "get"))
                                .prop("id", Schema.integer(null))
                                .prop("name_contains", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler((a, ctx) -> {
                            a.action("action", List.of("list", "get"));
                            return query.handler().handle(a, ctx);
                        }),
                ToolDef.builder("citizens_edit")
                        .title("Citizens: edit NPC (deprecated)")
                        .description("""
                                Deprecated: use npc_create and npc_edit. Actions: create {name, type?, location}; spawn {id, \
                                location?}; despawn {id}; teleport {id, location}; rename {id, name}; skin {id, skin}; equip \
                                {id, slot, item?}; hologram_lines {id, lines[]}; look_close {id, enabled}; protected {id, enabled}.""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", EDIT))
                                .prop("id", Schema.integer(null))
                                .prop("name", Schema.string(null).maxLength(64))
                                .prop("type", Schema.string("Entity type (default player)"))
                                .prop("location", NpcTools.location(null))
                                .prop("skin", Schema.string(null))
                                .prop("slot", Schema.string(null)).prop("item", Schema.string(null))
                                .prop("lines", Schema.array(Schema.string(null).maxLength(256), null).maxItems(16))
                                .prop("enabled", Schema.bool(null)))
                        .effect(Effect.WRITE)
                        .handler((a, ctx) -> legacyEdit(a, ctx, create, edit)),
                ToolDef.builder("citizens_remove")
                        .title("Citizens: remove NPC (deprecated)")
                        .description("Deprecated: use npc_remove. Deletes a Citizens NPC (two-step: preview, then confirm_token).")
                        .schema(npcs.s.withConfirm(Schema.object().req("id", Schema.integer(null))))
                        .effect(Effect.DESTRUCTIVE)
                        .handler(npcs.s.twoStep("citizens_remove",
                                (a, ctx) -> npcs.s.sync(() -> npcs.describe(Npcs.npc(a.integer("id")), true)),
                                removal::doRemove)));
    }

    private static ToolResult legacyEdit(Args a, CallContext ctx, ToolDef create, ToolDef edit) throws Exception {
        String action = a.action("action", EDIT);
        Map<String, Object> raw = new HashMap<>(a.raw());
        if (action.equals("create")) {
            raw.remove("action");
            return create.handler().handle(new Args(raw), ctx);
        }
        if (!a.has("id")) throw ToolError.invalid("'id' is required");
        if (action.equals("hologram_lines")) raw.put("action", "holograms");
        return edit.handler().handle(new Args(raw), ctx);
    }
}
