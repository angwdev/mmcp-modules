package net.angw.mmcp.modules.denizen;

import com.denizenscript.denizencore.DenizenCore;
import com.denizenscript.denizencore.scripts.ScriptRegistry;
import com.denizenscript.denizencore.scripts.queues.ScriptQueue;
import com.denizenscript.denizencore.utilities.CoreConfiguration;
import com.denizenscript.denizencore.utilities.ExCommandHelper;
import com.denizenscript.denizencore.utilities.debugging.DebugInternals;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.angw.mmcp.modules.denizen.meta.Meta;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.ToolDef;

/**
 * Denizen scripting backed by Denizen's own documentation: meta lookups and a script checker (READ), script files under
 * {@code plugins/Denizen/scripts/mmcp/} with captured load errors (ADMIN), and running tasks or single lines (ADMIN,
 * two-step). The docs pack and meta come from the Denizen and Denizen-Core commits pinned in docs.lock (MIT).
 * Also reads and edits Denizen flags ({@link FlagTools}: denizen_query, denizen_edit).
 */
public final class DenizenAddon implements Addon {
    private DenizenHost host;
    private FlagTools flags;

    @Override
    public String id() {
        return "denizen";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("Denizen");
    }

    @Override
    public void probe() throws Exception {
        DenizenCore.commandRegistry.instances.size();
        DenizenCore.serverFlagMap.listAllFlags();
        ScriptRegistry.scriptContainers.size();
        DenizenHost.scriptsFolder();
        // Internals the reload capture and the runner rely on; fail here, not in the first call, if a Denizen update moved them.
        DebugInternals.class.getField("specialBackupSender");
        ScriptQueue.class.getField("debugOutput");
        ExCommandHelper.class.getMethod("runString", String.class, String.class,
                com.denizenscript.denizencore.scripts.ScriptEntryData.class, java.util.function.Consumer.class);
        try (InputStream in = DenizenAddon.class.getResourceAsStream("/" + Meta.RESOURCE)) {
            if (in == null) throw new IOException(Meta.RESOURCE + " is missing from the addon jar");
        }
    }

    @Override
    public void enable(AddonServices services) {
        this.host = new DenizenHost(services);
        this.flags = new FlagTools(services, host.cfg);
        String w = host.versionWarning();
        if (w != null) services.logger().warning(w);
    }

    @Override
    public List<ToolDef> tools() {
        MetaTools meta = new MetaTools(host);
        List<ToolDef> out = new ArrayList<>(List.of(meta.meta(), meta.check(), new ScriptTools(host).tool(), new RunTool(host).tool()));
        out.addAll(flags.tools());
        return out;
    }

    @Override
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>(host.versions());
        m.put("scripts_folder", DenizenHost.serverRelative(DenizenHost.mmcpFolder()));
        try {
            m.put("mmcp_script_files", ScriptFiles.list(DenizenHost.mmcpFolder()).size());
        } catch (IOException e) {
            m.put("mmcp_script_files", "? (" + e.getMessage() + ")");
        }
        m.put("loaded_scripts", ScriptRegistry.scriptContainers.size());
        m.put("debug_enabled", CoreConfiguration.shouldShowDebug);
        return m;
    }
}
