package net.angw.mmcp.modules.mypet;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class SettingsTest {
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
    }

    @Test
    void valuesAreClamped() {
        Settings s = read("""
                database: {timeout-seconds: 0}
                query: {backups-listed: 100000, summary-type-names: -1}
                names: {max-length: 1}
                edit: {max-level: 0}
                restore: {max-snapshot-bytes: 10}
                """);
        assertEquals(1, s.timeoutSeconds());
        assertEquals(500, s.backupsListed());
        assertEquals(0, s.summaryTypeNames());
        assertEquals(16, s.maxNameLength());
        assertEquals(1, s.maxLevel());
        assertEquals(65_536, s.maxSnapshotBytes());
    }

    @Test
    void editActionsAreNormalisedAndUnknownOnesDropped() {
        assertEquals(List.of("rename", "heal"), read("agent-tasks: {edit-actions: [Rename, HEAL, fly, heal]}").agentEditActions());
        assertEquals(List.of(), read("agent-tasks: {edit-actions: []}").agentEditActions());
    }
}
