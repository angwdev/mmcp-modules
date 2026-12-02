package net.angw.mmcp.modules.executableitems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.angw.mmcp.modules.executableitems.MiniCommands.Dispatch;
import net.angw.mmcp.modules.executableitems.MiniCommands.ListKind;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Commands;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import org.junit.jupiter.api.Test;

/** The ADMIN tool's check of what CHAT and the block-setting mini-commands dispatch, and ei_restore's choice of backup. */
class AdminChecksTest {
    private static final MiniCommands.Registry REG = MiniCommandsTest.registry();

    /** A stand-in for MMCP's command policy: roots (and what execute runs) against a block list or an allow list. */
    @SuppressWarnings("deprecation") // a stand-in for MMCP's policy implements the caller-less checks too
    private static final class Policy implements Commands {
        final boolean allowlist;
        final Set<String> roots;
        final List<String> seen = new ArrayList<>();

        Policy(boolean allowlist, String... roots) {
            this.allowlist = allowlist;
            this.roots = Set.of(roots);
        }

        @Override
        public Decision check(String line) {
            // Like MMCP's policy: a leading '/' is not part of the command.
            String[] words = line.strip().replaceFirst("^/+\\s*", "").toLowerCase(Locale.ROOT).split("\\s+");
            List<String> found = new ArrayList<>(List.of(words[0]));
            for (int i = 1; i + 1 < words.length; i++) if (words[0].equals("execute") && words[i].equals("run")) found.add(words[i + 1]);
            for (String root : found) {
                if (allowlist != roots.contains(root)) return new Decision(false, line, "'" + root + "' is refused");
            }
            return new Decision(true, line, null);
        }

        @Override
        public Decision checkDeferred(String line, boolean asServer) {
            seen.add((asServer ? "server: " : "player: ") + line);
            return check(line);
        }

        @Override
        public Map<String, Object> run(CallContext ctx, String line) {
            throw new UnsupportedOperationException();
        }
    }

    private static List<Dispatch> dispatches(ListKind list, String line) {
        return MiniCommands.classify(REG, list, line).dispatches();
    }

    @Test
    void chatCommandGoesThroughThePolicyAsThePlayer() {
        Policy blocksSpawn = new Policy(false, "spawn");
        String refused = ActivatorTools.dispatchRefusal(blocksSpawn, null, dispatches(ListKind.PLAYER, "CHAT /spawn"));
        assertNotNull(refused);
        assertTrue(refused.contains("as the player") && refused.contains("'spawn' is refused"), refused);
        assertEquals(List.of("player: spawn"), blocksSpawn.seen);
        // Hidden behind what SCore's colour pass removes: still the same command.
        assertNotNull(ActivatorTools.dispatchRefusal(new Policy(false, "spawn"), null, dispatches(ListKind.PLAYER, "CHAT /spNO_COLORawn")));
        assertNotNull(ActivatorTools.dispatchRefusal(new Policy(false, "spawn"), null, dispatches(ListKind.PLAYER, "CHAT <reset>/spawn %player%")));
        // With an allow list the command must be on it; placeholders are checked with a stand-in word.
        Policy allowsWarp = new Policy(true, "warp");
        assertNull(ActivatorTools.dispatchRefusal(allowsWarp, null, dispatches(ListKind.PLAYER, "CHAT /warp  %player%")));
        assertTrue(allowsWarp.seen.contains("player: warp Player"), allowsWarp.seen.toString());
        assertNotNull(ActivatorTools.dispatchRefusal(new Policy(true, "say"), null, dispatches(ListKind.PLAYER, "CHAT /warp  home")));
    }

    @Test
    void plainChatNeedsNoCheckAndUncheckableChatIsRefused() {
        Policy nothingAllowed = new Policy(true);
        assertNull(ActivatorTools.dispatchRefusal(nothingAllowed, null, dispatches(ListKind.PLAYER, "CHAT hello there")));
        assertTrue(nothingAllowed.seen.isEmpty());
        Policy anything = new Policy(false);
        String refused = ActivatorTools.dispatchRefusal(anything, null, dispatches(ListKind.PLAYER, "CHAT %said%"));
        assertNotNull(refused);
        assertTrue(refused.contains("placeholder"), refused);
        assertTrue(anything.seen.isEmpty(), "refused without asking the policy");
    }

    @Test
    void blockSettersNeedExecuteAndSetblockAsTheServer() {
        for (String line : List.of("SET_BLOCK STONE", "SET_BLOCK_POS 0 64 0 STONE", "REPLACE_BLOCK STONE")) {
            Policy onlySay = new Policy(true, "say");
            String refused = ActivatorTools.dispatchRefusal(onlySay, null, dispatches(ListKind.PLAYER, line));
            assertNotNull(refused, line);
            assertTrue(refused.contains("as the server"), refused);
            assertEquals(List.of("server: " + MiniCommands.SETBLOCK_LINE), onlySay.seen, line);
            assertNotNull(ActivatorTools.dispatchRefusal(new Policy(true, "execute"), null, dispatches(ListKind.PLAYER, line)), line);
            assertNotNull(ActivatorTools.dispatchRefusal(new Policy(false, "setblock"), null, dispatches(ListKind.PLAYER, line)), line);
            assertNull(ActivatorTools.dispatchRefusal(new Policy(true, "execute", "setblock"), null, dispatches(ListKind.PLAYER, line)), line);
            assertNull(ActivatorTools.dispatchRefusal(new Policy(false, "op"), null, dispatches(ListKind.PLAYER, line)), line);
        }
        assertNotNull(ActivatorTools.dispatchRefusal(new Policy(true, "say"), null, dispatches(ListKind.BLOCK, "SETTEMPBLOCK STONE 20")));
    }

    @Test
    void otherMiniCommandsDispatchNothing() {
        Policy nothingAllowed = new Policy(true);
        for (String line : List.of("SEND_MESSAGE /spawn", "GIVE_MONEY 10", "DAMAGE 5", "FLY_ON")) {
            assertNull(ActivatorTools.dispatchRefusal(nothingAllowed, null, dispatches(ListKind.PLAYER, line)), line);
        }
        assertTrue(nothingAllowed.seen.isEmpty());
    }

    /** What ActivatorTools does with a runner line: every possible start is checked as a server command. */
    private static boolean nestedRefused(Policy policy, String line) {
        for (String start : MiniCommands.nestedStarts(line)) {
            if (!policy.checkDeferred(ActivatorTools.probe(start), true).allowed()) return true;
            if (ActivatorTools.dispatchRefusal(policy, null, MiniCommands.nestedDispatches(start)) != null) return true;
        }
        return false;
    }

    @Test
    void aBlockedCommandGluedToASeparatorIsStillFound() {
        for (String line : List.of("AROUND 5 true stop", "AROUND 5 true SEND_MESSAGE hi <+> stop", "AROUND 5 true SEND_MESSAGE hi<+>stop",
                "AROUND 5 true CONDITIONS(%player_health%>5)stop", "AROUND 5 true CONDITIONS(a=b) stop now",
                "AROUND 5 AROUND 3 SEND_MESSAGE a<+::step1>stop", "AROUND 5 true /stop", "AROUND 5 true CHAT /stop",
                "AROUND 5 true CONDITIONS(a=b)CHAT /stop")) {
            assertTrue(nestedRefused(new Policy(false, "stop"), line), line);
        }
        for (String line : List.of("AROUND 5 true SEND_MESSAGE hi", "AROUND 5 true CONDITIONS(%player_health%>5)SEND_MESSAGE hi <+> DAMAGE 1",
                "AROUND 5 true SEND_MESSAGE never stopping")) {
            assertTrue(!nestedRefused(new Policy(false, "stop"), line), line);
        }
    }

    private static Backups.Backup backup(String id, String label) {
        return new Backups.Backup(id, label, Instant.EPOCH, List.of("plugins/ExecutableItems/items/mmcp/blade.yml"), List.of());
    }

    @Test
    void restoreByIdSkipsTheBackupsARestoreTook() {
        Backups.Backup beforeRestore = backup("3", RemoveRestore.BEFORE_RESTORE + "1");
        Backups.Backup otherItem = backup("2b", "ei_item edit other");
        Backups.Backup edit = backup("2", "ei_item edit blade");
        Backups.Backup create = backup("1", "ei_item create blade");
        List<Backups.Backup> newestFirst = List.of(beforeRestore, otherItem, edit, create);
        assertEquals(edit, RemoveRestore.newestHolding(newestFirst, "blade", b -> b != otherItem));
        // Repeating the lookup after a restore gives the same backup: the restore's own backup is never chosen.
        assertEquals(edit, RemoveRestore.newestHolding(List.of(backup("4", RemoveRestore.BEFORE_RESTORE + "2"), beforeRestore, edit, create),
                "blade", b -> true));
        ToolError none = assertThrows(ToolError.class, () -> RemoveRestore.newestHolding(List.of(beforeRestore), "blade", b -> true));
        assertEquals(ErrorCode.NOT_FOUND, none.code());
        assertThrows(ToolError.class, () -> RemoveRestore.newestHolding(newestFirst, "blade", b -> false));
    }
}
