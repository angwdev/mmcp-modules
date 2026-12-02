package net.angw.mmcp.modules.citizens;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.Untrusted;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.trait.ShopTrait;

/**
 * Citizens in depth: NPCs with shops (items, Vault money, XP levels), click commands (ADMIN), speech, waypoints,
 * skins and poses, with a backup before every change and per-NPC restore. Keeps the tool names of MMCP's first
 * Citizens module as deprecated aliases. Works on Citizens' main registry only, so
 * MMCP's agent bodies (their own registry) are never touched.
 */
public final class CitizensAddon implements Addon {
    private AddonServices services;
    private Npcs npcs;

    @Override
    public String id() {
        return "citizens";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    /** Citizens is enabled before it has loaded its NPCs. */
    @Override
    public String readyEvent() {
        return "net.citizensnpcs.api.event.CitizensEnableEvent";
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("Citizens");
    }


    @Override
    public void probe() throws Exception {
        CitizensAPI.getNPCRegistry().sorted();
        Npcs.citizens().getShops();
        // Private fields this addon reads or sets; fail here, not in the first call, if a Citizens update renamed them.
        ShopTrait.class.getDeclaredField("rightClickShop");
        ShopTrait.NPCShopItem.class.getDeclaredField("timesPurchasable");
        ShopTrait.NPCShopItem.class.getDeclaredField("globalTimesPurchasable");
        ShopTrait.NPCShopItem.class.getDeclaredField("display");
        ShopTrait.NPCShopPage.class.getDeclaredField("items");
    }

    @Override
    public void enable(AddonServices services) {
        this.services = services;
        this.npcs = new Npcs(services);
        services.on(ShopTrait.NPCShopPurchaseEvent.class, e -> {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("player", e.getPlayer().getName());
            e.getShop().getNPC().ifPresent(n -> {
                d.put("npc", n.getId());
                d.put("npc_name", Untrusted.wrap("npc_name", n.getName()));
            });
            services.publish("citizens.shop_purchase", d);
        });
    }

    @Override
    public List<ToolDef> tools() {
        NpcTools t = new NpcTools(npcs);
        RemoveRestore rr = new RemoveRestore(npcs);
        List<ToolDef> out = new ArrayList<>(List.of(
                t.query(), t.create(), t.edit(),
                new Shops(npcs).tool(),
                new ClickCommands(npcs).tool(),
                rr.remove(), rr.restore()));
        out.addAll(new Legacy(npcs, t, rr).tools());
        return out;
    }

    @Override
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        int count = 0;
        int shops = 0;
        for (NPC n : CitizensAPI.getNPCRegistry()) {
            count++;
            if (n.hasTrait(ShopTrait.class)) shops++;
        }
        m.put("npcs", count);
        m.put("shops", shops);
        m.put("economy", Shops.hasEconomy());
        m.put("sentinel", CitizensAPI.getTraitFactory().getTraitClass("sentinel") != null);
        return m;
    }
}
