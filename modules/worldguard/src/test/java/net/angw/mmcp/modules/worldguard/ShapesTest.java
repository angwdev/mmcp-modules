package net.angw.mmcp.modules.worldguard;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import org.junit.jupiter.api.Test;

class ShapesTest {
    @Test
    void fullHeightIgnoresGivenYs() {
        assertArrayEquals(new int[] {-64, 319}, Shapes.yRange(10, 20, true, 0, 0, -64, 319));
    }

    @Test
    void defaultsSwappedAndClamped() {
        assertArrayEquals(new int[] {60, 80}, Shapes.yRange(null, null, false, 60, 80, -64, 319));
        assertArrayEquals(new int[] {5, 70}, Shapes.yRange(70, 5, false, 0, 0, -64, 319));
        assertArrayEquals(new int[] {-64, 319}, Shapes.yRange(-500, 900, false, 0, 0, -64, 319));
        assertArrayEquals(new int[] {64, 100}, Shapes.yRange(null, 100, false, 64, 70, -64, 319));
    }

    @Test
    void boxDistanceIsZeroInside() {
        assertEquals(0, Shapes.boxDistance(5, 5, 5, 0, 0, 0, 10, 10, 10));
        assertEquals(5, Shapes.boxDistance(15, 5, 5, 0, 0, 0, 10, 10, 10));
        assertEquals(5, Shapes.boxDistance(13, 14, 5, 0, 0, 0, 10, 10, 10));
    }

    @Test
    void namesSplitTrimAndDedupe() {
        assertEquals(List.of("Steve", "Alex"), Shapes.names(" Steve, Alex ,,Steve", 5, "players"));
        assertEquals(List.of(), Shapes.names(null, 5, "players"));
        ToolError e = assertThrows(ToolError.class, () -> Shapes.names("a,b,c", 2, "players"));
        assertEquals(ErrorCode.LIMIT_EXCEEDED, e.code());
    }

    @Test
    void fileNamesAreSafe() {
        assertEquals("a_b_c", Shapes.fileName("a/b,c"));
        assertEquals("_..", Shapes.fileName(".."));
        assertEquals("world_nether", Shapes.fileName("world_nether"));
        assertEquals("_", Shapes.fileName(""));
    }
}
