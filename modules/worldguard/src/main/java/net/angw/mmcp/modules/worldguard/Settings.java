package net.angw.mmcp.modules.worldguard;

import java.util.List;
import net.angw.mmcp.api.AddonConfig;

/**
 * The module's {@code config.yml} (plugins/MMCP-WorldGuard/config.yml). Every value is read when it is used, so
 * {@code /mmcp reload} applies without a restart; the defaults match the bundled config.yml.
 */
final class Settings {
    private static final int FAR = 30_000_000;
    private final AddonConfig c;

    Settings(AddonConfig c) {
        this.c = c;
    }

    int listMaxLimit() {
        return c.getInt("query.max-limit", 1000, 1, 100_000);
    }

    /** Never above {@link #listMaxLimit()}, so a call without a limit always passes. */
    int listDefaultLimit() {
        return Math.min(c.getInt("query.default-limit", 100, 1, 100_000), listMaxLimit());
    }

    int nearMaxRadius() {
        return c.getInt("query.near-max-radius", 1024, 1, FAR);
    }

    int nearDefaultRadius() {
        return Math.min(c.getInt("query.near-default-radius", 64, 1, FAR), nearMaxRadius());
    }

    int backupsListed() {
        return c.getInt("query.backups-listed", 50, 1, 10_000);
    }

    int maxChildrenListed() {
        return c.getInt("query.max-children-listed", 50, 0, 10_000);
    }

    long saveMs() {
        return c.getLong("timeouts.save-ms", 10_000, 1_000, 300_000);
    }

    int maxRadius() {
        return c.getInt("edit.max-radius", 1024, 0, FAR);
    }

    int maxPolygonPoints() {
        return c.getInt("edit.max-polygon-points", 256, 3, 100_000);
    }

    int maxNames() {
        return c.getInt("edit.max-names", 32, 1, 10_000);
    }

    int maxFlags() {
        return c.getInt("edit.max-flags", 32, 1, 1_000);
    }

    boolean backupEdits() {
        return c.getBoolean("backups.before-edits", true);
    }

    List<String> blockedFlagWords() {
        return c.getStringList("guard.blocked-flag-words", List.of("command", "console"));
    }
}
