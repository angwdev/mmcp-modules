package net.angw.mmcp.modules.denizen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.angw.mmcp.modules.denizen.meta.EventMatcher;
import net.angw.mmcp.modules.denizen.meta.Meta;
import net.angw.mmcp.modules.denizen.meta.MetaEntry;
import net.angw.mmcp.modules.denizen.meta.MetaSourceParser;
import net.angw.mmcp.modules.denizen.meta.TagText;
import org.junit.jupiter.api.Test;

/** The meta parser on real comment blocks from Denizen's sources (test/resources/meta-fixture.java.txt). */
class MetaSourceParserTest {

    private static MetaSourceParser.Result fixture() throws IOException {
        MetaSourceParser p = new MetaSourceParser();
        try (InputStream in = MetaSourceParserTest.class.getResourceAsStream("/meta-fixture.java.txt")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            p.parseFile("https://example/Fixture.java", List.of(text.split("\n", -1)));
        }
        return p.finish();
    }

    private static MetaEntry find(MetaSourceParser.Result r, String type, String clean) {
        return r.entries().stream().filter(e -> e.type.equals(type) && e.cleanName().equals(clean)).findFirst().orElse(null);
    }

    @Test
    void command() throws IOException {
        MetaEntry narrate = find(fixture(), MetaEntry.COMMAND, "narrate");
        assertNotNull(narrate);
        assertEquals("Narrate", narrate.name);
        assertEquals(1, narrate.required);
        assertEquals(5, narrate.maximum);
        assertTrue(narrate.syntax.startsWith("narrate [<text>]"));
        assertEquals("Shows some text to the player.", narrate.shortDescription);
        assertEquals("player", narrate.group);
        assertTrue(narrate.description.contains("\n"), "continuation lines join with newlines");
        assertFalse(narrate.description.startsWith("\n"), "values are trimmed");
        assertEquals(3, narrate.usages.size());
        assertTrue(narrate.source.startsWith("https://example/Fixture.java#L"));
    }

    @Test
    void propertyBecomesMechanismAndTag() throws IOException {
        MetaSourceParser.Result r = fixture();
        MetaEntry mech = find(r, MetaEntry.MECHANISM, "itemtag.rarity");
        MetaEntry tag = find(r, MetaEntry.TAG, "itemtag.rarity");
        assertNotNull(mech);
        assertNotNull(tag);
        assertEquals("ItemTag", mech.object);
        assertEquals("rarity", mech.name);
        assertTrue(mech.description.startsWith("(Property) "));
        assertEquals(List.of("<ItemTag.rarity>"), mech.tags);
        assertEquals("ItemTag.rarity", tag.mechanism);
        assertEquals(mech.input, tag.returns);
    }

    @Test
    void eventAndSwitches() throws IOException {
        MetaEntry ev = find(fixture(), MetaEntry.EVENT, "player breaks block");
        assertNotNull(ev);
        assertEquals(List.of("player breaks block", "player breaks <material>"), ev.events);
        assertEquals(Boolean.TRUE, ev.cancellable);
        assertEquals(Boolean.TRUE, ev.location);
        assertEquals(List.of("player mines block", "player mines ore", "player digs block"), ev.synonyms);
        assertEquals(1, ev.switches.size());
        assertEquals(4, ev.context.size());
    }

    @Test
    void objectTypeAndTags() throws IOException {
        MetaSourceParser.Result r = fixture();
        assertNotNull(find(r, MetaEntry.OBJECT, "areaobject"));
        assertTrue(r.entries().stream().filter(e -> e.type.equals(MetaEntry.TAG)).count() >= 14);
    }

    @Test
    void extensionWithMissingTargetIsReported() throws IOException {
        // The fixture's extension targets the Note command, which the fixture does not contain.
        assertTrue(fixture().errors().stream().anyMatch(e -> e.contains("extension target")), "errors: " + fixture().errors());
    }

    private static MetaSourceParser.Result parse(String source) {
        MetaSourceParser p = new MetaSourceParser();
        p.parseFile("https://example/Extra.java", List.of(source.split("\n", -1)));
        return p.finish();
    }

    @Test
    void extensionAppendsTextAndAddsListItems() {
        MetaSourceParser.Result r = parse("""
                // <--[command]
                // @Name Demo
                // @Syntax demo
                // @Required 0
                // @Maximum 0
                // @Short Does a demo.
                // @Group test
                // @Description
                // Base text.
                // @Tags
                // <a.b>
                // @Usage
                // first usage
                // -->
                // <--[extension]
                // @name Demo Extension
                // @target_type command
                // @target_name Demo
                // @Description
                // More text.
                // @Tags
                // <c.d>
                // @Usage
                // second usage
                // @Usage
                // third usage
                // @Warning take care
                // -->
                // <--[extension]
                // @name Second Demo Extension
                // @target_type command
                // @target_name Demo
                // @Description
                // Even more.
                // -->
                """);
        assertEquals(List.of(), r.errors());
        MetaEntry demo = find(r, MetaEntry.COMMAND, "demo");
        assertNotNull(demo);
        assertEquals("Base text.\n\nMore text.\n\nEven more.", demo.description);
        assertEquals(List.of("<a.b>", "<c.d>"), demo.tags);
        // each @Usage of an extension is one more usage, not the last usage repeated with text added
        assertEquals(List.of("first usage", "second usage", "third usage"), demo.usages);
        assertEquals(List.of("take care"), demo.warnings);
    }

    @Test
    void extensionOfAPropertyAppendsToItsText() {
        MetaSourceParser.Result r = parse("""
                // <--[property]
                // @object ItemTag
                // @name demo_prop
                // @input ElementTag
                // @description
                // Controls the demo.
                // -->
                // <--[extension]
                // @name Property Extension
                // @target_type mechanism
                // @target_name ItemTag.demo_prop
                // @description
                // Extra note.
                // -->
                """);
        assertEquals(List.of(), r.errors());
        MetaEntry mech = find(r, MetaEntry.MECHANISM, "itemtag.demo_prop");
        assertNotNull(mech);
        assertEquals("(Property) Sets the demo.\n\nExtra note.", mech.description);
        assertEquals("(Property) Returns the demo.", find(r, MetaEntry.TAG, "itemtag.demo_prop").description);
    }

    @Test
    void eventMatcherExpandsOptionalGroups() {
        List<EventMatcher> ms = EventMatcher.parse("player right clicks <entity> (with:<item>)");
        assertEquals(2, ms.size());
        assertEquals(10, EventMatcher.parse("player breaks <material>").getFirst().match("player breaks stone".split(" "), false));
        assertEquals(0, EventMatcher.parse("player breaks <material>").getFirst().match("player braeks stone".split(" "), false));
        assertTrue(EventMatcher.parse("player clicks|right_clicks block").getFirst().match("player right_clicks block".split(" "), false) > 0);
    }

    @Test
    void tagText() {
        TagText t = TagText.parse("player.flag[a.b].size||0");
        assertEquals(3, t.parts.size());
        assertEquals("flag", t.parts.get(1).text);
        assertEquals("a.b", t.parts.get(1).parameter);
        assertEquals("0", t.fallback);
        assertEquals("", TagText.parse("[def]").parts.getFirst().text);
        assertEquals("def", TagText.parse("[def]").parts.getFirst().parameter);
        assertFalse(TagText.parse("list[a]x.size").errors.isEmpty());
        // the fallback keeps its case
        assertEquals("<Player.Name>", TagText.parse("a||<Player.Name>").fallback);
        // U+0130 lower-cases to two characters: indexes into the lower-cased text do not fit the original
        assertEquals("x", TagText.parse("\u0130\u0130\u0130\u0130||x").fallback);
        assertEquals(1, TagText.parse("\u0130\u0130\u0130\u0130||x").parts.size());
    }

    @Test
    void cleanTag() {
        assertEquals("PlayerTag.flag", MetaSourceParser.cleanTag("<PlayerTag.flag[<flag_name>]>"));
        assertEquals("ListTag.get.to", MetaSourceParser.cleanTag("<ListTag.get[<#>].to[<#>]>"));
    }

    @Test
    void metaRoundTripsThroughJson() throws IOException {
        Meta.Data d = new Meta.Data();
        d.entries.addAll(fixture().entries());
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (var w = new java.io.OutputStreamWriter(new java.util.zip.GZIPOutputStream(bytes), StandardCharsets.UTF_8)) {
            Meta.write(d, w);
        }
        Meta m = Meta.load(new java.io.ByteArrayInputStream(bytes.toByteArray()));
        assertNotNull(m.command("narrate"));
        assertNotNull(m.command("- ~Narrate"));
        assertEquals(1, m.mechanisms("ItemTag.rarity").size());
        assertEquals(d.entries.size(), m.entries().size());
    }
}
