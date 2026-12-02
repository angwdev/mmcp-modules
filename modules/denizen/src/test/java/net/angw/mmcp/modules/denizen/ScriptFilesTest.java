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
                DebugText.clean("§cERROR§f in script 'x'\n<FORCE_ALIGN>unknown command §eNARRATT", DebugText.DEFAULT_MAX_LINE));
        assertTrue(DebugText.decorative(DebugText.clean("§d+----------------+", DebugText.DEFAULT_MAX_LINE)));
        assertFalse(DebugText.decorative("Executing: narrate"));
        assertTrue(DebugText.isError("ERROR in script"));
        DebugText.Sink sink = new DebugText.Sink(DebugText.DEFAULT_MAX_LINES, DebugText.DEFAULT_MAX_LINE);
        for (int i = 0; i < DebugText.DEFAULT_MAX_LINES + 5; i++) sink.accept("line " + i);
        assertEquals(DebugText.DEFAULT_MAX_LINES, sink.lines().size());
        assertEquals(5, sink.dropped());
    }

    @Test
    void debugSinkTakesItsLimits() {
        DebugText.Sink sink = new DebugText.Sink(3, 5);
        for (int i = 0; i < 4; i++) sink.accept("line number " + i);
        assertEquals(List.of("line …", "line …", "line …"), sink.lines());
        assertEquals(1, sink.dropped());
        assertEquals("abc", DebugText.clean("abc", 3));
        assertEquals("abc…", DebugText.clean("abcd", 3));
    }

    @Test
    void sizeChecksAndMessages() {
        ScriptFiles.checkSize("x".repeat(1024), 1024);
        ToolError e = assertThrows(ToolError.class, () -> ScriptFiles.checkSize("x".repeat(1025), 1024));
        assertEquals(ErrorCode.INVALID_ARGUMENT, e.code());
        assertTrue(e.getMessage().contains("1 KB"), e.getMessage());
        assertThrows(ToolError.class, () -> ScriptFiles.checkSize("é".repeat(600), 1024)); // 1200 bytes in UTF-8
        assertEquals("256 KB", ScriptFiles.size(ScriptFiles.DEFAULT_MAX_BYTES));
        assertEquals("1.5 MB", ScriptFiles.size(1536 * 1024));
        assertEquals("900 bytes", ScriptFiles.size(900));
    }
}
