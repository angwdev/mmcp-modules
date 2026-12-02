package net.angw.mmcp.modules.executableitems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.angw.mmcp.modules.executableitems.MiniCommands.ListKind;
import net.angw.mmcp.modules.executableitems.MiniCommands.Registry;
import net.angw.mmcp.modules.executableitems.MiniCommands.Verdict;
import net.angw.mmcp.api.ToolError;
import org.junit.jupiter.api.Test;

class SettingsTest {
    private static final Registry REG = MiniCommandsTest.registry();

    private static Settings read(String yaml) {
        return Settings.read(new YamlAddonConfig(yaml));
    }

    @Test
    void bundledConfigHoldsTheDefaults() {
        assertEquals(Settings.DEFAULTS, Settings.read(YamlAddonConfig.bundled()));
        assertEquals(1, YamlAddonConfig.bundled().getInt("config-version", 0, 0, 100));
    }

    @Test
    void anEmptyFileMeansTheDefaults() {
        assertEquals(Settings.DEFAULTS, read(""));
        assertEquals(MiniCommands.ALLOWED, Settings.DEFAULTS.lines().allowed());
        assertEquals(MiniCommands.CAPS, Settings.DEFAULTS.lines().caps());
    }

    @Test
    void valuesAreClampedAndBadNamesFallBack() {
        Settings s = read("""
                mini-commands: {max-lines: 0, max-loop: -5, max-delay-ticks: 99999999}
                items: {folder: "../escape", max-enchantment-level: 1000}
                activators: {min-loop-ticks: 0, default-name: ""}
                give: {max-amount: 0, agent-registry: "a b"}
                query: {max-limit: 50, list-default: 100}
                """);
        assertEquals(1, s.lines().maxLines());
        assertEquals(1, s.lines().maxLoop());
        assertEquals(999_999, s.lines().maxDelayTicks());
        assertEquals("mmcp", s.itemsFolder());
        assertEquals(255, s.items().maxEnchantLevel());
        assertEquals(1, s.activators().minLoopTicks());
        assertEquals("&eActivator", s.activators().defaultName());
        assertEquals(1, s.giveMaxAmount());
        assertEquals("mmcp-agents", s.agentRegistry());
        assertEquals(50, s.queryListDefault(), "a default above the maximum is the maximum");
    }

    @Test
    void theAllowlistFollowsTheConfig() {
        Settings s = read("""
                write-allowlist: {caution-group: false, add: [xp_boost], remove: [DASH, SUDO]}
                """);
        Registry reg = REG.withPolicy(s.lines());
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "TELEPORT 1 2 3").verdict());
        assertEquals(Verdict.ALLOWED, MiniCommands.classify(REG, ListKind.PLAYER, "TELEPORT 1 2 3").verdict());
        assertEquals(Verdict.ALLOWED, MiniCommands.classify(reg, ListKind.PLAYER, "XP_BOOST 2 60").verdict());
        assertEquals(Verdict.ALLOWED, MiniCommands.classify(reg, ListKind.PLAYER, "XPBOOST 2 60").verdict(), "an alias of an added name");
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "DASH pitch:-1 yaw:-1 power:2").verdict());
        assertEquals(Verdict.ALLOWED, MiniCommands.classify(reg, ListKind.PLAYER, "PARTICLE particle:FLAME").verdict());
    }

    @Test
    void addingARunnerOrDispatcherChangesNothing() {
        Settings s = read("write-allowlist: {add: [SUDO, CHAT, SET_BLOCK, AROUND]}");
        Registry reg = REG.withPolicy(s.lines());
        assertEquals(Verdict.RUNNER, MiniCommands.classify(reg, ListKind.PLAYER, "SUDO say hi").verdict());
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "CHAT hello").verdict());
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "SET_BLOCK STONE").verdict());
    }

    @Test
    void capsAndDirectiveLimitsFollowTheConfig() {
        Registry reg = REG.withPolicy(read("""
                write-caps: {damage: 10, heal: 100, burn-seconds: 5}
                mini-commands: {max-loop: 5, max-delay-ticks: 40}
                """).lines());
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "DAMAGE 20").verdict());
        assertEquals(Verdict.ALLOWED, MiniCommands.classify(reg, ListKind.PLAYER, "DAMAGE 10").verdict());
        assertEquals(Verdict.ALLOWED, MiniCommands.classify(reg, ListKind.ENTITY, "HEAL 100").verdict());
        assertEquals(Verdict.DENIED, MiniCommands.classify(reg, ListKind.PLAYER, "BURN 6").verdict());
        assertEquals(Verdict.BAD_SYNTAX, MiniCommands.classify(reg, ListKind.PLAYER, "LOOP START: 6").verdict());
        assertEquals(Verdict.DIRECTIVE, MiniCommands.classify(reg, ListKind.PLAYER, "LOOP START: 5").verdict());
        assertEquals(Verdict.BAD_SYNTAX, MiniCommands.classify(reg, ListKind.PLAYER, "DELAYTICK 41").verdict());
        assertEquals(Verdict.BAD_SYNTAX, MiniCommands.classify(reg, ListKind.PLAYER, "DELAY 3").verdict());
        assertEquals(Verdict.DIRECTIVE, MiniCommands.classify(reg, ListKind.PLAYER, "DELAY 2").verdict());
    }

    @Test
    void lineLimitsApplyToActivators() {
        Settings s = read("mini-commands: {max-lines: 2, max-line-length: 20}");
        Registry reg = REG.withPolicy(s.lines());
        ToolError tooMany = assertThrows(ToolError.class, () -> ActivatorModel.apply(new LinkedHashMap<>(), ModelTest.args("trigger",
                "PLAYER_RIGHT_CLICK", "player_commands", List.of("SEND_MESSAGE a", "SEND_MESSAGE b", "SEND_MESSAGE c")), reg,
                s.activators(), ModelTest.TRIGGERS, true, true));
        assertTrue(tooMany.getMessage().contains("more than 2 lines"), tooMany.getMessage());
        assertThrows(ToolError.class, () -> ActivatorModel.apply(new LinkedHashMap<>(), ModelTest.args("trigger", "PLAYER_RIGHT_CLICK",
                "player_commands", List.of("SEND_MESSAGE this line is too long")), reg, s.activators(), ModelTest.TRIGGERS, true, true));
        assertFalse(MiniCommands.writeProblems(s.lines(), MiniCommands.classifyAll(reg, ListKind.PLAYER, List.of("SEND_MESSAGE short"))).iterator()
                .hasNext());
    }

    @Test
    void activatorLimitsFollowTheConfig() {
        Settings s = read("""
                activators: {max-cooldown-seconds: 60, min-loop-ticks: 40, default-cooldown-message: ""}
                """);
        Map<String, Object> act = new LinkedHashMap<>();
        assertThrows(ToolError.class, () -> ActivatorModel.apply(new LinkedHashMap<>(), ModelTest.args("trigger", "PLAYER_RIGHT_CLICK",
                "cooldown_seconds", 61), REG, s.activators(), ModelTest.TRIGGERS, true, true));
        assertThrows(ToolError.class, () -> ActivatorModel.apply(new LinkedHashMap<>(), ModelTest.args("trigger", "LOOP", "loop_ticks", 20),
                REG, s.activators(), ModelTest.TRIGGERS, true, true));
        ActivatorModel.apply(act, ModelTest.args("trigger", "PLAYER_RIGHT_CLICK", "cooldown_seconds", 60), REG, s.activators(),
                ModelTest.TRIGGERS, true, true);
        Map<String, Object> cd = ItemModel.map(act.get("cooldownFeatures"));
        assertEquals("", cd.get("cooldownMsg"));
        assertEquals(false, cd.get("displayCooldownMessage"), "an empty default message is not shown");
    }

    @Test
    void itemLimitsFollowTheConfig() {
        ItemModel.Limits lim = read("items: {max-lore-lines: 1, max-enchantment-level: 5, max-attribute-amount: 10}").items();
        Map<String, Object> y = ItemModel.fresh();
        assertThrows(ToolError.class, () -> ItemModel.apply(y, ModelTest.args("lore", List.of("a", "b")), ItemModel.Names.ANY, lim));
        assertThrows(ToolError.class, () -> ItemModel.apply(y, ModelTest.args("enchantments", Map.of("sharpness", 6)), ItemModel.Names.ANY, lim));
        assertThrows(ToolError.class, () -> ItemModel.apply(y, ModelTest.args("attributes",
                List.of(Map.of("attribute", "GENERIC_ATTACK_DAMAGE", "amount", 11))), ItemModel.Names.ANY, lim));
        ItemModel.apply(y, ModelTest.args("lore", List.of("a"), "enchantments", Map.of("sharpness", 5)), ItemModel.Names.ANY, lim);
        assertEquals(List.of("a"), y.get("lore"));
    }
}
