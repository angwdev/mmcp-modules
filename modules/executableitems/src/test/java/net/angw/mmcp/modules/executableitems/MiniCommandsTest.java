package net.angw.mmcp.modules.executableitems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.angw.mmcp.modules.executableitems.MiniCommands.Dispatch;
import net.angw.mmcp.modules.executableitems.MiniCommands.Line;
import net.angw.mmcp.modules.executableitems.MiniCommands.ListKind;
import net.angw.mmcp.modules.executableitems.MiniCommands.Registry;
import net.angw.mmcp.modules.executableitems.MiniCommands.Verdict;
import org.junit.jupiter.api.Test;

class MiniCommandsTest {

    static Registry registry() {
        try (InputStream in = MiniCommandsTest.class.getResourceAsStream("/score-commands.txt")) {
            assertNotNull(in, "score-commands.txt fixture");
            return MiniCommands.parseFixture(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static final Registry REG = registry();

    private static Verdict v(ListKind k, String line) {
        return MiniCommands.classify(REG, k, line).verdict();
    }

    @Test
    void allowlistedMiniCommands() {
        for (String ok : List.of("SEND_MESSAGE &aHello %player%", "send_message hi", "PARTICLE particle:FLAME quantity:5 offset:2.0 speed:1.0",
                "DASH pitch:-1 yaw:-1 power:2", "SWING_OFF_HAND", "LAUNCH projectile:ARROW velocity:2", "REGAIN HEALTH 4",
                "DAMAGE 8", "EQUIPMENT_VISUAL_REPLACE 40 EI:azure_sabre 1 20", "ACTIONBAR &eCharged 3",
                "SETITEMNAME slot:-1 name:&eBlade")) {
            assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, ok), ok);
        }
        assertEquals(Verdict.ALLOWED, v(ListKind.ENTITY, "DAMAGE 2"));
        assertEquals(Verdict.ALLOWED, v(ListKind.ENTITY, "HEAL amount:10"));
        // HEAL is an entity command: in a player list SCore would run it on the console.
        assertEquals(Verdict.CONSOLE, v(ListKind.PLAYER, "HEAL amount:10"));
        assertEquals(Verdict.ALLOWED, v(ListKind.TARGET, "DAMAGE 2"));
        assertEquals("REGAIN_HEALTH", MiniCommands.classify(REG, ListKind.PLAYER, "REGAIN HEALTH 4").command());
    }

    /** SCore colours a line before it splits it and reads its command: the line is judged as SCore will read it. */
    @Test
    void judgedAfterSCoresColourPass() {
        // Colours in shown text stay fine.
        for (String ok : List.of("SEND_MESSAGE &aHello", "SEND_MESSAGE <red>Hello</red> %player%", "ACTIONBAR &eCharged 3")) {
            assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, ok), ok);
        }
        // A tag that vanishes must not assemble '+++', '//', a mini-command name or a bigger number.
        for (String bad : List.of("SEND_MESSAGE hi +<reset>++ op Steve", "SEND_MESSAGE hi +<b></b>++ op Steve",
                "SEND_MESSAGE a /<reset>/ b", "DAM<reset>AGE 900", "SEND_MESSAGE NO_COLOR+++ op Steve")) {
            assertEquals(Verdict.BAD_SYNTAX, v(ListKind.PLAYER, bad), bad);
        }
        // Read as written, a number with a tag in it is no number; coloured it is over the cap: refused either way.
        assertEquals(Verdict.DENIED, v(ListKind.PLAYER, "DAMAGE 8<reset>00"));
        // Console and nested command lines may not change at all.
        for (String bad : List.of("execute <reset>run stop", "say &aHi", "s<reset>top", "SUDO s<reset>top", "AROUND 5 true SEND_MESSAGE &cHit")) {
            assertEquals(Verdict.BAD_SYNTAX, v(ListKind.PLAYER, bad), bad);
        }
        assertEquals(Verdict.CONSOLE, v(ListKind.PLAYER, "say hello"));
        // The stand-in removes every tag but the nested separators, unescapes \< and leaves "& " alone.
        assertEquals("a \u00a7b & c <+> d", MiniCommands.emulatedColour("a &b & c <+> <red>d"));
        assertEquals("x <y", MiniCommands.emulatedColour("x \\<y"));
    }

    @Test
    void directivesInStrictFormOnly() {
        for (String ok : List.of("DELAY 2", "DELAYTICK 5", "DELAY_TICK 20", "LOOP START: 25", "LOOP_START 3", "LOOP END", "RANDOM RUN: 1", "RANDOM END")) {
            assertEquals(Verdict.DIRECTIVE, v(ListKind.PLAYER, ok), ok);
        }
        for (String bad : List.of("DELAY %var%", "DELAYTICK", "LOOP START: 1000", "DELAYTICK 999999", "SEND_MESSAGE the LOOP END is near",
                "SEND_MESSAGE RANDOM END", "FOR [a,b] > x", "END_FOR", "NOTHING*2")) {
            assertEquals(Verdict.BAD_SYNTAX, v(ListKind.PLAYER, bad), bad);
        }
    }

    @Test
    void consoleCommandsAndRunners() {
        var give = MiniCommands.classify(REG, ListKind.PLAYER, "give %player% diamond 64");
        assertEquals(Verdict.CONSOLE, give.verdict());
        assertEquals("give", give.command());
        assertEquals(Verdict.CONSOLE, v(ListKind.PLAYER, "execute at %player% run particle minecraft:firework ~ ~ ~"));
        assertEquals(Verdict.CONSOLE, v(ListKind.PLAYER, "playsound minecraft:entity.llama.spit ambient @a %x% %y% %z%"));
        // A player mini-command in a block list is not a block command: SCore would run it on the console.
        assertEquals(Verdict.CONSOLE, v(ListKind.BLOCK, "ACTIONBAR hi 2"));
        var sudo = MiniCommands.classify(REG, ListKind.PLAYER, "SUDO_OP gamemode creative");
        assertEquals(Verdict.RUNNER, sudo.verdict());
        assertEquals("gamemode creative", sudo.nested());
        for (String r : List.of("SUDO spawn", "AROUND 5 true DAMAGE 2", "IF %player_health%<5 SEND_MESSAGE x", "WHILE x", "ALL_PLAYERS SEND_MESSAGE x",
                "MOB_AROUND 3 false DAMAGE 1", "NEAREST 5 SEND_MESSAGE x")) {
            assertEquals(Verdict.RUNNER, v(ListKind.PLAYER, r), r);
        }
    }

    @Test
    void formerCautionGroupAllowedOthersDenied() {
        for (String c : List.of("TELEPORT 0 100 0", "SPAWN_ENTITY ZOMBIE 5", "STRIKELIGHTNING", "ADD_ENCHANTMENT %slot% SHARPNESS 5",
                "SETITEMATTRIBUTE %slot% GENERIC_ATTACK_DAMAGE 5 HAND", "OPEN_ENDERCHEST")) {
            assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, c), c);
        }
        assertEquals(Verdict.ALLOWED, v(ListKind.BLOCK, "MINEINCUBE 1 true true"));
        for (String d : List.of("GIVE_MONEY 1000", "CHAT hello", "STEAL", "FLY_ON", "SET_BLOCK STONE", "MIX_HOTBAR")) {
            assertEquals(Verdict.DENIED, v(ListKind.PLAYER, d), d);
        }
        assertEquals(Verdict.DENIED, v(ListKind.BLOCK, "SETBLOCK STONE"));
    }

    @Test
    void capsAndShownText() {
        assertEquals(Verdict.DENIED, v(ListKind.PLAYER, "DAMAGE 500"));
        assertEquals(Verdict.DENIED, v(ListKind.PLAYER, "DAMAGE %var_power%"));
        assertEquals(Verdict.DENIED, v(ListKind.ENTITY, "HEAL amount:1000"));
        assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, "DAMAGE 40 true"));
        assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, "LAUNCH projectile:FIREBALL velocity:1"));
        assertEquals(Verdict.DENIED, v(ListKind.PLAYER, "SEND_MESSAGE <click:run_command:/op me>free stuff"));
    }

    @Test
    void capsReadNumbersTheWaySCoreDoes() {
        // Double.parseDouble takes all of these; each is far above the cap of 40 (or is not finite).
        for (String over : List.of("DAMAGE 4e2", "DAMAGE 4E2", "DAMAGE +100", "DAMAGE 100d", "DAMAGE 100D", "DAMAGE 100f", "DAMAGE 0x1p9",
                "DAMAGE .5e3", "DAMAGE 1000.", "DAMAGE -4e2", "DAMAGE 40.0000001", "DAMAGE amount:4e2", "DAMAGE amount:+100",
                "DAMAGE amount:100d", "DAMAGE amount:0x1p9", "DAMAGE NaN", "DAMAGE Infinity", "DAMAGE -Infinity", "DAMAGE +Infinity",
                "DAMAGE amount:NaN", "DAMAGE amount:Infinity", "DAMAGE 5 true 4e2", "DAMAGE_NO_KNOCKBACK 4e2", "REGAIN HEALTH 4e2",
                "REGAIN_HEALTH +100", "REGAIN_FOOD 1e3", "REGAIN SATURATION 100d", "BURN 1e3")) {
            assertEquals(Verdict.DENIED, v(ListKind.PLAYER, over), over);
        }
        assertEquals(Verdict.DENIED, v(ListKind.ENTITY, "HEAL amount:4e2"));
        assertEquals(Verdict.DENIED, v(ListKind.ENTITY, "DAMAGE 0x1p9"));
        // SCore removes every "amount:" from the argument before it parses: these are 1000 and Infinity to it.
        for (String rebuilt : List.of("DAMAGE amount:amount:1000", "DAMAGE amount:1amount:000", "DAMAGE amount:Infamount:inity",
                "DAMAGE amount:4amount:e2")) {
            assertEquals(Verdict.DENIED, v(ListKind.PLAYER, rebuilt), rebuilt);
        }
        // Digits that are no number: refused rather than guessed at.
        assertEquals(Verdict.DENIED, v(ListKind.PLAYER, "DAMAGE 5 x9"));
        // The same forms inside the cap stay allowed, and so do words.
        for (String ok : List.of("DAMAGE 4e1", "DAMAGE +40", "DAMAGE 40d", "DAMAGE 0x1p2", "DAMAGE 40.0", "DAMAGE -5", "DAMAGE amount:4e1",
                "DAMAGE amount:5 ifStr:true ifAttr:false type:minecraft:magic", "REGAIN HEALTH 4", "REGAIN_FOOD 20", "BURN 30")) {
            assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, ok), ok);
        }
        assertEquals(400.0, MiniCommands.scoreNumber("4e2"));
        assertEquals(512.0, MiniCommands.scoreNumber("0x1p9"));
        assertEquals(100.0, MiniCommands.scoreNumber("100d"));
        assertNull(MiniCommands.scoreNumber("1_000"));
        assertNull(MiniCommands.scoreNumber("magic"));
    }

    @Test
    void capAppliesUnderEveryNameOfTheCommand() {
        // An alias that CAPS does not list: the cap of the command's other name still applies.
        Registry reg = MiniCommands.parseFixture(List.of("player\tDAMAGE|HURT", "player\tREGAIN_HEALTH|REGAIN HEALTH|MEND"));
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "HURT 500").verdict());
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "HURT 4e2").verdict());
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "HURT %var%").verdict());
        assertEquals(Verdict.ALLOWED, MiniCommands.classify(reg, ListKind.PLAYER, "HURT 5").verdict());
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "MEND 41").verdict());
        assertEquals(Verdict.ALLOWED, MiniCommands.classify(reg, ListKind.PLAYER, "MEND 40").verdict());
        assertEquals(40.0, MiniCommands.capFor(MiniCommands.CAPS, reg.of(ListKind.PLAYER).getFirst()));
    }

    private static List<Dispatch> dispatched(ListKind k, String line) {
        Line l = MiniCommands.classify(REG, k, line);
        assertEquals(Verdict.DENIED, l.verdict(), line);
        assertFalse(l.writable(), line);
        return l.dispatches();
    }

    private static List<String> commands(List<Dispatch> dispatches) {
        return dispatches.stream().map(Dispatch::line).toList();
    }

    @Test
    void chatThatStartsWithSlashIsACommandThePlayerRuns() {
        assertTrue(dispatched(ListKind.PLAYER, "CHAT hello").isEmpty());
        assertTrue(dispatched(ListKind.PLAYER, "CHAT text:hello_world").isEmpty());
        // A '/' after visible text is only chat.
        assertTrue(dispatched(ListKind.PLAYER, "CHAT look at /spawn").isEmpty());

        assertEquals(List.of(new Dispatch("spawn", false, null)), dispatched(ListKind.PLAYER, "CHAT /spawn"));
        assertEquals(List.of("spawn"), commands(dispatched(ListKind.PLAYER, "CHAT text:/spawn")));
        assertEquals(List.of("spawn"), commands(dispatched(ListKind.TARGET, "chat   /spawn")));
        // This SCore joins the first argument and the next without a space; both readings are reported.
        assertEquals(List.of("warphome", "warp home"), commands(dispatched(ListKind.PLAYER, "CHAT /warp home")));
        assertTrue(commands(dispatched(ListKind.PLAYER, "CHAT /warp  home")).contains("warp home"));
        // SCore's colour pass removes NO_COLOR anywhere and may drop tags and codes in front of the '/'.
        assertTrue(commands(dispatched(ListKind.PLAYER, "CHAT NO_COLOR/spawn")).contains("spawn"));
        assertTrue(commands(dispatched(ListKind.PLAYER, "CHAT /spNO_COLORawn")).contains("spawn"));
        assertTrue(commands(dispatched(ListKind.PLAYER, "CHAT <reset>/spawn")).contains("spawn"));
        assertTrue(commands(dispatched(ListKind.PLAYER, "CHAT /sp<reset>awn")).contains("spawn"));
        assertTrue(commands(dispatched(ListKind.PLAYER, "CHAT &c/spawn")).contains("spawn"));
        for (Dispatch d : dispatched(ListKind.PLAYER, "CHAT /warp home")) {
            assertFalse(d.asServer());
            assertNull(d.problem());
        }
        // A placeholder where the '/' or the command name would be cannot be checked.
        for (String unknown : List.of("CHAT %said% now", "CHAT text:%said%", "CHAT /%cmd% now", "CHAT /")) {
            List<Dispatch> d = dispatched(ListKind.PLAYER, unknown);
            assertFalse(d.isEmpty(), unknown);
            assertTrue(d.stream().anyMatch(x -> x.problem() != null), unknown);
        }
        assertEquals("/warphome", MiniCommands.chatText(" /warp home"));
        assertEquals("/warp home", MiniCommands.chatText(" /warp  home"));
        assertEquals("/warphome", MiniCommands.chatText(" home text:/warp "));
    }

    @Test
    void blockSettersRunSetblockOnTheConsole() {
        List<Dispatch> setblock = List.of(new Dispatch(MiniCommands.SETBLOCK_LINE, true, null));
        for (String line : List.of("SET_BLOCK STONE", "SETBLOCK %blockface% STONE", "SET_BLOCK_POS x:0 y:64 z:0 material:STONE",
                "SETBLOCKPOS 0 64 0 STONE", "REPLACE_BLOCK material:STONE", "REPLACEBLOCK chest[facing=north]")) {
            assertEquals(setblock, dispatched(ListKind.PLAYER, line), line);
        }
        for (String line : List.of("SETBLOCK STONE", "SETBLOCKPOS 0 64 0 STONE", "SETTEMPBLOCK STONE 20")) {
            assertEquals(setblock, dispatched(ListKind.BLOCK, line), line);
        }
        assertTrue(MiniCommands.SETBLOCK_LINE.startsWith("execute ") && MiniCommands.SETBLOCK_LINE.contains(" run setblock "));
    }

    @Test
    void dispatchersAreNeverOnTheWriteAllowlist() {
        assertTrue(Collections.disjoint(MiniCommands.ALLOWED, MiniCommands.CHAT));
        assertTrue(Collections.disjoint(MiniCommands.ALLOWED, MiniCommands.SETBLOCK_DISPATCHERS));
        for (String line : List.of("CHAT hello", "CHAT /spawn", "SET_BLOCK STONE", "REPLACE_BLOCK STONE", "SET_BLOCK_POS 0 64 0 STONE")) {
            assertFalse(MiniCommands.writeProblems(MiniCommands.Policy.DEFAULTS, MiniCommands.classifyAll(REG, ListKind.PLAYER, List.of(line))).isEmpty(), line);
        }
        assertFalse(MiniCommands.writeProblems(MiniCommands.Policy.DEFAULTS, MiniCommands.classifyAll(REG, ListKind.BLOCK, List.of("SETTEMPBLOCK STONE 20"))).isEmpty());
    }

    @Test
    void nestedLinesAreMatchedByNameAlone() {
        assertEquals(List.of("spawn"), commands(MiniCommands.nestedDispatches("CHAT /spawn")));
        assertEquals(List.of("spawn"), commands(MiniCommands.nestedDispatches("chat text:/spawn")));
        assertEquals(List.of(MiniCommands.SETBLOCK_LINE), commands(MiniCommands.nestedDispatches("SETBLOCKPOS 0 64 0 STONE")));
        assertTrue(MiniCommands.nestedDispatches("SEND_MESSAGE /spawn").isEmpty());
        assertTrue(MiniCommands.nestedDispatches("CHATTER /spawn").isEmpty());
        assertTrue(MiniCommands.nestedDispatches("CHAT hello").isEmpty());
    }

    @Test
    void actionbarOnAndOffAreRefusedInEveryList() {
        for (ListKind k : ListKind.values()) {
            for (String line : List.of("ACTIONBAR ON", "actionbar on", "  ACTIONBAR ON  ", "ACTIONBAR OFF", "Actionbar Off")) {
                Line l = MiniCommands.classify(REG, k, line);
                assertEquals(Verdict.BAD_SYNTAX, l.verdict(), k + " " + line);
                assertTrue(l.reason().contains("ACTIONBAR O"), l.reason());
                assertFalse(l.writable());
            }
        }
        // An ordinary action bar line is still fine, also one whose text starts with the word.
        assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, "ACTIONBAR &eCharged 3"));
        assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, "ACTIONBAR ON FIRE 3"));
        // An existing list with it is a problem with a reason, not a failure to read the list.
        List<MiniCommands.Problem> problems = MiniCommands.problems(MiniCommands.Policy.DEFAULTS, MiniCommands.classifyAll(REG, ListKind.PLAYER,
                List.of("ACTIONBAR ON", "DELAY 2", "ACTIONBAR OFF")));
        assertEquals(2, problems.size());
        assertEquals(1, problems.getFirst().line());
        assertEquals("ACTIONBAR ON", problems.getFirst().text());
    }

    @Test
    void noColorIsRefusedWhereALineIsCheckedAsACommand() {
        // SCore deletes NO_COLOR from a console line before it runs: "sNO_COLORay x" would run "say x".
        for (String line : List.of("sNO_COLORay hi", "say NO_COLOR hi", "execute as @a rNO_COLORun say hi", "NO_COLORsay hi")) {
            Line l = MiniCommands.classify(REG, ListKind.PLAYER, line);
            assertEquals(Verdict.BAD_SYNTAX, l.verdict(), line);
            assertTrue(l.reason().contains("NO_COLOR"), l.reason());
        }
        for (String line : List.of("AROUND 5 true sNO_COLORay hi", "SUDO sNO_COLORay hi", "SUDO_OP say NO_COLOR", "IF %a%>1 SEND_MESSAGE NO_COLOR x")) {
            assertEquals(Verdict.BAD_SYNTAX, v(ListKind.PLAYER, line), line);
        }
        assertEquals(Verdict.BAD_SYNTAX, v(ListKind.BLOCK, "ACTIONBAR NO_COLOR hi"), "a player mini-command in a block list is a console line");
        // In a mini-command's own text it is only SCore's "no colours" marker: the command is matched before it is removed.
        assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, "SEND_MESSAGE NO_COLOR &plain text"));
        assertEquals(Verdict.CONSOLE, v(ListKind.PLAYER, "say no_color hi"), "only the exact word is removed");
    }

    @Test
    void nestedStartsCoverEveryPlaceSCoreSplits() {
        assertEquals(List.of("5 true SEND_MESSAGE hi", "true SEND_MESSAGE hi", "SEND_MESSAGE hi", "hi"),
                MiniCommands.nestedStarts("AROUND 5 true SEND_MESSAGE hi"));
        assertTrue(MiniCommands.nestedStarts("AROUND").isEmpty());
        // <+> without spaces around it.
        assertTrue(MiniCommands.nestedStarts("AROUND 5 SEND_MESSAGE hi<+>say x").contains("say x"));
        // The separator of deeper nesting, glued to the words around it.
        List<String> stepped = MiniCommands.nestedStarts("AROUND 5 AROUND 3 SEND_MESSAGE a<+::step1>say x <+> DAMAGE 1");
        assertTrue(stepped.contains("say x"), stepped.toString());
        assertTrue(stepped.contains("DAMAGE 1"), stepped.toString());
        assertTrue(MiniCommands.nestedStarts("AROUND 5 SEND_MESSAGE a<+::step12>say x").contains("say x"));
        // CONDITIONS(...) followed by the command with no space: SCore runs what stands after the ')'.
        List<String> glued = MiniCommands.nestedStarts("AROUND 5 true CONDITIONS(%player_health%>5)say x <+> DAMAGE 1");
        assertTrue(glued.contains("say x"), glued.toString());
        assertTrue(glued.contains("DAMAGE 1"), glued.toString());
        assertTrue(MiniCommands.nestedStarts("MOB_AROUND 3 x CONDITIONS(a=b&&c=d)say y").contains("say y"));
        assertTrue(MiniCommands.nestedStarts("AROUND 5 CONDITIONS(a=(b))say z").contains("say z"));
        // Without CONDITIONS( a ')' is ordinary text: no extra starts.
        assertFalse(MiniCommands.nestedStarts("AROUND 5 SEND_MESSAGE (hi)there").contains("there"));
    }

    @Test
    void reasonsNeverRepeatTheLine() {
        // What MMCP says about a line must not carry the line's own words (they are returned separately, as untrusted text).
        for (String line : List.of("DAMAGE 4e2xyzzy", "DAMAGE xyzzy9", "DAMAGE amount:xyzzy:5000", "xyzzy arg", "GIVE_MONEY xyzzy",
                "SEND_MESSAGE xyzzy +++ a", "SEND_MESSAGE <click:run_command:/xyzzy>", "AROUND 5 xyzzy")) {
            Line l = MiniCommands.classify(REG, ListKind.PLAYER, line);
            assertFalse(l.writable(), line);
            assertFalse(l.reason().toLowerCase(Locale.ROOT).contains("xyzzy"), l.reason());
        }
    }

    @Test
    void syntaxSCoreWouldRewrite() {
        for (String bad : List.of("SEND_MESSAGE a +++ give %player% diamond", "SEND_MESSAGE a // b", "/SEND_MESSAGE x", "%cmd% arg",
                "score run-x", "SEND_MESSAGE <+> x", "")) {
            assertEquals(Verdict.BAD_SYNTAX, v(ListKind.PLAYER, bad), bad);
        }
        assertEquals(Verdict.ALLOWED, v(ListKind.PLAYER, "SEND_MESSAGE see https://example.org"));
        // "TELEPORT %x%" could become "TELEPORT POSITION ..." once filled: refused even though TELEPORT itself is allowed.
        assertEquals(Verdict.BAD_SYNTAX, v(ListKind.ENTITY, "TELEPORT %where%"));
    }

    @Test
    void writeProblemsChecksBlocks() {
        var ok = MiniCommands.classifyAll(REG, ListKind.PLAYER, List.of("LOOP START: 3", "PARTICLE particle:FLAME", "DELAYTICK 2", "LOOP END"));
        assertTrue(MiniCommands.writeProblems(MiniCommands.Policy.DEFAULTS, ok).isEmpty());
        var open = MiniCommands.classifyAll(REG, ListKind.PLAYER, List.of("LOOP START: 3", "PARTICLE particle:FLAME"));
        assertFalse(MiniCommands.writeProblems(MiniCommands.Policy.DEFAULTS, open).isEmpty());
        var nested = MiniCommands.classifyAll(REG, ListKind.PLAYER, List.of("LOOP START: 3", "LOOP START: 2", "LOOP END", "LOOP END"));
        assertFalse(MiniCommands.writeProblems(MiniCommands.Policy.DEFAULTS, nested).isEmpty());
        var console = MiniCommands.classifyAll(REG, ListKind.PLAYER, List.of("SEND_MESSAGE hi", "give %player% diamond"));
        assertEquals(1, MiniCommands.writeProblems(MiniCommands.Policy.DEFAULTS, console).size());
    }

    @Test
    void everyListedNameExistsInScore() {
        // Catches typos in the allowlist: each name must be a real SCore name in some list (or ours only on purpose).
        java.util.Set<String> known = new java.util.HashSet<>();
        for (ListKind k : ListKind.values()) for (var c : REG.of(k)) for (String n : c.names()) known.add(n.toUpperCase(java.util.Locale.ROOT));
        for (String n : MiniCommands.ALLOWED) assertTrue(known.contains(n), "allowlisted name not in SCore: " + n);
    }
}
