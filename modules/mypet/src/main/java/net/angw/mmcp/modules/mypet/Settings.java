package net.angw.mmcp.modules.mypet;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.angw.mmcp.api.AddonConfig;

/**
 * This module's settings from its config.yml (plugins/MMCP-MyPet/config.yml). Read with {@link #read} where they are
 * used, so {@code /mmcp reload} applies them; {@link #DEFAULTS} holds the bundled file's values.
 *
 * @param timeoutSeconds     how long a call waits for MyPet's database
 * @param backupsListed      how many backups mypet_query backups lists
 * @param summaryTypeNames   the skilltree summary names a tree's pet types when there are at most this many (else a count)
 * @param maxNameLength      longest name text rename takes, tags included (MyPet's own limit on visible characters applies too)
 * @param maxAddXp           most XP one add_xp call gives
 * @param maxLevel           highest level set_level takes (MyPet's level cap applies too)
 * @param agentEditActions   the mypet_edit actions an in-game task below ADMIN may use (lower case)
 * @param maxSnapshotBytes   largest pet snapshot mypet_restore reads
 */
record Settings(int timeoutSeconds, int backupsListed, int summaryTypeNames, int maxNameLength, double maxAddXp, int maxLevel,
                List<String> agentEditActions, long maxSnapshotBytes) {

    static final Settings DEFAULTS = new Settings(5, 50, 6, 256, 1e9, 10_000, List.of("rename"), 1 << 20);

    /** The settings as {@code c} has them: missing or mistyped keys take the default, numbers are clamped to their range. */
    static Settings read(AddonConfig c) {
        Settings d = DEFAULTS;
        List<String> actions = new ArrayList<>();
        for (String a : c.getStringList("agent-tasks.edit-actions", d.agentEditActions())) {
            String x = a.toLowerCase(Locale.ROOT);
            if (PetTools.EDITS.contains(x) && !actions.contains(x)) actions.add(x);
        }
        return new Settings(
                c.getInt("database.timeout-seconds", d.timeoutSeconds(), 1, 120),
                c.getInt("query.backups-listed", d.backupsListed(), 1, 500),
                c.getInt("query.summary-type-names", d.summaryTypeNames(), 0, 200),
                c.getInt("names.max-length", d.maxNameLength(), 16, 4096),
                c.getDouble("edit.max-add-xp", d.maxAddXp(), 1, 1e12),
                c.getInt("edit.max-level", d.maxLevel(), 1, 1_000_000),
                List.copyOf(actions),
                c.getLong("restore.max-snapshot-bytes", d.maxSnapshotBytes(), 65_536, 64L << 20));
    }
}
