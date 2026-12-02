package net.angw.mmcp.modules.executableitems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import net.angw.mmcp.modules.executableitems.MiniCommands.Line;
import net.angw.mmcp.modules.executableitems.MiniCommands.ListKind;
import net.angw.mmcp.modules.executableitems.MiniCommands.Verdict;
import org.junit.jupiter.api.Test;

/**
 * Real item files: the fixtures in src/test/resources/items, plus every *.yml under {@code -Dmmcp.ei.corpus} (or the
 * MMCP_EI_CORPUS environment variable) when given, e.g. a copy of a server's plugins/ExecutableItems/items. Each file
 * parses, survives a write and read back unchanged, edits keep every key, and every command line gets a verdict.
 */
class EiCorpusTest {
    private static final MiniCommands.Registry REG = MiniCommandsTest.registry();

    private static List<Path> files() throws IOException, URISyntaxException {
        List<Path> out = new ArrayList<>();
        Path fixtures = Path.of(EiCorpusTest.class.getResource("/items").toURI());
        String extra = System.getProperty("mmcp.ei.corpus");
        for (Path root : extra == null ? List.of(fixtures) : List.of(fixtures, Path.of(extra))) {
            try (Stream<Path> s = Files.walk(root)) {
                s.filter(p -> p.toString().endsWith(".yml")).sorted().forEach(out::add);
            }
        }
        return out;
    }

    @Test
    void everyItemParsesRoundTripsAndClassifies() throws Exception {
        Map<Verdict, Integer> verdicts = new TreeMap<>();
        Map<String, Integer> consoleRoots = new TreeMap<>();
        Map<String, Integer> notWritable = new TreeMap<>();
        int items = 0;
        int activators = 0;
        int editable = 0;
        for (Path p : files()) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Map<String, Object> y = EiYaml.parse(text, p.toString());
            items++;
            // Write and read back: the same tree.
            assertEquals(y, EiYaml.parse(EiYaml.dump(y), "dump of " + p), p.toString());
            // An edit of a modelled field keeps everything else.
            Map<String, Object> copy = ItemModel.deepCopy(y);
            if (y.get("name") != null) {
                ItemModel.apply(copy, ModelTest.args("glow", !Boolean.TRUE.equals(y.get("glow"))), ItemModel.Names.ANY, ItemModel.Limits.DEFAULTS);
                copy.put("glow", y.get("glow"));
                if (y.get("glow") == null) copy.remove("glow");
                assertEquals(y, copy, "edit kept other keys: " + p);
            }
            ItemModel.view(y);
            for (Map.Entry<String, Object> a : ItemModel.map(y.get("activators")).entrySet()) {
                Map<String, Object> act = ItemModel.map(a.getValue());
                activators++;
                ActivatorModel.view(REG, a.getKey(), act);
                if (ActivatorModel.readOnlyReasons(REG, act).isEmpty()) editable++;
                for (Map.Entry<ListKind, List<Line>> e : ActivatorModel.lists(REG, act).entrySet()) {
                    for (Line l : e.getValue()) {
                        verdicts.merge(l.verdict(), 1, Integer::sum);
                        if (l.verdict() == Verdict.CONSOLE) consoleRoots.merge(l.command(), 1, Integer::sum);
                        if (!l.writable() && l.verdict() != Verdict.CONSOLE) {
                            notWritable.merge(l.verdict() + " " + (l.command() == null ? l.reason() : l.command()), 1, Integer::sum);
                        }
                    }
                }
            }
        }
        System.out.println("[ei corpus] items=" + items + " activators=" + activators + " write-editable=" + editable + " verdicts=" + verdicts);
        System.out.println("[ei corpus] console roots=" + consoleRoots);
        System.out.println("[ei corpus] other non-writable=" + notWritable);
        assertTrue(items >= 7);
        assertTrue(editable > 0, "some activators are editable at WRITE");
    }
}
