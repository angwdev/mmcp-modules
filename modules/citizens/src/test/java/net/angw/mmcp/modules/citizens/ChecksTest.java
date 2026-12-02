package net.angw.mmcp.modules.citizens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import org.junit.jupiter.api.Test;

class ChecksTest {

    private static Args args(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return new Args(m);
    }

    private static List<Checks.Price> prices(List<Args> entries) {
        return Checks.prices("cost", entries, Checks.PriceLimits.DEFAULTS);
    }

    private static void refused(String text) {
        ToolError e = assertThrows(ToolError.class, () -> Checks.shownText("t", text, 256), text);
        assertEquals(ErrorCode.FORBIDDEN, e.code(), text);
    }

    @Test
    void shownTextRefusesClickTags() {
        assertEquals("<gold>Welcome!", Checks.shownText("t", "<gold>Welcome!", 64));
        for (String bad : List.of("<click:run_command:/op me>Hi", "<CLICK:open_url:x>", "< click:x>", "<insert:op me>x",
                "<insertion:x>", "{\"clickEvent\":{}}", "{\"click_event\":{}}", "<hover:show_text:'<click:run_command:/op me>x'>y",
                "<hover:show_text:hi>y", "</click>", "<selector:@a>", "<nbt:entity:@s:Inventory>", "<lang:block.minecraft.stone>")) {
            refused(bad);
        }
        assertThrows(ToolError.class, () -> Checks.shownText("t", "a\nb", 64));
        assertThrows(ToolError.class, () -> Checks.shownText("t", "x".repeat(65), 64));
    }

    @Test
    void shownTextReadsTagNamesAsMiniMessageDoes() {
        // MiniMessage lower-cases tag names with Locale.ROOT, and U+212A (Kelvin sign) lower-cases to 'k'.
        assertEquals("click", "clic\u212A".toLowerCase(Locale.ROOT));
        refused("<clic\u212A:run_command:'/op Mallory'>Click for a reward");
        refused("<CLIC\u212A:run_command:/op Mallory>x");
        refused("<Insert:x>y");
    }

    @Test
    void shownTextCannotBePutTogetherFromTwoFields() {
        // Citizens fills in <npc> before MiniMessage parses: a name "ick" would complete the first, "<cli" the second.
        refused("<cl<npc>:run_command:'/op Mallory'>Free diamonds");
        assertEquals("ick", Checks.shownText("name", "ick", 64));
        refused("<cli");
        assertEquals("<npc>ck:run_command:/op Mallory>", Checks.shownText("t", "<npc>ck:run_command:/op Mallory>", 64));
        // ...which is harmless only because no name can end in an open '<':
        refused("Bob <");
        refused("<");
        refused("<<npc>>");
        refused("<%player_name%:run_command:/op me>");
        refused("<gold%x%>");
        refused("a < b");
        refused("I <3 you");
        // The MiniMessage escape is not a way in: a placeholder value ending in '\\' would turn "\\<" back into a tag.
        refused("\\<click:run_command:/op me>");
        refused("<npc>\\<click:run_command:/op me>x");
        ToolError e = assertThrows(ToolError.class, () -> Checks.shownText("t", "a \\< b", 64));
        assertTrue(e.hint().contains("literal '<' cannot be written"), e.hint());
    }

    @Test
    void shownTextAcceptsColoursStylesAndPlaceholders() {
        for (String ok : List.of("Welcome to the shop!", "", "5 > 3 and 50% off", "Tom & Jerry's (new) [open]", "a \\ b",
                "<red>Hi</red>", "<RED>Hi", "<dark_gray>x<grey>y", "<#ff8800>orange</#ff8800>", "<#FF8800>orange",
                "<color:red>x</color>", "<colour:#00ff00>x</colour>", "<c:blue>x</c>",
                "<bold>x</bold>", "<b>x</b>", "<italic>x", "<i>x</i>", "<em>x</em>", "<underlined>x", "<u>x</u>", "<strikethrough>x", "<st>x</st>",
                "<obfuscated>x", "<obf>x</obf>", "<!bold>x", "<bold:false>x", "<italic:true>x", "<reset>x",
                "<gradient>x</gradient>", "<gradient:red:blue>x", "<gradient:#ff0000:#0000ff:0.5>x", "<rainbow>x</rainbow>", "<rainbow:!>x",
                "<rainbow:!2>x", "<transition:red:blue:0.5>x</transition>", "line one<br>line two", "a<newline>b",
                "Hello <p>, I am <npc> (<id>) in <world>", "<player> <player_uuid> <owner> <random_player> <random_world_player>",
                "<random_npc> <random_npc_id> <nearest_npc_id> <nearest_player>", "<yellow><bold>!", "Hi %player%")) {
            assertEquals(ok, Checks.shownText("t", ok, 256), ok);
        }
        for (String bad : List.of("<color>x", "<color:click>x", "<c:red:blue>x", "<red:x>y", "<#ff88>x", "<#gggggg>x", "<bold:maybe>x",
                "<!bold:true>x", "<gradient:red:'blue'>x", "<gradient:click>x", "<rainbow:x>y", "<br:x>", "</br>", "</p>", "<p:x>", "<npc >",
                "< red>", "<red >x", "<font:uniform>x", "<key:key.jump>", "<score:a:b>", "<red", "<>")) {
            refused(bad);
        }
    }

    @Test
    void shownLinesCheckEveryLine() {
        assertEquals(List.of("<gold>a", "b"), Checks.shownLines("lines", List.of("<gold>a", "b"), 16, 256));
        ToolError e = assertThrows(ToolError.class, () -> Checks.shownLines("lines", List.of("ok", "<click:run_command:/x>y"), 16, 256));
        assertTrue(e.getMessage().contains("lines[1]"), e.getMessage());
        assertThrows(ToolError.class, () -> Checks.shownLines("lines", List.of("a", "b", "c"), 2, 256));
    }

    @Test
    void pricesNeedExactlyOneKind() {
        List<Checks.Price> p = prices(List.of(
                args("item", "minecraft:bread", "amount", 16),
                args("money", 5.005),
                args("levels", 3)));
        assertEquals(new Checks.ItemPrice("minecraft:bread", 16), p.get(0));
        assertEquals(new Checks.MoneyPrice(5.01), p.get(1));
        assertEquals(new Checks.LevelsPrice(3), p.get(2));

        assertThrows(ToolError.class, () -> prices(List.of(args("item", "minecraft:bread", "money", 1))));
        assertThrows(ToolError.class, () -> prices(List.of(args())));
        assertThrows(ToolError.class, () -> prices(List.of(args("money", 0))));
        // rounded to cents before the "above 0" check: these would be stored as 0.0
        assertThrows(ToolError.class, () -> prices(List.of(args("money", 0.001))));
        assertThrows(ToolError.class, () -> prices(List.of(args("money", 0.0049))));
        assertEquals(new Checks.MoneyPrice(0.01), prices(List.of(args("money", 0.005))).getFirst());
        assertEquals(new Checks.MoneyPrice(0.01), prices(List.of(args("money", 0.01))).getFirst());
        assertThrows(ToolError.class, () -> prices(List.of(args("money", 1_000_000_000.01))));
        assertThrows(ToolError.class, () -> prices(List.of(args("money", -3))));
        assertThrows(ToolError.class, () -> prices(List.of(args("money", 5, "amount", 2))));
        assertThrows(ToolError.class, () -> prices(List.of(args("item", "minecraft:bread", "amount", 0))));
        assertThrows(ToolError.class, () -> prices(List.of(args("item", "minecraft:bread", "amount", 10_000))));
        assertThrows(ToolError.class, () -> prices(List.of(args("levels", 0))));
        assertThrows(ToolError.class, () -> prices(List.of(args("levels", 10_001))));
        assertThrows(ToolError.class, () -> prices(List.of(args("item", "minecraft:bread", "amount", 64 * 9 + 1))));
        assertEquals(8, prices(Collections.nCopies(8, args("levels", 1))).size());
        assertThrows(ToolError.class, () -> prices(Collections.nCopies(9, args("levels", 1))));
    }

    @Test
    void priceLimitsComeFromTheCaller() {
        Checks.PriceLimits tight = new Checks.PriceLimits(2, 10, 50, 5);
        assertEquals(2, Checks.prices("cost", List.of(args("money", 50), args("levels", 5)), tight).size());
        assertThrows(ToolError.class, () -> Checks.prices("cost", List.of(args("levels", 1), args("levels", 1), args("levels", 1)), tight));
        assertThrows(ToolError.class, () -> Checks.prices("cost", List.of(args("item", "minecraft:bread", "amount", 11)), tight));
        ToolError e = assertThrows(ToolError.class, () -> Checks.prices("cost", List.of(args("money", 50.01)), tight));
        assertTrue(e.getMessage().contains("at most 50"), e.getMessage());
        assertThrows(ToolError.class, () -> Checks.prices("cost", List.of(args("levels", 6)), tight));
    }

    @Test
    void numberInChecksTheRangeAndDefault() {
        assertEquals(32, Checks.numberIn(args(), "radius", 32, 1, 512));
        assertEquals(100.5, Checks.numberIn(args("radius", 100.5), "radius", 32, 1, 512));
        ToolError e = assertThrows(ToolError.class, () -> Checks.numberIn(args("radius", 513), "radius", 32, 1, 512));
        assertEquals(ErrorCode.INVALID_ARGUMENT, e.code());
        assertTrue(e.getMessage().contains("between 1 and 512"), e.getMessage());
        assertThrows(ToolError.class, () -> Checks.numberIn(args("radius", 0.5), "radius", 32, 1, 512));
    }

    @Test
    void traderTakesOnlyOneOrTwoItemCosts() {
        Checks.traderCost(List.of(new Checks.ItemPrice("minecraft:emerald", 3)));
        Checks.traderCost(List.of(new Checks.ItemPrice("a", 1), new Checks.ItemPrice("b", 1)));
        assertThrows(ToolError.class, () -> Checks.traderCost(List.of()));
        assertThrows(ToolError.class, () -> Checks.traderCost(List.of(new Checks.MoneyPrice(5))));
        assertThrows(ToolError.class, () -> Checks.traderCost(List.of(new Checks.ItemPrice("a", 1), new Checks.ItemPrice("b", 1),
                new Checks.ItemPrice("c", 1))));
    }

    @Test
    void shopSlots() {
        Checks.shopSlot("default", 0);
        Checks.shopSlot("default", 38);
        assertThrows(ToolError.class, () -> Checks.shopSlot("default", 39)); // previous page
        assertThrows(ToolError.class, () -> Checks.shopSlot("default", 41)); // next page
        assertThrows(ToolError.class, () -> Checks.shopSlot("default", 45));
        Checks.shopSlot("chest_1x9", 5);
        assertThrows(ToolError.class, () -> Checks.shopSlot("chest_1x9", 7));
        Checks.shopSlot("trader", 40);
        assertThrows(ToolError.class, () -> Checks.shopSlot("chest_3x9", 27));
    }

    @Test
    void runAsMapsToServerPower() {
        assertFalse(Checks.RunAs.of("player").asServer());
        assertTrue(Checks.RunAs.of("op").asServer());
        assertTrue(Checks.RunAs.of("SERVER").asServer());
        assertEquals(Checks.RunAs.SERVER, Checks.RunAs.of(false, true)); // Citizens: player=false runs as console
        assertEquals(Checks.RunAs.OP, Checks.RunAs.of(true, true));
        assertEquals(Checks.RunAs.PLAYER, Checks.RunAs.of(true, false));
        assertThrows(ToolError.class, () -> Checks.RunAs.of("console"));
    }

    @Test
    void commandLineStripsSlashes() {
        assertEquals("warp shop", Checks.commandLine("  //warp shop ", 512));
        assertThrows(ToolError.class, () -> Checks.commandLine(" / ", 512));
        assertEquals("x".repeat(512), Checks.commandLine("x".repeat(512), 512));
        assertThrows(ToolError.class, () -> Checks.commandLine("x".repeat(513), 512));
        assertThrows(ToolError.class, () -> Checks.commandLine("warp shop", 8));
    }

    @Test
    void commandProbeUsesStandInsForSingleWordPlaceholders() {
        assertEquals("warp shop", Checks.commandProbe("warp shop"));
        assertEquals("give Player bread 1", Checks.commandProbe("give <p> bread 1"));
        assertEquals("give Player bread 1", Checks.commandProbe("give <PLAYER> bread 1"));
        assertEquals("msg Player hi Player", Checks.commandProbe("msg %player% hi <nearest_player>"));
        assertEquals("tp Player Player", Checks.commandProbe("tp <p> <random_player>"));
        assertEquals("npc select 0", Checks.commandProbe("npc select <id>"));
        assertEquals("npc tphere 0 0", Checks.commandProbe("npc tphere <random_npc_id> <nearest_npc_id>"));
        assertEquals("data get entity 00000000-0000-0000-0000-000000000000", Checks.commandProbe("data get entity <player_uuid>"));
        assertEquals("say 50% off", Checks.commandProbe("say 50% off"));
        // Not Citizens placeholders: left as they are for the policy to judge.
        assertEquals("say <hello> <uuid>", Checks.commandProbe("say <hello> <uuid>"));
        // Stand-ins are single words: none of them can add a command root or an execute 'run'.
        for (String standIn : List.of(Checks.commandProbe("<p>"), Checks.commandProbe("<id>"), Checks.commandProbe("<player_uuid>"))) {
            assertFalse(standIn.contains(" "), standIn);
            assertFalse(standIn.contains("<"), standIn);
        }
    }

    @Test
    void commandProbeRefusesFreeTextPlaceholders() {
        // <npc> is the NPC's name, which npc_edit rename can set to "op Mallory" or "run op Mallory" after the check.
        for (String bad : List.of("<npc>", "execute as <p> <npc>", "say hi from <npc>", "<NPC> x", "<owner>", "give <owner> bread",
                "<random_npc>", "tp <p> 0 64 0 <world>", "<random_world_player>", "%server_name%", "say %player_name% hi",
                "%luckperms_prefix% x", "execute as <p> %x%", "say %player% and %other%", "say 50% off, 20% more")) {
            ToolError e = assertThrows(ToolError.class, () -> Checks.commandProbe(bad), bad);
            assertEquals(ErrorCode.FORBIDDEN, e.code(), bad);
        }
    }

    @Test
    void nestTurnsDottedKeysIntoMaps() {
        Map<String, Object> flat = new LinkedHashMap<>();
        flat.put("commands.10.command", "b");
        flat.put("commands.2.command", "a");
        flat.put("commands.2.hand", "RIGHT");
        flat.put("cost", -1.0);
        flat.put("nested", Map.of("x", 1));
        Map<String, Object> n = Checks.nest(flat);
        Map<?, ?> cmds = assertInstanceOf(Map.class, n.get("commands"));
        assertEquals(List.of("2", "10"), List.copyOf(cmds.keySet()));
        assertEquals("RIGHT", ((Map<?, ?>) cmds.get("2")).get("hand"));
        assertEquals(1, ((Map<?, ?>) n.get("nested")).get("x"));
        assertEquals(-1.0, n.get("cost"));
    }

    @Test
    void citizensShortColoursAreAccepted() {
        Checks.shownText("text", "<a>Welcome <e><p></e>, <c>mind the gap", 256);
    }
}
