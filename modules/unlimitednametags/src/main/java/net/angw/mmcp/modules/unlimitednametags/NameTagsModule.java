package net.angw.mmcp.modules.unlimitednametags;

import java.util.List;
import java.util.Map;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolResult;
import org.alexdev.unlimitednametags.api.UNTAPI;
import org.bukkit.entity.Player;

/** UnlimitedNameTags: hide / show / refresh a player's name tag. */
public final class NameTagsModule implements Addon {
    private AddonServices s;


    @Override
    public String id() {
        return "unlimitednametags";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("UnlimitedNameTags");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        UNTAPI.getInstance().nametagManager();
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(ToolDef.builder("unlimitednametags_edit")
                .title("Name tags: hide / show")
                .description("UnlimitedNameTags: hide {player} or show {player} an online player's name tag, or refresh {player} it after their data changed.")
                .schema(Schema.object()
                        .req("action", Schema.enumOf("Action", "hide", "show", "refresh"))
                        .req("player", Schema.string(null)))
                .effect(Effect.WRITE)
                .handler((a, ctx) -> ToolResult.of(s.sync(() -> {
                    Player p = s.onlinePlayer(a.string("player"));
                    ctx.requireOwner(p.getUniqueId(), "name tag");
                    UNTAPI api = UNTAPI.getInstance();
                    switch (a.action("action", List.of("hide", "show", "refresh"))) {
                        case "hide" -> api.hideNametag(p.getUniqueId());
                        case "show" -> api.showNametag(p.getUniqueId());
                        default -> {
                            api.hideNametag(p.getUniqueId());
                            api.showNametag(p.getUniqueId());
                        }
                    }
                    return Map.of("player", p.getName(), "action", a.string("action"));
                }))));
    }
}
