package net.angw.mmcp.modules.minepacks;

import at.pcgamingfreaks.Minepacks.Bukkit.API.Backpack;
import at.pcgamingfreaks.Minepacks.Bukkit.API.MinepacksPlugin;
import com.destroystokyo.paper.profile.PlayerProfile;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Minepacks backpacks: read contents; clearing is DESTRUCTIVE (two-step). */
public final class MinepacksModule implements Addon {
    private AddonServices s;


    @Override
    public String id() {
        return "minepacks";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("Minepacks");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        if (MinepacksPlugin.getInstance() == null) throw new IllegalStateException("Minepacks API not ready");
    }

    private Backpack backpack(OfflinePlayer op) throws Exception {
        CompletableFuture<Backpack> f = new CompletableFuture<>();
        s.sync(() -> {
            MinepacksPlugin.getInstance().getBackpack(op, new at.pcgamingfreaks.Minepacks.Bukkit.API.Callback<>() {
                @Override
                public void onResult(Backpack b) {
                    f.complete(b);
                }

                @Override
                public void onFail() {
                    f.complete(null);
                }
            }, false);
            return null;
        });
        Backpack b = f.get(s.config().getLong("timeouts.load-ms", 10_000, 1_000, 120_000), TimeUnit.MILLISECONDS);
        if (b == null) throw ToolError.notFound(op.getName() + " has no backpack");
        return b;
    }

    /** Clearing is for the backpack's owner when an in-game task asks (the preview refuses already). */
    private static OfflinePlayer own(CallContext ctx, OfflinePlayer owner) {
        ctx.requireOwner(owner.getUniqueId(), "backpack");
        return owner;
    }

    /** The owner's name from the online player or the server's profile cache; never a playerdata read. */
    private static String owner(Backpack b) {
        Player p = b.getOwnerPlayer();
        if (p != null) return p.getName();
        PlayerProfile profile = Bukkit.createProfile(b.getOwnerId());
        return profile.completeFromCache() && profile.getName() != null ? profile.getName() : b.getOwnerId().toString();
    }

    private Map<String, Object> describe(Backpack b) {
        List<Map<String, Object>> slots = new ArrayList<>();
        ItemStack[] c = b.getInventory().getContents();
        for (int i = 0; i < c.length; i++) {
            Map<String, Object> it = s.describeItem(c[i]);
            if (it == null) continue;
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("slot", i);
            e.putAll(it);
            slots.add(e);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("owner", owner(b));
        m.put("size", b.getSize());
        m.put("slots", slots);
        return m;
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("minepacks_query")
                        .title("Minepacks: backpack")
                        .description("Contents of a player's Minepacks backpack (online or offline).")
                        .schema(Schema.object().req("player", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler((a, ctx) -> {
                            Backpack b = backpack(s.sync(() -> s.player(a.string("player"))));
                            return ToolResult.of(s.sync(() -> describe(b)));
                        }),
                ToolDef.builder("minepacks_clear")
                        .title("Minepacks: clear backpack")
                        .description("Empties a player's backpack. DESTRUCTIVE, two-step: the preview lists what would be deleted.")
                        .schema(s.withConfirm(Schema.object().req("player", Schema.string(null))))
                        .effect(Effect.DESTRUCTIVE)
                        .handler(s.twoStep("minepacks_clear",
                                (a, ctx) -> {
                                    Backpack b = backpack(s.sync(() -> own(ctx, s.player(a.string("player")))));
                                    return s.sync(() -> describe(b));
                                },
                                (a, ctx) -> {
                                    Backpack b = backpack(s.sync(() -> own(ctx, s.player(a.string("player")))));
                                    return ToolResult.of(s.sync(() -> {
                                        b.clear();
                                        b.setChanged();
                                        b.save();
                                        return Map.of("cleared", owner(b));
                                    }));
                                })));
    }
}
