package net.angw.mmcp.modules.executableitems;

import java.util.List;
import java.util.regex.Pattern;
import net.angw.mmcp.api.AddonConfig;

/**
 * This module's settings from its config.yml (plugins/MMCP-ExecutableItems/config.yml). Read with {@link #read} where
 * they are used, so {@code /mmcp reload} applies them; {@link #DEFAULTS} holds the bundled file's values.
 *
 * @param items          item limits for ei_item
 * @param activators     activator limits for ei_activator
 * @param lines          the WRITE rules for activator lines (allowlist, caps, sizes)
 * @param itemsFolder    the folder under items/ that new items go to
 * @param giveMaxAmount  most items one ei_give call hands out
 * @param agentRegistry  the Citizens registry MMCP keeps its agent bodies in
 * @param queryMaxLimit  the largest {@code limit} ei_query takes
 * @param queryListDefault   ei_query list's {@code limit} when none is given
 * @param querySchemaDefault ei_query schema's {@code limit} when none is given
 * @param backupsListed  how many backups ei_restore without arguments lists
 */
record Settings(ItemModel.Limits items, ActivatorModel.Limits activators, MiniCommands.Policy lines, String itemsFolder,
                int giveMaxAmount, String agentRegistry, int queryMaxLimit, int queryListDefault, int querySchemaDefault,
                int backupsListed) {

    static final Settings DEFAULTS = new Settings(ItemModel.Limits.DEFAULTS, ActivatorModel.Limits.DEFAULTS,
            MiniCommands.Policy.DEFAULTS, "mmcp", 256, "mmcp-agents", 500, 100, 60, 30);

    private static final Pattern FOLDER = Pattern.compile("[A-Za-z0-9_-]{1,32}");
    private static final Pattern REGISTRY = Pattern.compile("[A-Za-z0-9_.-]{1,64}");

    /** The settings as {@code c} has them: missing or mistyped keys take the default, numbers are clamped to their range. */
    static Settings read(AddonConfig c) {
        ItemModel.Limits di = ItemModel.Limits.DEFAULTS;
        ItemModel.Limits items = new ItemModel.Limits(
                c.getInt("items.max-name-length", di.maxNameLength(), 16, 4096),
                c.getInt("items.max-lore-lines", di.maxLoreLines(), 1, 256),
                c.getInt("items.max-lore-line-length", di.maxLoreLineLength(), 16, 4096),
                c.getInt("items.max-enchantments", di.maxEnchantments(), 1, 128),
                c.getInt("items.max-enchantment-level", di.maxEnchantLevel(), 1, 255),
                c.getInt("items.max-attributes", di.maxAttributes(), 1, 128),
                c.getDouble("items.max-attribute-amount", di.maxAttributeAmount(), 1, 1_000_000),
                c.getInt("items.max-usage", di.maxUsage(), 1, Integer.MAX_VALUE),
                c.getInt("items.max-durability", di.maxDurability(), 1, Integer.MAX_VALUE));

        ActivatorModel.Limits da = ActivatorModel.Limits.DEFAULTS;
        String defaultName = c.getString("activators.default-name", da.defaultName());
        ActivatorModel.Limits activators = new ActivatorModel.Limits(
                c.getInt("activators.max-per-item", da.maxActivators(), 1, 256),
                c.getInt("activators.max-name-length", da.maxNameLength(), 16, 1024),
                c.getInt("activators.max-cooldown-seconds", da.maxCooldownSeconds(), 1, 31_536_000),
                c.getInt("activators.max-cooldown-message-length", da.maxCooldownMessageLength(), 16, 4096),
                c.getString("activators.default-cooldown-message", da.defaultCooldownMessage()),
                c.getInt("activators.max-uses-per-activation", da.maxUsesPerActivation(), 1, 1_000_000),
                c.getInt("activators.min-loop-ticks", da.minLoopTicks(), 1, 72_000),
                c.getInt("activators.max-loop-ticks", da.maxLoopTicks(), 1, 1_728_000),
                defaultName.isEmpty() ? da.defaultName() : defaultName);

        MiniCommands.Policy dp = MiniCommands.Policy.DEFAULTS;
        MiniCommands.Policy lines = new MiniCommands.Policy(
                MiniCommands.allowed(c.getBoolean("write-allowlist.caution-group", true),
                        c.getStringList("write-allowlist.add", List.of()), c.getStringList("write-allowlist.remove", List.of())),
                MiniCommands.caps(
                        c.getDouble("write-caps.damage", 40, 0, 1024),
                        c.getDouble("write-caps.heal", 40, 0, 1024),
                        c.getDouble("write-caps.food", 20, 0, 1024),
                        c.getDouble("write-caps.burn-seconds", 30, 0, 3600)),
                c.getInt("mini-commands.max-delay-ticks", dp.maxDelayTicks(), 1, 999_999),
                c.getInt("mini-commands.max-loop", dp.maxLoop(), 1, 9999),
                c.getInt("mini-commands.max-lines", dp.maxLines(), 1, 1024),
                c.getInt("mini-commands.max-line-length", dp.maxLineLength(), 16, 8192),
                c.getInt("mini-commands.max-classify-length", dp.maxClassifyLength(), 512, 65_536));

        Settings d = DEFAULTS;
        String folder = c.getString("items.folder", d.itemsFolder());
        String registry = c.getString("give.agent-registry", d.agentRegistry());
        int queryMax = c.getInt("query.max-limit", d.queryMaxLimit(), 1, 5000);
        return new Settings(items, activators, lines,
                FOLDER.matcher(folder).matches() ? folder : d.itemsFolder(),
                c.getInt("give.max-amount", d.giveMaxAmount(), 1, 2304),
                REGISTRY.matcher(registry).matches() ? registry : d.agentRegistry(),
                queryMax,
                Math.min(queryMax, c.getInt("query.list-default", d.queryListDefault(), 1, 5000)),
                Math.min(queryMax, c.getInt("query.schema-default", d.querySchemaDefault(), 1, 5000)),
                c.getInt("restore.backups-listed", d.backupsListed(), 1, 500));
    }
}
