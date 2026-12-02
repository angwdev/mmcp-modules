package net.angw.mmcp.modules.denizen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import net.angw.mmcp.modules.denizen.check.Finding;
import net.angw.mmcp.modules.denizen.check.ScriptChecker;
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
import org.bukkit.Bukkit;

/**
 * {@code denizen_script} (ADMIN): Denizen scripts under {@code plugins/Denizen/scripts/mmcp/} only. Scripts are code
 * that runs with server power, hence ADMIN. A write is checked first (errors refuse unless {@code force}), the old file
 * is backed up, the new one written atomically, and every script reloaded with Denizen's load messages captured.
 * Remove and restore are two-step.
 *
 * <p>A script that is written or restored runs at once: the reload fires world events ({@code on scripts loaded}), and
 * later events run it with console power. So both pass the gate {@code denizen_run} has, {@code ex} in MMCP's command
 * policy, checked as a stored line and with the caller's roles. One lock keeps backup, file change and reload of one
 * call together.
 */
final class ScriptTools {
    static final List<String> ACTIONS = List.of("list", "get", "write", "remove", "restore", "backups");
    private static final List<String> TWO_STEP = List.of("remove", "restore");
    /** Held from the backup to the end of the reload, by write, remove and restore. */
    private static final ReentrantLock CHANGES = new ReentrantLock();

    private final DenizenHost host;
    private final ToolDef.Handler twoStep;

    ScriptTools(DenizenHost host) {
        this.host = host;
        this.twoStep = host.s.twoStep("denizen_script", this::preview, this::execute);
    }

    ToolDef tool() {
        return ToolDef.builder("denizen_script")
                .title("Denizen: script files (list, get, write, remove, restore)")
                .description("""
                        Writes, reads, lists and deletes Denizen scripts (ADMIN). Denizen script files under plugins/Denizen/scripts/mmcp/ (path relative to it, e.g. greeter.dsc or \
                        shop/greeter.dsc; letters, digits, _ and -, ending .dsc). Actions:
                        - list: the files, with the scripts each defines.
                        - get {path}: the file's text.
                        - write {path, content, force?}: runs denizen_script_check first and refuses on errors unless force=true; \
                        backs up the old file, writes, reloads all scripts and returns Denizen's load errors for this file \
                        (and others it printed). Script names are global across files. Refused, like restore, when MMCP's \
                        command policy does not allow 'ex' as a stored line (scripts run with server power).
                        - remove {path}: two-step (preview + confirm_token); backed up first.
                        - restore {backup, path?}: two-step; puts files from a backup back (path limits it to one file) and reloads.
                        - backups: earlier backups (id, label, files).
                        Files are at most 256 KB by default (scripts.max-bytes in the module's config.yml). Test a written \
                        task with denizen_run.""")
                .schema(host.s.withConfirm(Schema.object()
                        .req("action", Schema.enumOf("Action", ACTIONS))
                        .prop("path", Schema.string("File relative to plugins/Denizen/scripts/mmcp/").maxLength(200))
                        .prop("content", Schema.string("write: the whole file"))
                        .prop("force", Schema.bool("write: write even if the check finds errors"))
                        .prop("backup", Schema.string("restore: backup id from action=backups").maxLength(64))))
                .effect(Effect.ADMIN)
                .handler(this::handle);
    }

    private ToolResult handle(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", ACTIONS);
        if (TWO_STEP.contains(action)) return twoStep.handle(a, ctx);
        return switch (action) {
            case "list" -> ToolResult.of(list());
            case "get" -> ToolResult.of(get(a));
            case "write" -> ToolResult.of(write(a, ctx));
            case "backups" -> ToolResult.of(backups());
            default -> throw new IllegalStateException(action);
        };
    }

    private static Path root() {
        return DenizenHost.mmcpFolder();
    }

    /**
     * A script put in place runs with server power as soon as it loads, so it has to pass what {@code denizen_run}
     * passes: {@code ex} in MMCP's command policy, here as a line stored to run later, narrowed to the caller's roles.
     */
    private void gate(CallContext ctx, String what) {
        Commands.Decision d = host.s.commands().checkDeferred(ctx, "ex", true);
        if (!d.allowed()) {
            throw new ToolError(ErrorCode.FORBIDDEN, "MMCP's command policy refuses '/ex' as a stored line, so denizen_script may not "
                    + what + " a script: " + d.reason(),
                    "A script is Denizen code the server keeps and runs, like '/ex' lines; the operator's commands: and roles: "
                            + "settings in MMCP's config.yml decide");
        }
    }

    /** Takes the lock for a change; BUSY when another one holds it for long (never waits on the server thread). */
    private void lockChanges() throws InterruptedException {
        boolean got = Bukkit.isPrimaryThread() ? CHANGES.tryLock() : CHANGES.tryLock(host.cfg.scriptLockWaitSeconds(), TimeUnit.SECONDS);
        if (!got) throw new ToolError(ErrorCode.BUSY, "Another denizen_script change is still running", "Retry shortly");
    }

    private Map<String, Object> list() throws Exception {
        Path root = root();
        List<String> files = ScriptFiles.list(root);
        Map<String, List<String>> loaded = host.s.sync(DenizenHost::loadedScriptsByFile);
        List<Object> out = new ArrayList<>();
        for (String f : files) {
            Path p = root.resolve(f);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("path", f);
            m.put("bytes", Files.size(p));
            m.put("modified", Files.getLastModifiedTime(p).toString());
            m.put("scripts", loaded.getOrDefault(p.toFile().getCanonicalPath(), List.of()));
            out.add(m);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("folder", DenizenHost.serverRelative(root));
        m.put("files", out);
        return m;
    }

    private Map<String, Object> get(Args a) throws Exception {
        Path f = ScriptFiles.resolve(root(), a.string("path"));
        if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) throw ToolError.notFound("No script file " + a.string("path"), "denizen_script action=list");
        int max = host.cfg.scriptMaxBytes();
        if (Files.size(f) > max) {
            throw new ToolError(ErrorCode.LIMIT_EXCEEDED, "The file is over " + ScriptFiles.size(max) + " (scripts.max-bytes in the module's config.yml)");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", ScriptFiles.normalize(a.string("path")));
        m.put("content", Untrusted.wrap("denizen_script", Files.readString(f, StandardCharsets.UTF_8)));
        return m;
    }

    private Map<String, Object> write(Args a, CallContext ctx) throws Exception {
        String rel = ScriptFiles.normalize(a.string("path"));
        if (!a.has("content")) throw ToolError.invalid("write needs content");
        String content = a.string("content");
        ScriptFiles.checkSize(content, host.cfg.scriptMaxBytes());
        if (content.isBlank()) throw ToolError.invalid("content is empty; use action=remove to delete a file");
        gate(ctx, "write");
        boolean force = a.bool("force", false);
        Path file;
        String canonical;
        ScriptChecker.Result check;
        Backups.Backup b;
        boolean existed;
        DenizenHost.Reload r;
        lockChanges();
        try {
            file = ScriptFiles.resolve(root(), rel);
            canonical = file.toFile().getCanonicalPath();
            check = host.checker(canonical).check(content);
            if (!check.ok() && !force) {
                Map<String, Object> details = new LinkedHashMap<>(MetaTools.result(check, false, null));
                throw new ToolError(ErrorCode.INVALID_ARGUMENT, "The script has " + check.errors() + " error(s); nothing was written. "
                        + firstErrors(check), "Fix them (see details.findings), or pass force=true to write anyway", details);
            }
            b = host.s.backups().save("denizen_script write " + rel, List.of(DenizenHost.serverRelative(file)));
            existed = Files.exists(file, LinkOption.NOFOLLOW_LINKS);
            Files.createDirectories(file.getParent());
            ScriptFiles.resolve(root(), rel); // folders just created must still be real folders
            writeAtomically(file, content);
            r = host.reload();
        } finally {
            CHANGES.unlock();
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("written", rel);
        m.put("created", !existed);
        m.put("backup", b.id());
        m.put("check", Map.of("errors", check.errors(), "warnings", check.warnings(), "forced", force && !check.ok()));
        int warningsListed = host.cfg.scriptWarningsListed();
        if (check.warnings() > 0 && warningsListed > 0) m.put("check_warnings", warnings(check, warningsListed));
        List<String> names = new ArrayList<>(check.scripts());
        names.add(file.getFileName().toString());
        Map<String, List<String>> loaded = host.s.sync(DenizenHost::loadedScriptsByFile);
        List<String> nowLoaded = loaded.getOrDefault(canonical, List.of());
        m.put("loaded_scripts", nowLoaded);
        List<String> missing = new ArrayList<>(check.scripts());
        missing.removeAll(nowLoaded);
        if (!missing.isEmpty()) m.put("not_loaded", missing);
        m.put("load", describe(r, names));
        String w = host.versionWarning();
        if (w != null) m.put("version_warning", w);
        return m;
    }

    private static String firstErrors(ScriptChecker.Result r) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Finding f : r.findings()) {
            if (!f.severity().equals(Finding.ERROR)) continue;
            if (n++ == 3) {
                b.append(" …");
                break;
            }
            b.append(" Line ").append(f.line()).append(": ").append(f.message());
        }
        return b.toString().strip();
    }

    private static List<Object> warnings(ScriptChecker.Result r, int max) {
        List<Object> out = new ArrayList<>();
        for (Finding f : r.findings()) if (f.severity().equals(Finding.WARNING) && out.size() < max) out.add(f.toMap());
        return out;
    }

    private Map<String, Object> describe(DenizenHost.Reload r, List<String> names) {
        return r.describe(names, host.cfg.reloadWarningsListed(), host.cfg.reloadOtherErrorsListed());
    }

    static void writeAtomically(Path file, String content) throws IOException {
        writeAtomically(file, content.getBytes(StandardCharsets.UTF_8));
    }

    static void writeAtomically(Path file, byte[] content) throws IOException {
        Path tmp = Files.createTempFile(file.getParent(), ".mmcp-", ".tmp");
        try {
            Files.write(tmp, content);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private Map<String, Object> backups() {
        List<Object> out = new ArrayList<>();
        for (Backups.Backup b : host.s.backups().list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", b.id());
            m.put("label", b.label());
            m.put("time", b.time().toString());
            m.put("files", scriptFiles(b.files()));
            if (!b.missing().isEmpty()) m.put("did_not_exist", scriptFiles(b.missing()));
            out.add(m);
        }
        return Map.of("backups", out);
    }

    /** Backup file entries as paths relative to the mmcp folder (entries elsewhere are dropped). */
    private static List<String> scriptFiles(List<String> serverRelative) {
        String prefix = DenizenHost.serverRelative(root()) + "/";
        List<String> out = new ArrayList<>();
        for (String f : serverRelative) if (f.startsWith(prefix)) out.add(f.substring(prefix.length()));
        return out;
    }

    // ---- two-step: remove, restore -------------------------------------------------------------------------------

    private record RestorePlan(Backups.Backup backup, List<String> files) {}

    private RestorePlan restorePlan(Args a) {
        String id = a.nonBlank("backup");
        Backups.Backup b = host.s.backups().get(id).orElseThrow(() -> ToolError.notFound("No backup " + id, "denizen_script action=backups"));
        List<String> files = new ArrayList<>(scriptFiles(b.files()));
        files.addAll(scriptFiles(b.missing()));
        if (a.has("path")) {
            String rel = ScriptFiles.normalize(a.string("path"));
            if (!files.contains(rel)) throw ToolError.notFound("Backup " + id + " does not hold " + rel, "Its files: " + files);
            files = List.of(rel);
        }
        if (files.isEmpty()) throw ToolError.invalid("Backup " + id + " holds no script files");
        return new RestorePlan(b, files);
    }

    private Map<String, Object> preview(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", ACTIONS);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", action);
        if (action.equals("remove")) {
            Path f = ScriptFiles.resolve(root(), a.string("path"));
            if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) throw ToolError.notFound("No script file " + a.string("path"), "denizen_script action=list");
            m.put("removes", ScriptFiles.normalize(a.string("path")));
            m.put("bytes", Files.size(f));
            m.put("unloads_scripts", host.s.sync(DenizenHost::loadedScriptsByFile).getOrDefault(f.toFile().getCanonicalPath(), List.of()));
            m.put("note", "The file is backed up first; denizen_script action=restore brings it back.");
        } else {
            gate(ctx, "restore");
            RestorePlan p = restorePlan(a);
            m.put("backup", p.backup().id());
            m.put("label", p.backup().label());
            List<Object> files = new ArrayList<>();
            for (String rel : p.files()) {
                Path now = ScriptFiles.resolve(root(), rel);
                boolean inBackup = host.s.backups().file(p.backup(), DenizenHost.serverRelative(now)) != null;
                files.add(Map.of("path", rel, "result", inBackup ? (Files.exists(now) ? "replaced with the backed-up version" : "recreated")
                        : "deleted (it did not exist when the backup was taken)"));
            }
            m.put("files", files);
            m.put("note", "The current files are backed up first.");
        }
        return m;
    }

    private ToolResult execute(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", ACTIONS);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action", action);
        List<String> names = new ArrayList<>();
        if (action.equals("restore")) gate(ctx, "restore");
        DenizenHost.Reload r;
        lockChanges();
        try {
            if (action.equals("remove")) {
                String rel = ScriptFiles.normalize(a.string("path"));
                Path f = ScriptFiles.resolve(root(), rel);
                if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) throw ToolError.notFound("No script file " + rel, "denizen_script action=list");
                names.addAll(host.s.sync(DenizenHost::loadedScriptsByFile).getOrDefault(f.toFile().getCanonicalPath(), List.of()));
                Backups.Backup b = host.s.backups().save("denizen_script remove " + rel, List.of(DenizenHost.serverRelative(f)));
                Files.delete(f);
                m.put("removed", rel);
                m.put("backup", b.id());
            } else {
                RestorePlan p = restorePlan(a);
                // Read the backup before taking the snapshot of the current files: a new snapshot prunes the oldest
                // ones, and with a full store that can be the very backup being restored. null: the file did not exist.
                Map<String, byte[]> contents = new LinkedHashMap<>();
                List<String> serverFiles = new ArrayList<>();
                for (String rel : p.files()) {
                    String serverFile = DenizenHost.serverRelative(ScriptFiles.resolve(root(), rel));
                    serverFiles.add(serverFile);
                    Path stored = host.s.backups().file(p.backup(), serverFile);
                    if (stored != null && !Files.isRegularFile(stored, LinkOption.NOFOLLOW_LINKS)) {
                        throw ToolError.notFound("Backup " + p.backup().id() + " has no copy of " + rel, "denizen_script action=backups");
                    }
                    contents.put(rel, stored == null ? null : Files.readAllBytes(stored));
                }
                Backups.Backup before = host.s.backups().save("denizen_script restore " + p.backup().id(), serverFiles);
                for (Map.Entry<String, byte[]> e : contents.entrySet()) {
                    Path target = ScriptFiles.resolve(root(), e.getKey());
                    if (e.getValue() == null) {
                        Files.deleteIfExists(target);
                    } else {
                        Files.createDirectories(target.getParent());
                        ScriptFiles.resolve(root(), e.getKey()); // folders just created must still be real folders
                        writeAtomically(target, e.getValue());
                    }
                    names.add(target.getFileName().toString());
                }
                m.put("restored", p.files());
                m.put("from_backup", p.backup().id());
                m.put("backup_of_replaced", before.id());
            }
            r = host.reload();
        } finally {
            CHANGES.unlock();
        }
        m.put("load", describe(r, names));
        return ToolResult.of(m);
    }
}
