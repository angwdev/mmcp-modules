package net.angw.mmcp.modules.executableitems;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;

/**
 * {@code ei_remove} and {@code ei_restore} (DESTRUCTIVE, two-step). Removing backs the file up first, because
 * ExecutableItems' delete also deletes the file. Restoring puts a backup's item files back (a file the backup recorded as
 * missing, i.e. an item created after it, is deleted) and reloads those items; the state it replaces is backed up too.
 */
final class RemoveRestore {
    /** The label of the backup a restore takes of what it replaces; such backups are never picked by item id alone. */
    static final String BEFORE_RESTORE = "before ei_restore ";

    private final Ei ei;
    private final QueryTool query;

    RemoveRestore(Ei ei, QueryTool query) {
        this.ei = ei;
        this.query = query;
    }

    ToolDef remove() {
        return ToolDef.builder("ei_remove")
                .title("ExecutableItems: delete an item")
                .description("Deletes an ExecutableItem and its file {id} (two-step: preview, then confirm_token). Copies already in "
                        + "inventories stop working as custom items. Backed up first: ei_restore brings it back.")
                .schema(ei.s.withConfirm(Schema.object().req("id", Schema.string("Item id"))))
                .effect(Effect.DESTRUCTIVE)
                .handler(ei.s.twoStep("ei_remove", this::previewRemove, this::doRemove));
    }

    private Map<String, Object> previewRemove(Args a, CallContext ctx) throws Exception {
        String id = Checks.existingId(a.nonBlank("id"));
        Path file = ei.s.sync(() -> Ei.requireFile(id));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("removes", query.describe(id, file, Ei.readTree(file)));
        m.put("deletes_file", Ei.rel(file));
        return m;
    }

    ToolResult doRemove(Args a, CallContext ctx) throws Exception {
        String id = Checks.existingId(a.nonBlank("id"));
        synchronized (ei.writeLock) {
            Path file = ei.s.sync(() -> Ei.requireFile(id));
            Backups.Backup b = ei.s.backups().save("ei_remove " + id, List.of(Ei.rel(file)));
            ei.s.sync(() -> {
                if (Ei.manager().getLoadedObjectWithID(id).isPresent()) Ei.manager().deleteObject(id);
                Files.deleteIfExists(file);
                return null;
            });
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("removed", id);
            m.put("file", Ei.rel(file));
            m.put("backup", b.id());
            return ToolResult.of(m);
        }
    }

    ToolDef restore() {
        return ToolDef.builder("ei_restore")
                .title("ExecutableItems: restore from a backup")
                .description("""
                        Puts item files back from an MMCP backup and reloads those items (two-step: preview, then \
                        confirm_token). {backup?, id?}: a backup id from any ei_* result restores every item file in it (or only \
                        <id>'s); id alone uses the newest backup holding that item (not the ones a restore itself took: \
                        name those by backup id to undo a restore); the preview names the backup, and the confirmation is \
                        refused if a newer one appeared since. An item created after the backup is deleted again. The \
                        current files are backed up first. Without arguments: lists recent backups.""")
                .schema(ei.s.withConfirm(Schema.object()
                        .prop("backup", Schema.string("Backup id"))
                        .prop("id", Schema.string("Item id"))))
                .effect(Effect.DESTRUCTIVE)
                .handler(restoreHandler());
    }

    private ToolDef.Handler restoreHandler() {
        ToolDef.Handler twoStep = ei.s.twoStep("ei_restore", this::previewRestore, this::doRestore);
        return (a, ctx) -> {
            if (!a.has("backup") && !a.has("id")) return ToolResult.of(listBackups());
            if (a.has("backup")) return twoStep.handle(a, ctx);
            // By item id alone: the backup is chosen here, before the two-step, and becomes part of the arguments the
            // confirm token is bound to. A newer backup between preview and confirmation changes them, so the
            // confirmation is refused instead of restoring something the preview did not show.
            Map<String, Object> bound = new HashMap<>(a.raw());
            String id = Checks.existingId(a.nonBlank("id"));
            bound.put("backup", newestHolding(ei.s.backups().list(), id, b -> !ids(b, id).isEmpty()).id());
            return twoStep.handle(new Args(bound), ctx);
        };
    }

    /**
     * The newest backup that holds {@code id}'s file ({@code holds} tells), skipping the ones a restore took of what
     * it replaced: picking those would make a second {@code ei_restore {id}} undo the first.
     */
    static Backups.Backup newestHolding(List<Backups.Backup> newestFirst, String id, Predicate<Backups.Backup> holds) {
        for (Backups.Backup b : newestFirst) {
            if (b.label() != null && b.label().startsWith(BEFORE_RESTORE)) continue;
            if (holds.test(b)) return b;
        }
        throw ToolError.notFound("No backup holds item '" + id + "'", "ei_restore without arguments lists them");
    }

    private Map<String, Object> listBackups() {
        List<Map<String, Object>> rows = new ArrayList<>();
        int max = ei.settings().backupsListed();
        for (Backups.Backup b : ei.s.backups().list()) {
            if (rows.size() >= max) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("backup", b.id());
            m.put("label", b.label());
            m.put("time", b.time().toString());
            m.put("items", ids(b, null));
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("backups", rows);
        out.put("hint", "ei_restore {backup} or {id} restores (two-step)");
        return out;
    }

    private static List<String> ids(Backups.Backup b, String only) {
        Set<String> out = new LinkedHashSet<>();
        for (String f : allFiles(b)) {
            Path p = Ei.itemFileFromRel(f);
            if (p != null && (only == null || Ei.idOf(p).equals(only))) out.add(Ei.idOf(p));
        }
        return new ArrayList<>(out);
    }

    private static List<String> allFiles(Backups.Backup b) {
        Set<String> s = new LinkedHashSet<>(b.files());
        s.addAll(b.missing());
        return new ArrayList<>(s);
    }

    private record Plan(Backups.Backup backup, List<String> files) {}

    private Plan plan(Args a) {
        String only = a.has("id") ? Checks.existingId(a.nonBlank("id")) : null;
        // The handler always names the backup: given by the caller, or chosen by item id before the two-step.
        Backups.Backup b = ei.s.backups().get(a.nonBlank("backup")).orElseThrow(() -> ToolError.notFound("No backup '" + a.string("backup") + "'",
                "ei_restore without arguments lists them"));
        List<String> files = new ArrayList<>();
        for (String f : allFiles(b)) {
            Path p = Ei.itemFileFromRel(f);
            if (p != null && (only == null || Ei.idOf(p).equals(only))) files.add(f);
        }
        if (files.isEmpty()) throw ToolError.notFound("Backup " + b.id() + " holds no item file" + (only == null ? "" : " for '" + only + "'"));
        return new Plan(b, files);
    }

    private Map<String, Object> previewRestore(Args a, CallContext ctx) throws Exception {
        Plan p = plan(a);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("backup", p.backup().id());
        m.put("label", p.backup().label());
        m.put("time", p.backup().time().toString());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String f : p.files()) {
            Path file = Ei.itemFileFromRel(f);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", Ei.idOf(file));
            r.put("file", f);
            boolean missing = p.backup().missing().contains(f);
            r.put("will", missing ? "delete (the item did not exist then)" : Files.exists(file) ? "overwrite with the backup" : "recreate from the backup");
            rows.add(r);
        }
        m.put("files", rows);
        return m;
    }

    private ToolResult doRestore(Args a, CallContext ctx) throws Exception {
        synchronized (ei.writeLock) {
            Plan p = plan(a);
            Backups.Backup current = ei.s.backups().save(BEFORE_RESTORE + p.backup().id(), p.files());
            List<String> restored = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            Exception failure = null;
            for (String f : p.files()) {
                try {
                    ei.s.backups().restore(p.backup(), f);
                } catch (IOException | RuntimeException e) {
                    // Stop here, but still reload what was put back: ExecutableItems must not keep the old items in memory.
                    failure = e;
                    break;
                }
                restored.add(f);
                ids.add(Ei.idOf(Ei.itemFileFromRel(f)));
            }
            Map<String, Object> state = ei.s.sync(() -> {
                Map<String, Object> m = new LinkedHashMap<>();
                for (String id : ids) {
                    boolean exists = Ei.fileOf(id) != null;
                    if (exists) {
                        Ei.manager().reloadObject(id);
                        m.put(id, Ei.manager().getLoadedObjectWithID(id).isPresent() ? "loaded" : "not loaded (see the server log)");
                    } else {
                        if (Ei.manager().getLoadedObjectWithID(id).isPresent()) Ei.manager().deleteObject(id);
                        m.put(id, "removed");
                    }
                }
                return m;
            });
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("restored", restored);
            out.put("items", state);
            out.put("from_backup", p.backup().id());
            out.put("backup_of_replaced", current.id());
            if (failure != null) {
                List<String> notRestored = new ArrayList<>(p.files());
                notRestored.removeAll(restored);
                out.put("not_restored", notRestored);
                throw new ToolError(ErrorCode.INTERNAL, "ei_restore stopped at " + notRestored.getFirst() + " (" + restored.size() + " of "
                        + p.files().size() + " files restored and reloaded): " + failure.getMessage(),
                        "details lists what was restored; backup_of_replaced holds the files as they were before this call", out);
            }
            return ToolResult.of(out);
        }
    }
}
