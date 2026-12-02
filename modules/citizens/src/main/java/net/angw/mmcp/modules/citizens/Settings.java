package net.angw.mmcp.modules.citizens;

import java.util.List;
import net.angw.mmcp.api.AddonConfig;

/**
 * The module's {@code config.yml} (plugins/MMCP-Citizens/config.yml). Every value is read when it is used, so
 * {@code /mmcp reload} applies without a restart; the defaults here are the module's behaviour before the file existed
 * and match the bundled config.yml.
 */
final class Settings {
    private final AddonConfig c;

    Settings(AddonConfig c) {
        this.c = c;
    }

    // ---- npc_query -----------------------------------------------------------------------------------------------

    int listMaxLimit() {
        return c.getInt("query.max-limit", 500, 1, 10_000);
    }

    /** Never above {@link #listMaxLimit()}, so a call without a limit always passes. */
    int listDefaultLimit() {
        return Math.min(c.getInt("query.default-limit", 100, 1, 10_000), listMaxLimit());
    }

    double nearMaxRadius() {
        return c.getDouble("query.max-radius", 512, 1, 4096);
    }

    double nearDefaultRadius() {
        return Math.min(c.getDouble("query.default-radius", 32, 1, 4096), nearMaxRadius());
    }

    int backupsListed() {
        return c.getInt("query.backups-listed", 50, 1, 10_000);
    }

    // ---- shown text ------------------------------------------------------------------------------------------------

    int nameMaxLength() {
        return c.getInt("text.max-name-length", 64, 1, 256);
    }

    int maxLines() {
        return c.getInt("text.max-lines", 16, 1, 256);
    }

    int lineMaxLength() {
        return c.getInt("text.max-line-length", 256, 1, 4096);
    }

    double maxTalkRange() {
        return c.getDouble("text.max-talk-range", 32, 1, 256);
    }

    // ---- waypoints -------------------------------------------------------------------------------------------------

    int maxWaypoints() {
        return c.getInt("waypoints.max-points", 64, 1, 1024);
    }

    double maxLeg() {
        return c.getDouble("waypoints.max-leg", 128, 1, 1024);
    }

    int wanderMaxX() {
        return c.getInt("waypoints.wander-max-x-range", 64, 1, 1024);
    }

    int wanderDefaultX() {
        return Math.min(c.getInt("waypoints.wander-default-x-range", 10, 1, 1024), wanderMaxX());
    }

    int wanderMaxY() {
        return c.getInt("waypoints.wander-max-y-range", 16, 1, 256);
    }

    int wanderDefaultY() {
        return Math.min(c.getInt("waypoints.wander-default-y-range", 2, 1, 256), wanderMaxY());
    }

    // ---- npc_create templates --------------------------------------------------------------------------------------

    /** {@code template} as npc_create names it (shopkeeper, guard, greeter, quest_giver). */
    boolean templateLookClose(String template) {
        return c.getBoolean("templates." + key(template) + ".look-close", true);
    }

    /** For shopkeeper, greeter and quest_giver; the guard template leaves Citizens' own setting alone. */
    boolean templateProtected(String template) {
        return c.getBoolean("templates." + key(template) + ".protected", true);
    }

    List<String> greeterLines() {
        return c.getStringList("templates.greeter.lines", List.of("Welcome!"));
    }

    List<String> questGiverLines() {
        return c.getStringList("templates.quest-giver.lines", List.of("I have a task for you."));
    }

    /** Hologram line above a quest giver's name; empty for none. */
    String questGiverMarker() {
        return c.getString("templates.quest-giver.marker", "<yellow><bold>!");
    }

    private static String key(String template) {
        return template.replace('_', '-');
    }

    // ---- npc_shop --------------------------------------------------------------------------------------------------

    int shopMaxPages() {
        return c.getInt("shops.max-pages", 10, 1, 1000);
    }

    Checks.PriceLimits priceLimits() {
        Checks.PriceLimits d = Checks.PriceLimits.DEFAULTS;
        return new Checks.PriceLimits(
                c.getInt("shops.max-price-entries", d.maxEntries(), 1, 64),
                c.getInt("shops.max-item-amount", d.maxItemAmount(), 1, 100_000),
                c.getDouble("shops.max-money", d.maxMoney(), 0.01, 1e15),
                c.getInt("shops.max-levels", d.maxLevels(), 1, 1_000_000));
    }

    int shopMaxPurchaseLimit() {
        return c.getInt("shops.max-purchase-limit", 100_000, 1, Integer.MAX_VALUE);
    }

    int shopTitleMaxLength() {
        return c.getInt("shops.max-title-length", 64, 1, 256);
    }

    int shopItemNameMaxLength() {
        return c.getInt("shops.max-item-name-length", 64, 1, 256);
    }

    int shopMaxLoreLines() {
        return c.getInt("shops.max-lore-lines", 8, 1, 64);
    }

    int shopLoreLineMaxLength() {
        return c.getInt("shops.max-lore-line-length", 128, 1, 1024);
    }

    // ---- npc_commands ----------------------------------------------------------------------------------------------

    int commandMaxLength() {
        return c.getInt("click-commands.max-command-length", 512, 16, 32_000);
    }

    int commandMaxCooldownSeconds() {
        return c.getInt("click-commands.max-cooldown-seconds", 31_536_000, 1, Integer.MAX_VALUE);
    }

    int commandMaxDelayTicks() {
        return c.getInt("click-commands.max-delay-ticks", 72_000, 1, 1_728_000);
    }

    double commandMaxCost() {
        return c.getDouble("click-commands.max-cost", 1_000_000_000d, 0.01, 1e15);
    }
}
