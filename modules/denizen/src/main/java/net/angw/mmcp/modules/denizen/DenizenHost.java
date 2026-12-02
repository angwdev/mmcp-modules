package net.angw.mmcp.modules.denizen;

import com.denizenscript.denizen.Denizen;
import com.denizenscript.denizencore.DenizenCore;
import com.denizenscript.denizencore.scripts.ScriptRegistry;
import com.denizenscript.denizencore.scripts.containers.ScriptContainer;
import com.denizenscript.denizencore.tags.TagManager;
import com.denizenscript.denizencore.utilities.CoreConfiguration;
import com.denizenscript.denizencore.utilities.debugging.DebugInternals;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.angw.mmcp.modules.denizen.check.ScriptChecker;
import net.angw.mmcp.modules.denizen.meta.Meta;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.Untrusted;

/**
 * Shared plumbing for the Denizen tools: the bundled meta (loaded on first use), what the running server knows
 * (loaded scripts, registered commands and tag bases), the mmcp scripts folder, and a script reload whose debug output
 * is captured.
 */
final class DenizenHost {
    private static final Pattern BUILD = Pattern.compile("(?i)build\\s*(\\d+)");

    final AddonServices s;
    /** The module's config.yml; read at each use. */
    final Settings cfg;
    private volatile Meta meta;
    private final Properties pack = new Properties();

    DenizenHost(AddonServices s) {
        this.s = s;
        this.cfg = new Settings(s.config());
        try (InputStream in = DenizenHost.class.getResourceAsStream("/mmcp/docs/pack.properties")) {
            if (in != null) pack.load(in);
        } catch (IOException e) {
            s.logger().warning("Cannot read the docs pack properties: " + e);
        }
    }

    /** The bundled meta; loads it on first use (about 0.3 s). Any thread. */
    Meta meta() {
        Meta m = meta;
        if (m != null) return m;
        synchronized (this) {
            if (meta == null) {
                try (InputStream in = DenizenHost.class.getResourceAsStream("/" + Meta.RESOURCE)) {
                    if (in == null) throw new IOException(Meta.RESOURCE + " is missing from the addon jar");
                    meta = Meta.load(in);
                } catch (IOException e) {
                    throw new ToolError(ErrorCode.INTERNAL, "Cannot load the Denizen meta: " + e.getMessage());
                }
            }
            return meta;
        }
    }

    // ---- versions -----------------------------------------------------------------------------------------------

    String packBuild(String source) {
        return pack.getProperty("source." + source + ".build");
    }

    static String installedBuild(String version) {
        if (version == null) return null;
        Matcher m = BUILD.matcher(version);
        return m.find() ? m.group(1) : null;
    }

    /** Null when the installed Denizen and Denizen-Core builds are the ones the docs were made from. */
    String versionWarning() {
        String d = installedBuild(Denizen.versionTag);
        String c = installedBuild(DenizenCore.VERSION);
        List<String> diff = new ArrayList<>();
        if (d != null && !d.equals(packBuild("denizen"))) diff.add("Denizen build " + d + " (docs: " + packBuild("denizen") + ")");
        if (c != null && !c.equals(packBuild("denizen-core"))) diff.add("Denizen-Core build " + c + " (docs: " + packBuild("denizen-core") + ")");
        if (diff.isEmpty()) return null;
        return "The server runs " + String.join(" and ", diff) + "; the bundled meta may miss or misdescribe newer commands, "
                + "tags and events. Rebuild mmcp-denizen with the matching commits in its docs.lock.";
    }

    Map<String, Object> versions() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("installed", Denizen.versionTag);
        m.put("installed_core", DenizenCore.VERSION);
        m.put("docs_build", packBuild("denizen"));
        m.put("docs_core_build", packBuild("denizen-core"));
        String w = versionWarning();
        if (w != null) m.put("version_warning", w);
        return m;
    }

    // ---- folders ------------------------------------------------------------------------------------------------

    static File scriptsFolder() {
        return DenizenCore.implementation.getScriptFolder();
    }

    static Path mmcpFolder() {
        return scriptsFolder().toPath().resolve(ScriptFiles.FOLDER);
    }

    /** The server directory (two levels above Denizen's data folder). */
    static Path serverRoot() {
        return Denizen.getInstance().getDataFolder().getAbsoluteFile().toPath().getParent().getParent().normalize();
    }

    /** Server-relative path of a file, as backups() wants it. */
    static String serverRelative(Path file) {
        return serverRoot().relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    // ---- what the server knows ----------------------------------------------------------------------------------

    /** Loaded script names, by the canonical path of the file they came from. Main thread. */
    static Map<String, List<String>> loadedScriptsByFile() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (ScriptContainer c : ScriptRegistry.scriptContainers.values()) {
            String f = c.getFileName();
            out.computeIfAbsent(f == null ? "?" : canonical(f), k -> new ArrayList<>()).add(c.getName().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    static String canonical(String file) {
        try {
            return new File(file).getCanonicalPath();
        } catch (IOException e) {
            return new File(file).getAbsolutePath();
        }
    }

    /**
     * A checker that knows the running server: scripts loaded from other files (duplicates and run targets), and
     * commands and tag bases Denizen addons registered. {@code ownFile} (canonical path or null) is the file being
     * replaced, whose scripts do not count as duplicates.
     */
    ScriptChecker checker(String ownFile) throws Exception {
        Meta m = meta();
        ScriptChecker.Limits limits = cfg.checkerLimits();
        return s.sync(() -> {
            Set<String> scripts = new HashSet<>();
            for (Map.Entry<String, List<String>> e : loadedScriptsByFile().entrySet()) {
                if (ownFile == null || !e.getKey().equals(ownFile)) scripts.addAll(e.getValue());
            }
            Set<String> commands = new HashSet<>();
            for (String c : DenizenCore.commandRegistry.instances.keySet()) {
                String low = c.toLowerCase(Locale.ROOT);
                if (m.command(low) == null) commands.add(low);
            }
            Set<String> bases = new HashSet<>();
            for (String b : TagManager.baseTags.keySet()) {
                String low = b.toLowerCase(Locale.ROOT);
                if (!m.isTagBase(low)) bases.add(low);
            }
            return new ScriptChecker(m, scripts, commands, bases, limits);
        });
    }

    // ---- reload -------------------------------------------------------------------------------------------------

    /** What a captured reload printed. */
    record Reload(List<String> lines, int dropped, boolean debugEnabled, long millis) {
        List<String> errors() {
            return lines.stream().filter(DebugText::isError).toList();
        }

        List<String> warnings() {
            return lines.stream().filter(l -> !DebugText.isError(l) && DebugText.isWarning(l)).toList();
        }

        /** Lines that mention one of {@code names} (file name, script names), case-insensitive. */
        List<String> about(List<String> names) {
            List<String> out = new ArrayList<>();
            for (String l : lines) {
                String low = l.toLowerCase(Locale.ROOT);
                for (String n : names) {
                    if (!n.isBlank() && low.contains(n.toLowerCase(Locale.ROOT))) {
                        out.add(l);
                        break;
                    }
                }
            }
            return out;
        }

        /**
         * For a tool result: load errors and warnings (all wrapped as untrusted), focused on {@code names}; at most
         * {@code warningsListed} warnings and {@code otherErrorsListed} errors from other files.
         */
        Map<String, Object> describe(List<String> names, int warningsListed, int otherErrorsListed) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("reload_ms", millis);
            if (!debugEnabled) {
                m.put("debug_enabled", false);
                m.put("note", "Denizen's global debug is off (/denizen debug), so load errors are not printed and could not be "
                        + "captured. No errors listed does not mean the scripts are fine; turn debug on and write again, or run "
                        + "denizen_script_check.");
            }
            List<String> about = about(names);
            List<String> errs = errors();
            m.put("errors_total", errs.size());
            m.put("errors_here", wrap(about.stream().filter(DebugText::isError).toList()));
            List<String> warns = warnings();
            if (!warns.isEmpty() && warningsListed > 0) m.put("warnings", wrap(warns.subList(0, Math.min(warningsListed, warns.size()))));
            List<String> other = errs.stream().filter(e -> !about.contains(e)).toList();
            if (!other.isEmpty() && otherErrorsListed > 0) {
                m.put("errors_elsewhere", wrap(other.subList(0, Math.min(otherErrorsListed, other.size()))));
            }
            if (dropped > 0) m.put("lines_dropped", dropped);
            return m;
        }
    }

    static List<Object> wrap(List<String> lines) {
        List<Object> out = new ArrayList<>();
        for (String l : lines) out.add(Untrusted.wrap("denizen_debug", l));
        return out;
    }

    /** Reloads every script now, capturing Denizen's debug output (load errors and warnings). Any thread. */
    Reload reload() throws Exception {
        DebugText.Sink sink = cfg.debugSink();
        return s.sync(() -> {
            Consumer<String> prev = DebugInternals.specialBackupSender;
            long t0 = System.nanoTime();
            DebugInternals.specialBackupSender = sink;
            try {
                DenizenCore.reloadScripts(false, null);
            } finally {
                DebugInternals.specialBackupSender = prev;
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            return new Reload(sink.lines(), sink.dropped(), CoreConfiguration.shouldShowDebug, ms);
        });
    }
}
