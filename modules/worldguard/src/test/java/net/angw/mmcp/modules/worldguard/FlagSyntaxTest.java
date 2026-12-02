package net.angw.mmcp.modules.worldguard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class FlagSyntaxTest {
    @Test
    void typeKeys() {
        assertEquals("state", FlagSyntax.typeKey("StateFlag"));
        assertEquals("state", FlagSyntax.typeKey("BuildFlag"));
        assertEquals("command", FlagSyntax.typeKey("CommandStringFlag"));
        assertEquals("location", FlagSyntax.typeKey("LocationFlag"));
        assertEquals("regiongroup", FlagSyntax.typeKey("RegionGroupFlag"));
        assertEquals("flag", FlagSyntax.typeKey("Flag"));
    }

    @Test
    void everyKnownTypeHasSyntax() {
        for (String t : List.of("state", "boolean", "string", "command", "integer", "double", "location", "vector", "set",
                "regiongroup", "entitytype", "gamemodetype", "weathertype", "enum", "registry", "timestamp", "uuid", "map")) {
            assertTrue(FlagSyntax.SYNTAX.containsKey(t), t);
        }
        assertEquals("allow|deny", FlagSyntax.syntax("state"));
    }

    @Test
    void similarNamesForTypos() {
        List<String> known = List.of("block-break", "block-place", "build", "pvp", "greeting", "greeting-title", "entry");
        assertEquals(List.of("greeting", "greeting-title"), FlagSyntax.similar("greet", known, 5));
        assertEquals(List.of("pvp"), FlagSyntax.similar("pvpp", known, 5));
        assertEquals(List.of("block-break"), FlagSyntax.similar("block-brake", known, 1));
        assertTrue(FlagSyntax.similar("zzzzzz", known, 5).isEmpty());
    }

    @Test
    void levenshtein() {
        assertEquals(0, FlagSyntax.distance("pvp", "pvp"));
        assertEquals(3, FlagSyntax.distance("kitten", "sitting"));
        assertEquals(3, FlagSyntax.distance("", "abc"));
    }
}
