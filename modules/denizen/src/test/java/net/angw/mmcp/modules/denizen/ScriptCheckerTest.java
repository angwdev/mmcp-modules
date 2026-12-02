package net.angw.mmcp.modules.denizen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.angw.mmcp.modules.denizen.check.Finding;
import net.angw.mmcp.modules.denizen.check.ScriptChecker;
import net.angw.mmcp.modules.denizen.meta.Meta;
import net.angw.mmcp.modules.denizen.meta.MetaEntry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The checker against the real, full meta built from the pinned Denizen sources (the build passes its path). */
class ScriptCheckerTest {
    private static Meta meta;

    @BeforeAll
    static void load() throws IOException {
        String path = System.getProperty("mmcp.denizen.meta");
        assumeTrue(path != null && Files.isRegularFile(Path.of(path)), "meta.json.gz not built");
        try (InputStream in = Files.newInputStream(Path.of(path))) {
            meta = Meta.load(in);
        }
    }

    private static ScriptChecker.Result check(String script) {
        return new ScriptChecker(meta, Set.of("some_other_task")).check(script);
    }

    private static Set<String> codes(ScriptChecker.Result r) {
        return r.findings().stream().map(Finding::code).collect(Collectors.toSet());
    }

    private static final String GOOD = """
            mmcp_greeter_task:
                type: task
                definitions: target|count
                script:
                # a comment
                - narrate "Hello <[target].name>!" targets:<[target]>
                - define total <[count].add[1]>
                - if <[total]> > 3:
                    - narrate "Many: <[total]>"
                - else:
                    - foreach <server.online_players> as:p:
                        - narrate "Hi <[p].name> (<[loop_index]>)" targets:<[p]>
                - run some_other_task def.x:1
                - flag server mmcp_count:++

            mmcp_greeter_world:
                type: world
                events:
                    on player breaks block with:diamond_pickaxe:
                    - narrate "You broke <context.material.name>"
                    after player joins:
                    - wait 1s
                    - run mmcp_greeter_task def.target:<player> def.count:1

            mmcp_greeter_item:
                type: item
                material: diamond_sword
                display name: <gold>Greeter
                mechanisms:
                    unbreakable: true
                lore:
                - <gray>Says hello
            """;

    @Test
    void goodScriptHasNoErrorsOrWarnings() {
        ScriptChecker.Result r = check(GOOD);
        List<Finding> serious = r.findings().stream().filter(f -> !f.severity().equals(Finding.MINOR)).toList();
        assertTrue(serious.isEmpty(), "unexpected: " + serious);
        assertEquals(List.of("mmcp_greeter_task", "mmcp_greeter_world", "mmcp_greeter_item"), r.scripts());
        assertTrue(r.ok());
    }

    @Test
    void badScriptIsCaughtLineByLine() {
        String bad = """
                bad_script_task:
                    type: tsak
                bad_world_script:
                    type: world
                    events:
                        on player braeks block:
                        - narratt "x"
                        on player breaks block nonsense_switch:yes:
                        - narrate
                        - narrate "a" "b" "c" "d" "e" "f" "g"
                        - narrate "<player.nonexistent_tag_xyz>"
                        - narrate "<[undefined_def]>"
                        - if <player.is_op>:
                        - adjust <player> not_a_mechanism:1
                        - /say hi
                	- narrate tabbed
                """;
        ScriptChecker.Result r = check(bad);
        Set<String> c = codes(r);
        for (String want : List.of("wrong_type", "event_missing", "unknown_command", "unknown_switch", "too_few_args", "too_many_args",
                "bad_tag_part", "def_of_nothing", "empty_command_section", "unknown_mechanism", "slash_command", "raw_tab_symbol")) {
            assertTrue(c.contains(want), "missing " + want + " in " + r.findings());
        }
        assertFalse(r.ok());
        Finding narratt = r.findings().stream().filter(f -> f.code().equals("unknown_command")).findFirst().orElseThrow();
        assertEquals(7, narratt.line());
    }

    @Test
    void structureMistakes() {
        String s = """
                struct_task_one:
                    type: task
                    script:
                    - narrate hi
                      - narrate indented
                    script:
                    - narrate dup
                struct_empty:
                    type: task
                    script:
                """;
        Set<String> c = codes(check(s));
        assertTrue(c.contains("growing_spaces_in_script"), c.toString());
        assertTrue(c.contains("duplicate_key"), c.toString());
        assertTrue(c.contains("empty_section"), c.toString());
    }

    @Test
    void duplicateOfLoadedScriptIsAnError() {
        ScriptChecker.Result r = check("""
                some_other_task:
                    type: task
                    script:
                    - narrate hi
                """);
        assertTrue(codes(r).contains("duplicate_script_name"));
    }

    @Test
    void deeplyNestedTagsAreNotFollowedForEver() {
        // 20000 levels: without a limit this recursed twice per level and overflowed the stack.
        String deep = "<a[".repeat(20_000) + "x" + "]>".repeat(20_000);
        ScriptChecker.Result r = check("""
                deep_tags_task:
                    type: task
                    script:
                    - narrate %s
                    - narrate "<player.flag[<player.flag[<player.flag[<player.name>]>]>]>"
                """.formatted(deep));
        List<Finding> tooDeep = r.findings().stream().filter(f -> f.code().equals("tag_too_deep")).toList();
        assertEquals(1, tooDeep.size(), tooDeep.toString());
        assertEquals(4, tooDeep.getFirst().line());
        assertEquals(Finding.WARNING, tooDeep.getFirst().severity());
        assertTrue(r.findings().stream().noneMatch(f -> f.line() == 5 && !f.severity().equals(Finding.MINOR)), r.findings().toString());
    }

    @Test
    void longListOfFindingsKeepsTheMostSevere() {
        StringBuilder b = new StringBuilder("many_findings_task:\n    type: task\n    script:\n");
        for (int i = 0; i < 300; i++) b.append("    - narrate \u00A7chello\n"); // a minor finding each
        for (int i = 0; i < 5; i++) b.append("    - narratt x\n"); // errors, after every minor one
        ScriptChecker.Result r = check(b.toString());
        assertEquals(5, r.errors());
        assertTrue(r.minor() >= 300, "minor: " + r.minor());
        assertEquals(200, r.findings().size());
        assertEquals(r.errors() + r.warnings() + r.minor() - 200, r.truncated());
        assertEquals(5, r.findings().stream().filter(f -> f.severity().equals(Finding.ERROR)).count(), "errors must survive the cut");
        List<Integer> lines = r.findings().stream().map(Finding::line).toList();
        assertEquals(lines.stream().sorted().toList(), lines, "still listed by line");
        assertEquals(0, check(GOOD).truncated());
    }

    @Test
    void limitsComeFromTheCaller() {
        StringBuilder b = new StringBuilder("many_findings_task:\n    type: task\n    script:\n");
        for (int i = 0; i < 30; i++) b.append("    - narrate \u00A7chello\n");
        b.append("    - narratt x\n");
        b.append("    - narrate \"<player.flag[<player.flag[<player.flag[<player.name>]>]>]>\"\n");
        ScriptChecker c = new ScriptChecker(meta, Set.of(), Set.of(), Set.of(), new ScriptChecker.Limits(10, 2));
        ScriptChecker.Result r = c.check(b.toString());
        assertEquals(10, r.findings().size());
        assertEquals(r.errors() + r.warnings() + r.minor() - 10, r.truncated());
        assertTrue(r.findings().stream().anyMatch(f -> f.severity().equals(Finding.ERROR)), "the error survives the cut");
        assertTrue(r.findings().stream().anyMatch(f -> f.code().equals("tag_too_deep")), r.findings().toString());
        assertThrows(IllegalArgumentException.class, () -> new ScriptChecker.Limits(0, 32));
    }

    @Test
    void onlyPartsThatAreAlwaysDeprecatedAreFlagged() {
        // ElementTag.type and others are deprecated, but .type, .uuid, .time and .color are live tags of other objects.
        for (String live : List.of("type", "uuid", "time", "color", "duration", "script", "find", "random")) {
            assertNull(meta.tagDeprecation(live), live);
        }
        assertNotNull(meta.tagDeprecation("as_player"));
        assertNotNull(meta.tagDeprecation("scriptname"));
        ScriptChecker.Result r = check("""
                deprecation_task:
                    type: task
                    script:
                    - narrate "<player.uuid> <player.location.material.name> <player.item_in_hand.script.name||none>"
                    - narrate <element[Steve].as_player>
                """);
        List<Finding> dep = r.findings().stream().filter(f -> f.code().equals("deprecated_tag_part")).toList();
        assertEquals(1, dep.size(), dep.toString());
        assertEquals(5, dep.getFirst().line());
    }

    @Test
    void metaLookups() {
        MetaEntry narrate = meta.command("narrate");
        assertNotNull(narrate);
        List<Meta.Step> steps = meta.trace("<player.inventory.size>");
        assertEquals(3, steps.size(), steps.toString());
        assertEquals("PlayerTag", steps.getFirst().type());
        assertNotNull(steps.get(1).tag());
        assertEquals("InventoryTag", steps.get(1).type());
        assertNotNull(steps.get(2).tag());
        List<Meta.Step> bad = meta.trace("<player.nonexistent_tag_xyz>");
        assertEquals(null, bad.getLast().tag());
        assertFalse(meta.matchEvent("on player breaks block").isEmpty());
        assertEquals("player breaks block", meta.matchEvent("on player breaks stone").getFirst().event().name);
        assertFalse(meta.mechanisms("player.health").isEmpty());
        assertNotNull(meta.objectType("p"));
        assertNotNull(meta.objectType("player"));
        assertFalse(meta.search("narrate", null, 5).isEmpty());
        assertEquals("narrate", meta.search("narrate", MetaEntry.COMMAND, 5).getFirst().entry().cleanName());
    }

    /**
     * The Beginner's Guide's good sample scripts (green blocks) must not produce errors: a false positive makes the
     * write tool refuse a good script. Red blocks show mistakes on purpose; blue ones hold "(fill this in)" text;
     * the dDiscordBot chapter needs an addon the pack does not cover.
     */
    @Test
    void guideSamplesHaveNoErrors() throws IOException {
        Path guide = Path.of(System.getProperty("mmcp.denizen.meta")).getParent().getParent().getParent().getParent().getParent()
                .resolve("denizen-src/guide/source/guides");
        assumeTrue(Files.isDirectory(guide), "guide sources not unpacked");
        Pattern block = Pattern.compile("```dscript_green\\n(.*?)```", Pattern.DOTALL);
        List<String> problems = new ArrayList<>();
        int scripts = 0;
        try (Stream<Path> files = Files.walk(guide)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".md") && !p.endsWith("ddiscordbot.md")).toList()) {
                Matcher m = block.matcher(Files.readString(f));
                while (m.find()) {
                    String code = m.group(1);
                    // only whole containers: a first line "name:" at column 1 followed by "    type:"
                    if (!code.matches("(?s)^[A-Za-z0-9_]+:\\s*\\n\\s+type:.*")) continue;
                    scripts++;
                    for (Finding fi : new ScriptChecker(meta, null).check(code).findings()) {
                        if (fi.severity().equals(Finding.ERROR)) problems.add(guide.relativize(f) + ": " + fi);
                    }
                }
            }
        }
        assertTrue(scripts > 15, "only " + scripts + " sample scripts found");
        assertTrue(problems.isEmpty(), problems.size() + " errors in " + scripts + " guide samples:\n" + String.join("\n", problems));
    }
}
