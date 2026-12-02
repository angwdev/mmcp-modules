package net.angw.mmcp.modules.executableitems;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.npc.NPCRegistry;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * MMCP's agent bodies, found by name in the Citizens registry MMCP keeps them in ({@code mmcp-agents}). Citizens is a
 * soft dependency: without it there are no bodies, and the Citizens classes are only loaded when it is enabled.
 */
final class Bodies {
    private Bodies() {}

    static final String REGISTRY = "mmcp-agents";

    /** Main thread: the spawned body with this name, or null. */
    static Player find(String name) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Citizens")) return null;
        return Lookup.find(name);
    }

    private static final class Lookup {
        static Player find(String name) {
            NPCRegistry reg = CitizensAPI.getNamedNPCRegistry(REGISTRY);
            if (reg == null) return null;
            for (NPC n : reg) {
                if (n.isSpawned() && n.getEntity() instanceof Player p && n.getName().equalsIgnoreCase(name)) return p;
            }
            return null;
        }
    }
}
