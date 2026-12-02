package net.angw.mmcp.modules.denizen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScriptFilesTest {

    @Test
    void normalizeAcceptsSimplePaths() {
        assertEquals("greeter.dsc", ScriptFiles.normalize("greeter.dsc"));
        assertEquals("shop/greeter.dsc", ScriptFiles.normalize("shop/greeter.dsc"));
        assertEquals("shop/greeter.dsc", ScriptFiles.normalize("mmcp/shop/greeter.dsc"));
        assertEquals("a/b/c/d.dsc", ScriptFiles.normalize("a\\b\\c\\d.dsc"));
    }

    @Test
    void normalizeRefusesEscapesAndOddNames() {
        for (String bad : List.of("../x.dsc", "a/../../x.dsc", "/etc/x.dsc", "x.yml", "x.dsc/", "a//b.dsc", "C:/x.dsc",
                "a b.dsc", "a/b/c/d/e.dsc", ".hidden.dsc", "x.dsc.bak", "", "  ")) {
            ToolError e = assertThrows(ToolError.class, () -> ScriptFiles.normalize(bad), bad);
            assertEquals(ErrorCode.INVALID_ARGUMENT, e.code(), bad);
        }
    }

    @Test
    void resolveStaysInsideAndRefusesLinks(@TempDir Path tmp) throws IOException {
        Path root = Files.createDirectories(tmp.resolve("scripts/mmcp"));
        assertEquals(root.resolve("shop/a.dsc"), ScriptFiles.resolve(root, "shop/a.dsc"));

        Path outside = Files.createDirectories(tmp.resolve("outside"));
        Files.createSymbolicLink(root.resolve("link"), outside);
        ToolError e = assertThrows(ToolError.class, () -> ScriptFiles.resolve(root, "link/a.dsc"));
        assertEquals(ErrorCode.FORBIDDEN, e.code());

        Files.writeString(outside.resolve("t.dsc"), "x");
        Files.createSymbolicLink(root.resolve("f.dsc"), outside.resolve("t.dsc"));
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(ToolError.class, () -> ScriptFiles.resolve(root, "f.dsc")).code());

        Path linkedRoot = tmp.resolve("scripts/linked");
        Files.createSymbolicLink(linkedRoot, outside);
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(ToolError.class, () -> ScriptFiles.resolve(linkedRoot, "a.dsc")).code());
    }

    @Test
    void listSkipsLinksAndOtherFiles(@TempDir Path tmp) throws IOException {
        Path root = Files.createDirectories(tmp.resolve("mmcp"));
        Files.writeString(root.resolve("a.dsc"), "x");
        Files.createDirectories(root.resolve("s"));
        Files.writeString(root.resolve("s/b.dsc"), "x");
        Files.writeString(root.resolve("notes.txt"), "x");
        Files.createSymbolicLink(root.resolve("l.dsc"), root.resolve("a.dsc"));
        assertEquals(List.of("a.dsc", "s/b.dsc"), ScriptFiles.list(root));
        assertTrue(ScriptFiles.list(tmp.resolve("missing")).isEmpty());
    }

    @Test
    void debugTextIsCleaned() {
        assertEquals("ERROR in script 'x' unknown command NARRATT",
                DebugText.clean("§cERROR§f in script 'x'\n<FORCE_ALIGN>unknown command §eNARRATT"));
        assertTrue(DebugText.decorative(DebugText.clean("§d+----------------+")));
        assertFalse(DebugText.decorative("Executing: narrate"));
        assertTrue(DebugText.isError("ERROR in script"));
        DebugText.Sink sink = new DebugText.Sink();
        for (int i = 0; i < DebugText.MAX_LINES + 5; i++) sink.accept("line " + i);
        assertEquals(DebugText.MAX_LINES, sink.lines().size());
        assertEquals(5, sink.dropped());
    }
}
