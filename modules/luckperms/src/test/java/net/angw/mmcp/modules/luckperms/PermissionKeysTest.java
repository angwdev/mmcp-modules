package net.angw.mmcp.modules.luckperms;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PermissionKeysTest {
    @Test
    void wildcardsAndPrivilegedNodesAreSensitive() {
        assertTrue(PermissionKeys.sensitive("*"));
        assertTrue(PermissionKeys.sensitive("essentials.*"));
        assertTrue(PermissionKeys.sensitive("LuckPerms.user.permission.set"));
        assertTrue(PermissionKeys.sensitive("mmcp.role.admin"));
        assertTrue(PermissionKeys.sensitive(" Essentials.Sudo "));
        assertFalse(PermissionKeys.sensitive("essentials.home"));
        assertFalse(PermissionKeys.sensitive("worldedit.wand"));
    }

    @Test
    void regexNodesAreSensitiveWhateverTheyMatch() {
        assertTrue(PermissionKeys.regex("r=.+"));
        assertTrue(PermissionKeys.regex("R=essentials\\.(sudo|msg)"));
        assertFalse(PermissionKeys.regex("region.enter"));
        assertTrue(PermissionKeys.sensitive("r=.+"));
        assertTrue(PermissionKeys.sensitive("R=essentials\\.home"));
    }

    @Test
    void shorthandNodesAreSensitiveBecauseTheyExpand() {
        assertTrue(PermissionKeys.shorthand("essentials.(sudo|msg)"));
        assertTrue(PermissionKeys.shorthand("essentials.{sudo,msg}"));
        assertFalse(PermissionKeys.shorthand("essentials.msg"));
        assertTrue(PermissionKeys.sensitive("essentials.(sudo|msg)"));
        assertTrue(PermissionKeys.sensitive("(luckperms|x).user.info"));
        assertTrue(PermissionKeys.sensitive("essentials.{home,sudo}"));
    }

    @Test
    void configuredListsReplaceTheBuiltInOnes() {
        List<String> nodes = List.of(" Essentials.GameMode ", "worldedit.anyblock");
        List<String> prefixes = List.of("CoreProtect.");
        assertTrue(PermissionKeys.sensitive("essentials.gamemode", nodes, prefixes));
        assertTrue(PermissionKeys.sensitive("WorldEdit.AnyBlock", nodes, prefixes));
        assertTrue(PermissionKeys.sensitive("coreprotect.rollback", nodes, prefixes));
        // Off the configured lists: no longer refused.
        assertFalse(PermissionKeys.sensitive("essentials.sudo", nodes, prefixes));
        assertFalse(PermissionKeys.sensitive("luckperms.user.info", nodes, prefixes));
        assertFalse(PermissionKeys.sensitive("essentials.gamemode.creative", nodes, prefixes));
    }

    @Test
    void wildcardRegexAndShorthandStaySensitiveWithEmptyLists() {
        List<String> none = List.of();
        assertTrue(PermissionKeys.sensitive("*", none, none));
        assertTrue(PermissionKeys.sensitive("essentials.*", none, none));
        assertTrue(PermissionKeys.sensitive("r=.+", none, none));
        assertTrue(PermissionKeys.sensitive("essentials.{home,sudo}", none, none));
        assertFalse(PermissionKeys.sensitive("essentials.sudo", none, none));
    }
}
