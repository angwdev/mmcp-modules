package net.angw.mmcp.modules.citizens;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Commands;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.persistence.PersistenceLoader;
import net.citizensnpcs.api.util.DataKey;
import net.citizensnpcs.api.util.YamlStorage;
import net.citizensnpcs.trait.ShopTrait;
import net.citizensnpcs.trait.shop.CommandAction;
import net.citizensnpcs.trait.shop.NPCShopAction;
import org.bukkit.entity.EntityType;

/**
 * {@code npc_remove} and {@code npc_restore} (DESTRUCTIVE, two-step). Restore brings one NPC back from a backup:
 * its saves.yml section (same id and UUID, traits, commands, text, waypoints) and its shop from shops.yml. An NPC
 * that did not exist in the backup is removed, which undoes an {@code npc_create}.
 *
 * <p>A backup can hold what only {@code npc_commands} (ADMIN) or the game's shop editor may store: click command lines
 * and shop actions that run commands or grant permissions. Restoring those stores them again, so it needs an ADMIN
 * token and every line has to pass the command policy as it is now; the preview lists them.
 */
final class RemoveRestore {
    private final Npcs npcs;

    RemoveRestore(Npcs npcs) {
        this.npcs = npcs;
    }

    ToolDef remove() {
        return ToolDef.builder("npc_remove")
                .title("Citizens: remove NPC")
                .description("Deletes a Citizens NPC with its shop and click commands (two-step: preview, then confirm_token). "
                        + "Backed up first; npc_restore {backup, id} brings it back.")
                .schema(npcs.s.withConfirm(Schema.object().req("id", Schema.integer("NPC id"))))
                .effect(Effect.DESTRUCTIVE)
                .handler(npcs.s.twoStep("npc_remove",
                        (a, ctx) -> npcs.s.sync(() -> npcs.describe(Npcs.npc(a.integer("id")), true)),
                        this::doRemove));
    }

    ToolResult doRemove(Args a, CallContext ctx) throws Exception {
        int id = a.integer("id");
        Npcs.Changed<Map<String, Object>> done = npcs.change("npc_remove " + id, () -> {
            NPC n = Npcs.npc(id);
            String name = n.getName();
            n.destroy();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("removed", id);
            m.put("name", Untrusted.wrap("npc_name", name));
            return m;
        });
        Map<String, Object> out = done.value();
        out.put("backup", done.backup());
        out.put("undo", "npc_restore {backup: \"" + done.backup() + "\", id: " + id + "}");
        return ToolResult.of(out);
    }

    ToolDef restore() {
        return ToolDef.builder("npc_restore")
                .title("Citizens: restore NPC from backup")
                .description("""
                        Puts one NPC back as it was in a backup (npc_query action=backups lists them; every npc_* change \
                        returns the backup taken just before it). Same id and UUID, traits, skin, text, waypoints, click \
                        commands and shop. If the NPC did not exist in that backup, restoring removes it (undoes a create). \
                        The current state is backed up first. Two-step: preview, then confirm_token. A backup that holds \
                        click commands, or shop actions that run commands or grant permissions, needs an ADMIN token, and \
                        each command line is checked against MMCP's command policy; the preview lists them.""")
                .schema(npcs.s.withConfirm(Schema.object()
                        .req("backup", Schema.string("Backup id").maxLength(64))
                        .req("id", Schema.integer("NPC id"))))
                .effect(Effect.DESTRUCTIVE)
                .handler(npcs.s.twoStep("npc_restore", this::previewRestore, this::doRestore));
    }

    /** A command line a backup holds: an NPC click command, or a line of a shop item's command action. */
    private record SavedLine(String where, String line, Checks.RunAs as) {
        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("where", where);
            m.put("command", Untrusted.wrap("npc_command", line));
            m.put("as", as.name().toLowerCase(Locale.ROOT));
            return m;
        }
    }

    /** The NPC's section, its click command lines and its shop as stored in the backup; read off the server thread. */
    private record Saved(Backups.Backup backup, DataKey npc, DataKey shop, List<SavedLine> clickCommands) {
        boolean exists() {
            return npc != null;
        }
    }

    /**
     * The backup's shop as Citizens loads it, with what it holds that npc_shop may not create: command lines, and
     * other actions (permission, condition, open another shop) by where they are.
     */
    private record SavedShop(ShopTrait.NPCShop shop, List<SavedLine> lines, List<String> otherActions) {
        static final SavedShop NONE = new SavedShop(null, List.of(), List.of());
    }

    private Saved read(Args a) {
        String id = a.nonBlank("backup");
        Backups.Backup b = npcs.s.backups().get(id)
                .orElseThrow(() -> ToolError.notFound("No backup " + id, "npc_query action=backups"));
        List<String> files = Npcs.files();
        Path saves = npcs.s.backups().file(b, files.get(0));
        if (saves == null) {
            throw new ToolError(ErrorCode.NOT_FOUND, "Backup " + id + " has no " + files.get(0)
                    + (b.missing().contains(files.get(0)) ? " (Citizens had not saved one yet)" : ""));
        }
        YamlStorage st = new YamlStorage(saves.toFile());
        if (!st.load()) throw new ToolError(ErrorCode.INTERNAL, "Could not read " + files.get(0) + " from backup " + id);
        DataKey key = st.getKey("npc." + a.integer("id"));
        if (!key.keyExists("name")) return new Saved(b, null, null, List.of());
        List<SavedLine> lines = new ArrayList<>();
        for (DataKey c : key.getRelative("traits.commandtrait.commands").getIntegerSubKeys()) {
            String line = c.getString("command");
            if (line == null) continue;
            lines.add(new SavedLine("click command " + c.name(), line, Checks.RunAs.of(c.getBoolean("player", false), c.getBoolean("op", false))));
        }
        DataKey shop = null;
        Path shops = npcs.s.backups().file(b, files.get(1));
        String uuid = key.getString("uuid");
        if (shops != null && Files.isRegularFile(shops) && uuid != null) {
            YamlStorage sh = new YamlStorage(shops.toFile());
            if (sh.load()) {
                DataKey k = sh.getKey("npc." + uuid);
                if (k.keyExists("type") || k.keyExists("pages")) shop = k;
            }
        }
        return new Saved(b, key, shop, lines);
    }

    /** Main thread: loads the backup's shop and lists the actions in it that npc_shop itself refuses to create. */
    private static SavedShop loadShop(Saved saved) {
        if (saved.shop() == null) return SavedShop.NONE;
        ShopTrait.NPCShop shop = PersistenceLoader.load(ShopTrait.NPCShop.class, saved.shop());
        if (shop == null) return SavedShop.NONE;
        List<SavedLine> lines = new ArrayList<>();
        List<String> other = new ArrayList<>();
        for (int i = 0; i < shop.getPages().size(); i++) {
            @SuppressWarnings("unchecked")
            Map<Integer, ShopTrait.NPCShopItem> items = (Map<Integer, ShopTrait.NPCShopItem>) Npcs.getField(shop.getPages().get(i), "items");
            for (Map.Entry<Integer, ShopTrait.NPCShopItem> e : new TreeMap<>(items).entrySet()) {
                String where = "shop page " + i + " slot " + e.getKey();
                List<NPCShopAction> actions = new ArrayList<>(e.getValue().getCost());
                actions.addAll(e.getValue().getResult());
                for (NPCShopAction act : actions) {
                    if (!Shops.unvetted(act)) continue;
                    if (act instanceof CommandAction ca) {
                        // Citizens runs these as the buyer unless 'server' is set, with op rights if 'op' is.
                        for (String line : ca.commands) lines.add(new SavedLine(where, line, Checks.RunAs.of(!ca.server, ca.op)));
                    } else {
                        other.add(where + ": " + Shops.kind(act) + " action");
                    }
                }
            }
        }
        return new SavedShop(shop, lines, other);
    }

    /**
     * Why this call may not store what the backup holds, one entry per command line or shop action; empty when it may.
     * Storing them is what npc_commands does, so the same rules apply: an ADMIN token, and each line through the
     * command policy for stored lines, with the caller's roles.
     */
    private List<String> refusals(CallContext ctx, Saved saved, SavedShop shop) {
        List<String> why = new ArrayList<>();
        boolean admin = ctx.scope() == Effect.ADMIN;
        List<SavedLine> lines = new ArrayList<>(saved.clickCommands());
        lines.addAll(shop.lines());
        for (SavedLine l : lines) {
            String reason;
            if (!admin) {
                reason = "storing a command line needs an ADMIN token";
            } else {
                try {
                    Commands.Decision d = npcs.s.commands().checkDeferred(ctx, Checks.commandProbe(l.line()), l.as().asServer());
                    reason = d.allowed() ? null : d.reason();
                } catch (ToolError e) {
                    reason = e.getMessage();
                }
            }
            if (reason != null) {
                String shown = l.line().length() > 80 ? l.line().substring(0, 77) + "..." : l.line();
                why.add(l.where() + " '" + shown + "' (as " + l.as().name().toLowerCase(Locale.ROOT) + "): " + reason);
            }
        }
        if (!admin) for (String act : shop.otherActions()) why.add(act + ": storing it needs an ADMIN token");
        return why;
    }

    private Map<String, Object> previewRestore(Args a, CallContext ctx) throws Exception {
        Saved saved = read(a);
        int id = a.integer("id");
        SavedShop shop = saved.exists() ? npcs.s.sync(() -> loadShop(saved)) : SavedShop.NONE;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("backup", saved.backup().id());
        m.put("backup_label", saved.backup().label());
        m.put("backup_time", saved.backup().time().toString());
        if (saved.exists()) {
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("id", id);
            w.put("name", Untrusted.wrap("npc_name", saved.npc().getString("name")));
            w.put("uuid", saved.npc().getString("uuid"));
            w.put("type", saved.npc().getString("traits.type").toLowerCase(Locale.ROOT));
            w.put("has_shop", saved.shop() != null);
            List<Object> lines = new ArrayList<>();
            for (SavedLine l : saved.clickCommands()) lines.add(l.toMap());
            for (SavedLine l : shop.lines()) lines.add(l.toMap());
            if (!lines.isEmpty()) w.put("command_lines", lines);
            if (!shop.otherActions().isEmpty()) w.put("shop_actions", shop.otherActions());
            m.put("will_restore", w);
            if (!lines.isEmpty() || !shop.otherActions().isEmpty()) {
                m.put("needs", "An ADMIN token: the backup holds command lines or shop actions that run commands or grant "
                        + "permissions. Each command line is checked against MMCP's command policy when the restore runs.");
                List<String> why = refusals(ctx, saved, shop);
                if (!why.isEmpty()) m.put("would_be_refused", why);
            }
        } else {
            m.put("will_restore", null);
            m.put("note", "NPC " + id + " did not exist in this backup; restoring removes it");
        }
        m.put("replaces_current", npcs.s.sync(() -> {
            NPC n = Npcs.reg().getById(id);
            return n == null ? null : npcs.describe(n, false);
        }));
        return m;
    }

    private ToolResult doRestore(Args a, CallContext ctx) throws Exception {
        Saved saved = read(a);
        int id = a.integer("id");
        SavedShop savedShop = saved.exists() ? npcs.s.sync(() -> loadShop(saved)) : SavedShop.NONE;
        List<String> why = refusals(ctx, saved, savedShop);
        if (!why.isEmpty()) {
            throw new ToolError(ErrorCode.FORBIDDEN, "Backup " + saved.backup().id() + " holds command lines or shop actions for NPC " + id
                    + " that this call may not store, so nothing was restored: " + String.join("; ", why),
                    "Restoring them is the same as storing them with npc_commands: it needs an ADMIN token and lines that MMCP's "
                            + "command policy (commands: and roles: in config.yml) allows now");
        }
        Npcs.Changed<Map<String, Object>> done = npcs.change("npc_restore " + id + " from " + saved.backup().id(), () -> {
            Map<String, Object> m = new LinkedHashMap<>();
            NPC current = Npcs.reg().getById(id);
            if (!saved.exists()) {
                if (current == null) throw ToolError.notFound("NPC " + id + " exists neither now nor in backup " + saved.backup().id());
                current.destroy();
                m.put("removed", id);
                return m;
            }
            DataKey key = saved.npc();
            UUID uuid = UUID.fromString(key.getString("uuid"));
            EntityType type;
            try {
                type = EntityType.valueOf(key.getString("traits.type").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new ToolError(ErrorCode.INTERNAL, "The backup's NPC " + id + " has no usable entity type");
            }
            // createNPC overwrites an id or UUID without checking: remove whatever holds either first.
            if (current != null) current.destroy();
            NPC sameUuid = Npcs.reg().getByUniqueId(uuid);
            if (sameUuid != null) sameUuid.destroy();
            NPC n = Npcs.reg().createNPC(type, uuid, id, key.getString("name"));
            n.load(key); // also spawns it where it was
            if (savedShop.shop() != null) {
                Npcs.citizens().getShops().npcShops.put(uuid.toString(), savedShop.shop());
                m.put("shop_restored", true);
            }
            m.put("restored", npcs.describe(n, false));
            return m;
        });
        Map<String, Object> out = done.value();
        out.put("backup_before_restore", done.backup());
        return ToolResult.of(out);
    }
}
