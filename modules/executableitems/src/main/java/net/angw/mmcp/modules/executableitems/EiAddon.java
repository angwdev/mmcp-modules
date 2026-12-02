package net.angw.mmcp.modules.executableitems;

import com.ssomar.executableitems.executableitems.ExecutableItem;
import com.ssomar.score.features.FeatureSettingsSCore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.ToolDef;

/**
 * ExecutableItems in depth: custom items edited through a validated model, abilities built from vetted SCore
 * mini-commands (WRITE) or from command lines under MMCP's command policy (ADMIN), give to players and agent bodies,
 * and remove/restore with a backup before every change. Keeps the tool names of MMCP's first ExecutableItems
 * module as deprecated aliases.
 */
public final class EiAddon implements Addon {
    private Ei ei;

    @Override
    public String id() {
        return "executableitems";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("ExecutableItems", "SCore");
    }


    @Override
    public void probe() {
        Ei.manager().getLoadedObjects();
        Ei.loader().getConfigsPath();
        if (FeatureSettingsSCore.values().length == 0) throw new IllegalStateException("SCore reports no feature keys");
    }

    @Override
    public void enable(AddonServices services) {
        this.ei = new Ei(services);
        // Lines are judged as SCore will read them, after its own colour pass.
        MiniCommands.colourPass = com.ssomar.score.utils.strings.StringConverter::coloredString;
        ei.registry();
        ei.triggers();
    }

    @Override
    public List<ToolDef> tools() {
        QueryTool query = new QueryTool(ei);
        ActivatorTools acts = new ActivatorTools(ei, query);
        RemoveRestore rr = new RemoveRestore(ei, query);
        GiveTool give = new GiveTool(ei);
        List<ToolDef> out = new ArrayList<>(List.of(
                query.tool(), new ItemTool(ei, query).tool(), acts.activator(), acts.commands(), give.tool(), rr.remove(), rr.restore()));
        out.addAll(new Legacy(ei, give).tools());
        return out;
    }

    @Override
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        List<ExecutableItem> all = Ei.manager().getAllObjects();
        Settings settings = ei.settings();
        String folder = "/items/" + settings.itemsFolder() + "/";
        int mine = 0;
        for (ExecutableItem it : all) {
            if (it.getPath() != null && it.getPath().replace('\\', '/').contains(folder)) mine++;
        }
        m.put("items", all.size());
        m.put("mmcp_items", mine);
        m.put("premium", Ei.premium());
        m.put("write_allowlist", settings.lines().allowed().size() + " mini-command names");
        return m;
    }
}
