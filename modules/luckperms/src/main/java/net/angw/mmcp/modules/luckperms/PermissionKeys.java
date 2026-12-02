package net.angw.mmcp.modules.luckperms;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * What a permission string can grant, judged from the string alone. No LuckPerms types here, so the
 * rules are unit-tested without the plugin.
 */
final class PermissionKeys {
    /** Default for {@code guard.escalating-nodes}: single nodes that amount to operator power. */
    static final List<String> ESCALATING = List.of("minecraft.command.op", "minecraft.command.deop",
            "minecraft.command.stop", "minecraft.command.reload", "bukkit.command.reload", "bukkit.command.op",
            "minecraft.command.execute", "minecraft.command.function", "essentials.sudo", "essentials.sudo.exempt",
            "minecraft.commandblock");
    /** Default for {@code guard.protected-prefixes}: every node starting with one of these. */
    static final List<String> PROTECTED_PREFIXES = List.of("luckperms.", "mmcp.");

    private PermissionKeys() {}

    /** {@link #sensitive(String, Collection, Collection)} with the built-in lists. */
    static boolean sensitive(String perm) {
        return sensitive(perm, ESCALATING, PROTECTED_PREFIXES);
    }

    /**
     * Nodes that amount to privilege escalation: refused at WRITE. Wildcards, regex and shorthand nodes always
     * are; so is every node in {@code escalating} and every node starting with one of {@code prefixes}
     * (both compared without regard to case).
     */
    static boolean sensitive(String perm, Collection<String> escalating, Collection<String> prefixes) {
        String p = perm.toLowerCase(Locale.ROOT).trim();
        if (p.contains("*")) return true;
        // Either form stands for a set of nodes that this list cannot see into.
        if (regex(perm) || shorthand(p)) return true;
        for (String pre : prefixes) {
            if (p.startsWith(pre.toLowerCase(Locale.ROOT).trim())) return true;
        }
        for (String node : escalating) {
            if (p.equals(node.toLowerCase(Locale.ROOT).trim())) return true;
        }
        return false;
    }

    /** A LuckPerms regex node ({@code r=...} or {@code R=...}): it matches every permission its pattern does. */
    static boolean regex(String perm) {
        String p = perm.trim();
        return p.startsWith("r=") || p.startsWith("R=");
    }

    /** LuckPerms shorthand ({@code a.{b,c}}, {@code a.(b|c)}): one node that expands to several. */
    static boolean shorthand(String perm) {
        for (int i = 0; i < perm.length(); i++) {
            char c = perm.charAt(i);
            if (c == '(' || c == ')' || c == '{' || c == '}' || c == '|') return true;
        }
        return false;
    }
}
