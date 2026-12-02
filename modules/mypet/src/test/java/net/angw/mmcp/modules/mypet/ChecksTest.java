package net.angw.mmcp.modules.mypet;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.Keyle.MyPet.api.entity.Pet;
import de.Keyle.MyPet.api.skill.skills.Behavior;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.EntityHook;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import org.junit.jupiter.api.Test;

class ChecksTest {
    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-00000000a11c");
    private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-000000000b0b");
    private static final List<String> RENAME_ONLY = Settings.DEFAULTS.agentEditActions();

    private static CallContext mcp(Effect scope) {
        return new CallContext("s", "token", scope, "client", CallContext.Progress.NONE);
    }

    private static CallContext inGame(UUID player, Effect scope) {
        return mcp(scope).withActor(player);
    }

    private static ErrorCode code(Runnable r) {
        return assertThrows(ToolError.class, r::run).code();
    }

    // ------------------------------------------------------------------ owner rule

    @Test
    void inGameTaskCannotTouchAnotherPlayersPet() {
        assertEquals(ErrorCode.FORBIDDEN, code(() -> Checks.requireOwner(inGame(ALICE, Effect.WRITE), BOB)));
        assertEquals(ErrorCode.FORBIDDEN, code(() -> Checks.requireOwner(inGame(ALICE, Effect.DESTRUCTIVE), BOB)));
    }

    @Test
    void inGameTaskMayTouchItsOwnPet() {
        assertDoesNotThrow(() -> Checks.requireOwner(inGame(ALICE, Effect.WRITE), ALICE));
    }

    @Test
    void mcpClientsAndAdminTasksAreNotLimited() {
        assertDoesNotThrow(() -> Checks.requireOwner(mcp(Effect.WRITE), BOB));
        assertDoesNotThrow(() -> Checks.requireOwner(inGame(ALICE, Effect.ADMIN), BOB));
        assertDoesNotThrow(() -> Checks.requireOwner(null, BOB));
    }

    @Test
    void inGameTaskMayOnlyRenameThroughMypetEdit() {
        assertDoesNotThrow(() -> Checks.requireOperator(inGame(ALICE, Effect.WRITE), "rename", RENAME_ONLY));
        for (String a : List.of("add_xp", "set_level", "heal", "feed", "skilltree")) {
            assertEquals(ErrorCode.FORBIDDEN, code(() -> Checks.requireOperator(inGame(ALICE, Effect.WRITE), a, RENAME_ONLY)), a);
            assertDoesNotThrow(() -> Checks.requireOperator(mcp(Effect.WRITE), a, RENAME_ONLY));
            assertDoesNotThrow(() -> Checks.requireOperator(inGame(ALICE, Effect.ADMIN), a, RENAME_ONLY));
        }
    }

    @Test
    void theConfigCanLetInGameTasksUseMoreEditActions() {
        List<String> more = List.of("rename", "heal", "feed");
        assertDoesNotThrow(() -> Checks.requireOperator(inGame(ALICE, Effect.WRITE), "heal", more));
        assertEquals(ErrorCode.FORBIDDEN, code(() -> Checks.requireOperator(inGame(ALICE, Effect.WRITE), "add_xp", more)));
        assertEquals(ErrorCode.FORBIDDEN, code(() -> Checks.requireOperator(inGame(ALICE, Effect.WRITE), "rename", List.of())));
    }

    @Test
    void xpAndLevelAreCappedByTheConfig() {
        assertEquals(5.0, Checks.xp(5, 10));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.xp(11, 10)));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.xp(0, 10)));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.xp(Double.NaN, 10)));
        assertEquals(10, Checks.level(10, 10));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.level(11, 10)));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.level(0, 10)));
    }

    // ------------------------------------------------------------------ entity hook

    @Test
    void bodyHitsAPetOnlyForItsOwnerOrAdmin() {
        assertNull(Checks.hookRefusal(EntityHook.Action.ATTACK, ALICE, inGame(ALICE, Effect.WRITE)));
        assertNotNull(Checks.hookRefusal(EntityHook.Action.ATTACK, ALICE, inGame(BOB, Effect.WRITE)));
        assertNotNull(Checks.hookRefusal(EntityHook.Action.ATTACK, ALICE, mcp(Effect.WRITE)));
        assertNotNull(Checks.hookRefusal(EntityHook.Action.ATTACK, ALICE, mcp(Effect.DESTRUCTIVE)));
        assertNull(Checks.hookRefusal(EntityHook.Action.ATTACK, ALICE, mcp(Effect.ADMIN)));
        assertNull(Checks.hookRefusal(EntityHook.Action.ATTACK, ALICE, inGame(BOB, Effect.ADMIN)));
    }

    @Test
    void useIsForTheOwnerOrMcpClients() {
        assertNull(Checks.hookRefusal(EntityHook.Action.USE, ALICE, inGame(ALICE, Effect.WRITE)));
        assertNull(Checks.hookRefusal(EntityHook.Action.USE, ALICE, mcp(Effect.WRITE)));
        assertNotNull(Checks.hookRefusal(EntityHook.Action.USE, ALICE, inGame(BOB, Effect.WRITE)));
    }

    @Test
    void genericEntityToolsNeedAdminForPets() {
        for (EntityHook.Action a : List.of(EntityHook.Action.CHANGE, EntityHook.Action.REMOVE)) {
            assertNotNull(Checks.hookRefusal(a, ALICE, inGame(ALICE, Effect.WRITE)));
            assertNotNull(Checks.hookRefusal(a, ALICE, mcp(Effect.DESTRUCTIVE)));
            assertNull(Checks.hookRefusal(a, ALICE, mcp(Effect.ADMIN)));
        }
    }

    // ------------------------------------------------------------------ spawn outcomes

    @Test
    void everySpawnFlagHasWords() {
        for (Pet.SpawnFlags f : Pet.SpawnFlags.values()) {
            assertTrue(Checks.SPAWN_WORDS.containsKey(f.name()), "no words for " + f);
            Map<String, Object> m = Checks.spawnOutcome(f.name());
            boolean ok = f == Pet.SpawnFlags.Success || f == Pet.SpawnFlags.AlreadyHere;
            assertEquals(ok, m.get("ok"), f.name());
            assertEquals(!ok, m.containsKey("what_to_do"), f.name() + ": a failure says what to do");
        }
        assertEquals(Pet.SpawnFlags.values().length, Checks.SPAWN_WORDS.size(), "no words for flags MyPet lacks");
    }

    @Test
    void unknownOutcomeIsReportedNotThrown() {
        assertEquals("unknown MyPet outcome", Checks.spawnOutcome("Teleported").get("meaning"));
    }

    // ------------------------------------------------------------------ behaviour

    @Test
    void behaviourModesMatchMyPet() {
        List<String> mine = Checks.MODES;
        assertEquals(Behavior.BehaviorMode.values().length, mine.size());
        for (Behavior.BehaviorMode m : Behavior.BehaviorMode.values()) assertTrue(mine.contains(m.name()), m.name());
    }

    @Test
    void behaviourModeIsValidatedAgainstThePetsModes() {
        List<String> usable = List.of("Normal", "Friendly");
        assertEquals("Friendly", Checks.behaviorMode("friendly", usable));
        assertEquals("Normal", Checks.behaviorMode(" NORMAL ", usable));
        ToolError e = assertThrows(ToolError.class, () -> Checks.behaviorMode("Aggressive", usable));
        assertEquals(ErrorCode.FORBIDDEN, e.code());
        assertTrue(e.getMessage().contains("[Normal, Friendly]"), e.getMessage());
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.behaviorMode("Sleepy", usable)));
    }

    // ------------------------------------------------------------------ names

    @Test
    void namesTakeColoursOnly() {
        assertEquals("Rex", Checks.petName(" Rex ", 32, 256));
        assertEquals("<red>Rex</red>", Checks.petName("<red>Rex</red>", 32, 256));
        assertEquals("<#ff8800><b>Rex", Checks.petName("<#ff8800><b>Rex", 32, 256));
        assertEquals("<gradient:red:#0000ff>Rex</gradient>", Checks.petName("<gradient:red:#0000ff>Rex</gradient>", 32, 256));
        assertEquals("<rainbow>Rex", Checks.petName("<rainbow>Rex", 32, 256));
        assertEquals("<!italic>Rex", Checks.petName("<!italic>Rex", 32, 256));
    }

    @Test
    void namesRefuseActiveTags() {
        for (String bad : List.of("<click:run_command:/op me>Rex", "<hover:show_text:'x'>Rex", "<insert:op>Rex",
                "<lang:x>Rex", "<selector:@a>", "<key:key.jump>", "<nbt:block:1 2 3:x>")) {
            assertEquals(ErrorCode.FORBIDDEN, code(() -> Checks.petName(bad, 64, 256)), bad);
        }
    }

    @Test
    void namesRefuseOddText() {
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.petName("", 32, 256)));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.petName("<red></red>", 32, 256)));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.petName("a\nb", 32, 256)));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.petName("§cRex", 32, 256)));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.petName("a < b", 32, 256)));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.petName("x".repeat(33), 32, 256)));
        assertEquals("<red>" + "x".repeat(32), Checks.petName("<red>" + "x".repeat(32), 32, 256), "tags do not count");
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.petName("<red>" + "x".repeat(20), 32, 24)), "the configured length counts tags");
    }

    // ------------------------------------------------------------------ lookup

    @Test
    void pickByUuidNameOrDefault() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("11111111-1111-1111-1111-111111111111", "Rex");
        names.put("22222222-2222-2222-2222-222222222222", "Luna");
        assertEquals("22222222-2222-2222-2222-222222222222", Checks.pick("luna", names, true, "Alice"));
        assertEquals("11111111-1111-1111-1111-111111111111", Checks.pick("11111111-1111-1111-1111-111111111111", names, false, "Alice"));
        assertEquals("11111111-1111-1111-1111-111111111111", Checks.pick(null, names, true, "Alice"));
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.pick(null, names, false, "Alice")));
        assertEquals(ErrorCode.NOT_FOUND, code(() -> Checks.pick("Max", names, true, "Alice")));
        assertEquals(ErrorCode.NOT_FOUND, code(() -> Checks.pick(null, Map.of(), true, "Alice")));
        names.put("33333333-3333-3333-3333-333333333333", "rex");
        assertEquals(ErrorCode.INVALID_ARGUMENT, code(() -> Checks.pick("Rex", names, true, "Alice")), "two pets called Rex");
    }

    @Test
    void visibleNameDropsTags() {
        assertEquals("Rex", Checks.visibleName("<red><b>Rex</b></red>"));
        assertEquals("", Checks.visibleName(null));
    }
}
