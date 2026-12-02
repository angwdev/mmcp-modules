package net.angw.mmcp.modules.worldedit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.modules.worldedit.EditMath.Box;
import net.angw.mmcp.modules.worldedit.EditMath.Vec;
import org.junit.jupiter.api.Test;

class EditMathTest {
    private static final Vec EAST = new Vec(1, 0, 0);
    private static final Vec SOUTH = new Vec(0, 0, 1);
    private static final Vec WEST = new Vec(-1, 0, 0);
    private static final Vec NORTH = new Vec(0, 0, -1);

    @Test
    void boxesAreNormalisedAndMeasured() {
        Box b = Box.of(new Vec(5, 70, -3), new Vec(1, 64, 2));
        assertEquals(new Vec(1, 64, -3), b.min());
        assertEquals(new Vec(5, 70, 2), b.max());
        assertEquals(new Vec(5, 7, 6), b.size());
        assertEquals(210, b.volume());
        assertEquals(30, b.area());
        assertEquals("5x7x6", b.json().get("size"));
    }

    @Test
    void shellAndWallsCountOnlyTheSides() {
        Box cube = Box.of(new Vec(0, 0, 0), new Vec(2, 2, 2));
        assertEquals(26, cube.shell());
        assertEquals(24, cube.walls());
        Box slab = Box.of(new Vec(0, 0, 0), new Vec(9, 0, 9));
        assertEquals(100, slab.shell());       // one block thick: every block is on a face
        assertEquals(36, slab.walls());        // the 10x10 ring
        assertEquals(new Box(new Vec(0, 0, 0), new Vec(0, 0, 0)).volume(), Box.of(new Vec(0, 0, 0), new Vec(0, 0, 0)).shell());
    }

    @Test
    void rotationIsClockwiseSeenFromAbove() {
        assertEquals(SOUTH, EditMath.apply(EditMath.transform(90, null), EAST));
        assertEquals(WEST, EditMath.apply(EditMath.transform(180, null), EAST));
        assertEquals(NORTH, EditMath.apply(EditMath.transform(270, null), EAST));
        assertEquals(NORTH, EditMath.apply(EditMath.transform(-90, null), EAST));
        assertEquals(new Vec(0, 5, 0), EditMath.apply(EditMath.transform(90, null), new Vec(0, 5, 0)));
        assertTrue(EditMath.isIdentity(EditMath.transform(360, null)));
        assertTrue(EditMath.isIdentity(EditMath.transform(0, "")));
    }

    @Test
    void flipMirrorsBeforeRotating() {
        assertEquals(WEST, EditMath.apply(EditMath.transform(0, "x"), EAST));
        assertEquals(new Vec(0, -2, 0), EditMath.apply(EditMath.transform(0, "Y"), new Vec(0, 2, 0)));
        assertEquals(NORTH, EditMath.apply(EditMath.transform(90, "x"), EAST));
        assertFalse(EditMath.isIdentity(EditMath.transform(0, "z")));
    }

    @Test
    void badTransformsAreRefused() {
        assertThrows(ToolError.class, () -> EditMath.transform(45, null));
        assertThrows(ToolError.class, () -> EditMath.transform(0, "q"));
    }

    @Test
    void placedBoxFollowsTheTransform() {
        Box clip = Box.of(new Vec(0, 0, 0), new Vec(2, 0, 1));     // 3 east, 2 south
        Vec at = new Vec(10, 64, 10);
        assertEquals(Box.of(new Vec(10, 64, 10), new Vec(12, 64, 11)), EditMath.placed(clip, clip.min(), at, EditMath.transform(0, null)));
        // Turned clockwise: the 3 blocks east now run south, the 2 south run west.
        Box turned = EditMath.placed(clip, clip.min(), at, EditMath.transform(90, null));
        assertEquals(Box.of(new Vec(9, 64, 10), new Vec(10, 64, 12)), turned);
        assertEquals("2x1x3", turned.json().get("size"));
        // A schematic whose origin is not its corner: the origin lands on 'at'.
        Box schem = Box.of(new Vec(100, 50, 100), new Vec(104, 52, 104));
        assertEquals(Box.of(new Vec(8, 64, 8), new Vec(12, 66, 12)),
                EditMath.placed(schem, new Vec(102, 50, 102), at, EditMath.transform(180, null)));
    }

    @Test
    void stackTargetCoversTheCopiesOnly() {
        Box b = Box.of(new Vec(0, 64, 0), new Vec(3, 65, 1));     // 4x2x2
        assertEquals(Box.of(new Vec(4, 64, 0), new Vec(15, 65, 1)), EditMath.stackTarget(b, EditMath.direction("east"), 3));
        assertEquals(Box.of(new Vec(0, 66, 0), new Vec(3, 67, 1)), EditMath.stackTarget(b, EditMath.direction("UP"), 1));
        assertEquals(Box.of(new Vec(0, 64, -4), new Vec(3, 65, -1)), EditMath.stackTarget(b, EditMath.direction("north"), 2));
        assertThrows(ToolError.class, () -> EditMath.direction("left"));
    }

    @Test
    void paletteKeepsTheTopAndSumsTheRest() {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("dirt", 3L);
        counts.put("air", 5L);
        counts.put("stone", 3L);
        counts.put("gold_block", 1L);
        Map<String, Long> p = EditMath.palette(counts, 2);
        assertEquals(List.of("air", "dirt", "(other 2 types)"), List.copyOf(p.keySet()));
        assertEquals(List.of(5L, 3L, 4L), List.copyOf(p.values()));
        assertEquals(4, EditMath.palette(counts, 10).size());
    }

    @Test
    void idsAndAir() {
        assertEquals("stone", EditMath.shortId("minecraft:stone"));
        assertEquals("mymod:thing", EditMath.shortId("mymod:thing"));
        assertTrue(EditMath.isAir("cave_air"));
        assertFalse(EditMath.isAir("stone"));
    }

    @Test
    void schematicNames() {
        assertEquals("house.schem", EditMath.schematicFile("house"));
        assertEquals("old_one.schematic", EditMath.schematicFile("old_one.schematic"));
        assertThrows(ToolError.class, () -> EditMath.schematicFile("../plugins/x"));
        assertThrows(ToolError.class, () -> EditMath.schematicFile("a b"));
        assertThrows(ToolError.class, () -> EditMath.schematicFile("x.zip"));
    }
}
