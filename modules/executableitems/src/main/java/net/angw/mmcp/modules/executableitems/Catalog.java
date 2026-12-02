package net.angw.mmcp.modules.executableitems;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Field and trigger descriptions in MMCP's own words (the official ExecutableItems docs are all rights reserved, so
 * nothing here is copied from them). The live lists come from the installed plugin; these only explain.
 */
final class Catalog {
    private Catalog() {}

    /** The ei_item fields, with the limits {@code lim} (config.yml's items.*) sets. */
    static Map<String, String> itemFields(ItemModel.Limits lim) {
        return ordered(
                "name", "Display name (up to " + lim.maxNameLength() + " characters). & colour codes or MiniMessage colours; no click/insert "
                        + "tags, and no '+++' or '<+'.",
                "lore", "Lore lines (up to " + lim.maxLoreLines() + ", each up to " + lim.maxLoreLineLength() + " characters). Same rules "
                        + "as name. Placeholders such as %player_name% are filled when the item is built.",
                "material", "Item material, e.g. DIAMOND_SWORD.",
                "glow", "Enchantment glint without enchantments.",
                "unbreakable", "The item never loses durability.",
                "disable_stack", "Each copy stays its own stack.",
                "keep_on_death", "The owner keeps the item when they die.",
                "usage", "Uses before the item is used up: -1 unlimited, or 1 to " + lim.maxUsage() + ". Activators spend uses "
                        + "(uses_per_activation).",
                "custom_model_data", "Custom model data number for resource packs.",
                "item_model", "Item model id for resource packs, e.g. minecraft:diamond_sword.",
                "durability", "Custom maximum durability (1 to " + lim.maxDurability() + ").",
                "enchantments", "Object of enchantment -> level (1-" + lim.maxEnchantLevel() + "), e.g. {\"sharpness\": 3}; up to "
                        + lim.maxEnchantments() + " entries. Replaces all enchantments.",
                "attributes", "List of {attribute, amount, operation?=ADD_NUMBER, slot?=HAND} (up to " + lim.maxAttributes() + "; amount "
                        + "within +-" + fmt(lim.maxAttributeAmount()) + "); replaces all attributes. Attribute names as "
                        + "ExecutableItems takes them (e.g. GENERIC_ATTACK_DAMAGE); new items keep their material's vanilla attributes.",
                "hide", "Tooltip parts to hide: enchantments, attributes, unbreakable, potion_effects, usage, dye, armor_trim, destroys, placed_on.");
    }

    /** The ei_activator fields, with the limits {@code lim} (config.yml's activators.*) sets. */
    static Map<String, String> activatorFields(ActivatorModel.Limits lim) {
        return ordered(
                "trigger", "What starts the activator (schema section=triggers), e.g. PLAYER_RIGHT_CLICK.",
                "player_commands", "Lines run for the player who triggered it.",
                "target_commands", "Lines run on the player who was hit or clicked (triggers with a target player).",
                "entity_commands", "Lines run on the entity that was hit or clicked (triggers with a target entity).",
                "block_commands", "Lines run on the block (triggers with a block, e.g. PLAYER_BLOCK_BREAK).",
                "target_item_commands", "Lines run on another item (triggers with a target item).",
                "cooldown_seconds", "Seconds before the same player can trigger it again (0-" + lim.maxCooldownSeconds() + ").",
                "cooldown_message", "Message while cooling down; %time_S% etc. are filled in. Empty hides it.",
                "uses_per_activation", "Uses spent each time (0-" + lim.maxUsesPerActivation() + "); the item disappears when its usage runs out.",
                "cancel_event", "Cancel the event that triggered it (e.g. no block break, no hit damage).",
                "slots", "Where the item must be: main_hand, off_hand, head, chest, legs, feet, or slot numbers 0-40. Default main_hand.",
                "loop_ticks", "LOOP trigger only: run every N ticks (" + lim.minLoopTicks() + "-" + Math.max(lim.minLoopTicks(), lim.maxLoopTicks())
                        + ").",
                "name", "The activator's label in ExecutableItems' editor (up to " + lim.maxNameLength() + " characters).");
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** Short descriptions of common triggers; the full list comes from the server. */
    static final Map<String, String> TRIGGERS = ordered(
            "PLAYER_RIGHT_CLICK", "The holder right-clicks (air or block).",
            "PLAYER_LEFT_CLICK", "The holder left-clicks (air or block).",
            "PLAYER_ALL_CLICK", "Any click by the holder.",
            "PLAYER_CONSUME", "The holder eats or drinks the item.",
            "PLAYER_HIT_ENTITY", "The holder hits a mob or other entity.",
            "PLAYER_HIT_PLAYER", "The holder hits another player.",
            "PLAYER_KILL_ENTITY", "The holder kills a mob.",
            "PLAYER_KILL_PLAYER", "The holder kills a player.",
            "PLAYER_CLICK_ON_ENTITY", "The holder right-clicks an entity.",
            "PLAYER_CLICK_ON_PLAYER", "The holder right-clicks a player.",
            "PLAYER_BLOCK_BREAK", "The holder breaks a block.",
            "PLAYER_BLOCK_PLACE", "The holder places a block.",
            "PLAYER_LAUNCH_PROJECTILE", "The holder shoots or throws a projectile.",
            "PLAYER_CUSTOM_LAUNCH", "A projectile launched by this item's LAUNCH mini-command.",
            "PROJECTILE_HIT_ENTITY", "A projectile from this item hits an entity.",
            "PROJECTILE_HIT_PLAYER", "A projectile from this item hits a player.",
            "PROJECTILE_HIT_BLOCK", "A projectile from this item hits a block.",
            "PLAYER_RECEIVE_HIT_GLOBAL", "The holder takes damage from anything.",
            "PLAYER_EQUIP_THE_EI", "The item is put on as armour.",
            "PLAYER_UNEQUIP_THE_EI", "The item is taken off as armour.",
            "PLAYER_SELECT_THE_EI", "The holder switches to the item in the hotbar.",
            "PLAYER_DESELECT_THE_EI", "The holder switches away from the item.",
            "PLAYER_DROP_THE_EI", "The holder drops the item.",
            "PLAYER_JUMP", "The holder jumps.",
            "PLAYER_ENABLE_SNEAK", "The holder starts sneaking.",
            "PLAYER_ACTIVE_SPRINT", "The holder starts sprinting.",
            "PLAYER_DEATH", "The holder dies.",
            "PLAYER_FISH_FISH", "The holder catches a fish.",
            "LOOP", "Runs on a timer while the item is in one of its slots (premium).",
            "EI_ENTER_IN_THE_PLAYER_INVENTORY", "The item enters an inventory.",
            "EI_LEAVE_THE_PLAYER_INVENTORY", "The item leaves an inventory.");

    private static Map<String, String> ordered(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return java.util.Collections.unmodifiableMap(m);
    }
}
