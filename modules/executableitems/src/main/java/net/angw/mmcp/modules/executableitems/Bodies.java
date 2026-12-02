package net.angw.mmcp.modules.executableitems;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.npc.NPCRegistry;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * MMCP's agent bodies, found by name in the Citizens registry MMCP keeps them in ({@code give.agent-registry} in
 * config.yml, default {@code mmcp-agents}). Citizens is a soft dependency: without it there are no bodies, and the
 * Citizens classes are only loaded when it is enabled.
 */
final class Bodies {
    private Bodies() {}

    /** Main thread: the spawned body with this name in the named registry, or null. */
    static Player find(String name, String registry) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Citizens")) return null;
        return Lookup.find(name, registry);
    }

    private static final class Lookup {
        static Player find(String name, String registry) {
            NPCRegistry reg = CitizensAPI.getNamedNPCRegistry(registry);
            if (reg == null) return null;
            for (NPC n : reg) {
                if (n.isSpawned() && n.getEntity() instanceof Player p && n.getName().equalsIgnoreCase(name)) return p;
            }
            return null;
        }
    }
}
