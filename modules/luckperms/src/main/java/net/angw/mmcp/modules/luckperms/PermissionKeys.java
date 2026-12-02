package net.angw.mmcp.modules.luckperms;

import java.util.List;
import java.util.Locale;

/**
 * What a permission string can grant, judged from the string alone. No LuckPerms types here, so the
 * rules are unit-tested without the plugin.
 */
final class PermissionKeys {
    private static final List<String> ESCALATING = List.of("minecraft.command.op", "minecraft.command.deop",
            "minecraft.command.stop", "minecraft.command.reload", "bukkit.command.reload", "bukkit.command.op",
            "minecraft.command.execute", "minecraft.command.function", "essentials.sudo", "essentials.sudo.exempt",
            "minecraft.commandblock");

    private PermissionKeys() {}

    /** Nodes that amount to privilege escalation: refused at WRITE. */
    static boolean sensitive(String perm) {
        String p = perm.toLowerCase(Locale.ROOT).trim();
        if (p.equals("*") || p.endsWith(".*") || p.contains("*")) return true;
        // Either form stands for a set of nodes that this list cannot see into.
        if (regex(perm) || shorthand(p)) return true;
        if (p.startsWith("luckperms.") || p.startsWith("mmcp.")) return true;
        return ESCALATING.contains(p);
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
