package net.angw.mmcp.modules.executableitems;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.ToolError;

/**
 * The part of an ExecutableItems item file MMCP edits: appearance and stats. Works on the file's YAML tree (nested maps),
 * changes only the keys it models and keeps every other key as it is, so an edit never drops what the model does not
 * know. Activators are {@link ActivatorModel}'s. No server needed: names that only the server can check (materials,
 * enchantments) go through the {@link Names} given in.
 */
final class ItemModel {
    private ItemModel() {}

    /** Server-side name checks (Material, enchantment and attribute registries); permissive in tests. */
    record Names(Predicate<String> material, Predicate<String> enchantment, Predicate<String> attribute) {
        static final Names ANY = new Names(s -> true, s -> true, s -> true);
    }

    /**
     * The item limits config.yml sets: name and lore-line length, lore lines, enchantments and their level, attributes
     * and their amount (either sign), usage and custom durability.
     */
    record Limits(int maxNameLength, int maxLoreLines, int maxLoreLineLength, int maxEnchantments, int maxEnchantLevel,
                  int maxAttributes, double maxAttributeAmount, int maxUsage, int maxDurability) {
        /** The built-in limits (the bundled config.yml's values). */
        static final Limits DEFAULTS = new Limits(256, 32, 256, 32, 255, 16, 1024, 1_000_000, 1_000_000);
    }

    /** Argument name → YAML key for the simple fields. */
    static final Map<String, String> BOOLEANS = ordered(
            "glow", "glow", "unbreakable", "unbreakable", "disable_stack", "disableStack", "keep_on_death", "keepItemOnDeath");
    /** hide[] values → keys under {@code hiders:}. */
    static final Map<String, String> HIDERS = ordered(
            "enchantments", "hideEnchantments", "attributes", "hideAttributes", "unbreakable", "hideUnbreakable",
            "potion_effects", "hidePotionEffects", "usage", "hideUsage", "dye", "hideDye", "armor_trim", "hideArmorTrim",
            "destroys", "hideDestroys", "placed_on", "hidePlacedOn");
    static final List<String> OPERATIONS = List.of("ADD_NUMBER", "ADD_SCALAR", "MULTIPLY_SCALAR_1");
    static final List<String> SLOTS = List.of("HAND", "OFF_HAND", "HEAD", "CHEST", "LEGS", "FEET", "BODY", "ANY");

    /** Every argument {@link #apply} understands (the tool's schema lists the same). */
    static final List<String> FIELDS = List.of("name", "lore", "material", "glow", "unbreakable", "disable_stack", "keep_on_death",
            "usage", "custom_model_data", "item_model", "durability", "enchantments", "attributes", "hide");

    /** Top-level keys the model reads or writes (the rest are reported as other_keys and left alone). */
    static final Set<String> MODELLED = Set.of("name", "lore", "material", "glow", "unbreakable", "disableStack", "keepItemOnDeath",
            "usage", "customModelData", "itemModel", "durability", "enchantments", "attributes", "hiders", "activators",
            "keepDefaultAttributes", "ignoreKeepDefaultAttributesFeature");

    private static Map<String, String> ordered(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    /** A new item's tree: material and name, and the vanilla damage/armour of its material kept. */
    static Map<String, Object> fresh() {
        Map<String, Object> y = new LinkedHashMap<>();
        y.put("name", "&fNew item");
        y.put("lore", new ArrayList<>());
        y.put("material", "STONE");
        y.put("keepDefaultAttributes", true);
        y.put("ignoreKeepDefaultAttributesFeature", false);
        return y;
    }

    /**
     * A copy of {@code source} for a new item: appearance and stats only (no activators, no first-join gift). Conditions
     * are copied (displayConditions), but without the console commands they run when they fail
     * ({@link #conditionCommandLists}): the clone must not carry command lines nobody checked.
     */
    static Map<String, Object> cloneOf(Map<String, Object> source) {
        Map<String, Object> y = deepCopy(source);
        y.remove("activators");
        y.remove("giveFirstJoinFeatures");
        dropConditionCommandLists(y);
        return y;
    }

    /** What {@link #cloneOf} leaves out of the kept keys: the paths of the console-command lists inside conditions. */
    static List<String> notCloned(Map<String, Object> source) {
        Map<String, Object> y = deepCopy(source);
        y.remove("activators");
        y.remove("giveFirstJoinFeatures");
        return conditionCommandLists(y);
    }

    /**
     * Console commands a condition runs when it fails: SCore keeps them in lists whose key ends in {@code Cmds}
     * ({@code ifSneakingCmds}, {@code placeholderConditionCmds}), anywhere below a conditions key. The dotted paths of
     * the ones that hold lines.
     */
    static List<String> conditionCommandLists(Map<String, Object> tree) {
        List<String> out = new ArrayList<>();
        collectConditionCommandLists(tree, "", out);
        return out;
    }

    private static void collectConditionCommandLists(Object node, String path, List<String> out) {
        if (node instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                String key = String.valueOf(e.getKey());
                String here = path.isEmpty() ? key : path + "." + key;
                if (isConditionCommandList(key, e.getValue())) out.add(here);
                else collectConditionCommandLists(e.getValue(), here, out);
            }
        } else if (node instanceof List<?> l) {
            for (int i = 0; i < l.size(); i++) collectConditionCommandLists(l.get(i), path + "[" + i + "]", out);
        }
    }

    private static boolean isConditionCommandList(String key, Object value) {
        return key.endsWith("Cmds") && value instanceof List<?> l && !l.isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static void dropConditionCommandLists(Object node) {
        if (node instanceof Map<?, ?> m) {
            ((Map<Object, Object>) m).entrySet().removeIf(e -> isConditionCommandList(String.valueOf(e.getKey()), e.getValue()));
            for (Object v : m.values()) dropConditionCommandLists(v);
        } else if (node instanceof List<?> l) {
            for (Object v : l) dropConditionCommandLists(v);
        }
    }

    /**
     * Applies the item fields present in {@code a} to {@code yaml} (in place) and returns what changed. Everything is
     * checked before the first change, so a refusal leaves the tree as it was.
     */
    static List<String> apply(Map<String, Object> yaml, Args a, Names names, Limits lim) {
        Map<String, Object> set = new LinkedHashMap<>();
        if (a.has("name")) set.put("name", Checks.itemName("name", a.string("name"), lim.maxNameLength()));
        if (a.has("lore")) set.put("lore", Checks.shownLines("lore", a.stringList("lore"), lim.maxLoreLines(), lim.maxLoreLineLength()));
        if (a.has("material")) {
            String m = Checks.upperWord("material", a.raw().get("material"), 64).toUpperCase(Locale.ROOT).replaceFirst("^MINECRAFT:", "");
            if (!names.material().test(m)) throw ToolError.invalid("'" + m + "' is not an item material on this server");
            set.put("material", m);
        }
        for (Map.Entry<String, String> b : BOOLEANS.entrySet()) {
            if (a.has(b.getKey())) set.put(b.getValue(), Checks.bool(b.getKey(), a.raw().get(b.getKey())));
        }
        if (a.has("usage")) {
            int u = Checks.intIn("usage", a.raw().get("usage"), -1, lim.maxUsage());
            if (u == 0) throw ToolError.invalid("'usage' is -1 (unlimited) or the number of uses (1 or more)");
            set.put("usage", u);
        }
        if (a.has("custom_model_data")) set.put("customModelData", Checks.intIn("custom_model_data", a.raw().get("custom_model_data"), 0, 16_777_215));
        if (a.has("item_model")) {
            Object v = a.raw().get("item_model");
            if (!(v instanceof String s) || !s.matches("[a-z0-9_.\\-]+:[a-z0-9_./\\-]+") || s.length() > 128) {
                throw ToolError.invalid("'item_model' must be a namespaced id such as minecraft:diamond_sword");
            }
            set.put("itemModel", s);
        }
        if (a.has("durability")) set.put("durability", Checks.intIn("durability", a.raw().get("durability"), 1, lim.maxDurability()));
        if (a.has("enchantments")) set.put("enchantments", enchantments(a.object("enchantments"), names, lim));
        if (a.has("attributes")) set.put("attributes", attributes(a.objectList("attributes"), names, lim));
        Map<String, Object> hiders = null;
        if (a.has("hide")) {
            Set<String> hide = new LinkedHashSet<>();
            for (String h : a.stringList("hide")) {
                String k = h.toLowerCase(Locale.ROOT);
                if (!HIDERS.containsKey(k)) throw ToolError.invalid("'hide' values are " + HIDERS.keySet() + " (got '" + h + "')");
                hide.add(k);
            }
            hiders = map(yaml.get("hiders"));
            for (Map.Entry<String, String> e : HIDERS.entrySet()) hiders.put(e.getValue(), hide.contains(e.getKey()));
        }
        if (set.isEmpty() && hiders == null) throw ToolError.invalid("Nothing to change: give at least one of " + FIELDS);

        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, Object> e : set.entrySet()) {
            if (!e.getValue().equals(yaml.get(e.getKey()))) changed.add(e.getKey());
            yaml.put(e.getKey(), e.getValue());
        }
        if (hiders != null) {
            if (!hiders.equals(yaml.get("hiders"))) changed.add("hiders");
            yaml.put("hiders", hiders);
        }
        return changed;
    }

    private static Map<String, Object> enchantments(Args e, Names names, Limits lim) {
        if (e.raw().size() > lim.maxEnchantments()) throw ToolError.invalid("'enchantments' has more than " + lim.maxEnchantments() + " entries");
        Map<String, Object> out = new LinkedHashMap<>();
        int i = 0;
        for (Map.Entry<String, Object> en : e.raw().entrySet()) {
            String name = Checks.upperWord("enchantments key", en.getKey(), 64).toLowerCase(Locale.ROOT).replaceFirst("^minecraft:", "");
            if (!names.enchantment().test(name)) throw ToolError.invalid("'" + name + "' is not an enchantment on this server");
            int level = Checks.intIn("enchantments." + name, en.getValue(), 1, lim.maxEnchantLevel());
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("enchantment", name);
            one.put("level", level);
            out.put("enchantment" + i++, one);
        }
        return out;
    }

    private static Map<String, Object> attributes(List<Args> list, Names names, Limits lim) {
        if (list.size() > lim.maxAttributes()) throw ToolError.invalid("'attributes' has more than " + lim.maxAttributes() + " entries");
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < list.size(); i++) {
            Args at = list.get(i);
            String where = "attributes[" + i + "]";
            String attr = Checks.upperWord(where + ".attribute", at.raw().get("attribute"), 64).toUpperCase(Locale.ROOT);
            if (!names.attribute().test(attr)) throw ToolError.invalid(where + ": '" + attr + "' is not an attribute on this server");
            double amount = Checks.numberIn(where + ".amount", at.raw().get("amount"), -lim.maxAttributeAmount(), lim.maxAttributeAmount());
            String op = at.optString("operation", "ADD_NUMBER").toUpperCase(Locale.ROOT);
            if (!OPERATIONS.contains(op)) throw ToolError.invalid(where + ".operation must be one of " + OPERATIONS);
            String slot = at.optString("slot", "HAND").toUpperCase(Locale.ROOT);
            if (!SLOTS.contains(slot)) throw ToolError.invalid(where + ".slot must be one of " + SLOTS);
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("attribute", attr);
            one.put("operation", op);
            one.put("amount", amount);
            one.put("slot", slot);
            one.put("uuid", UUID.randomUUID().toString());
            out.put("attribute" + i, one);
        }
        return out;
    }

    /** The modelled fields of a tree, in the tool's argument names. Text stays raw; the tool wraps it as untrusted. */
    static Map<String, Object> view(Map<String, Object> yaml) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (yaml.get("name") != null) m.put("name", String.valueOf(yaml.get("name")));
        if (yaml.get("lore") instanceof List<?> l) {
            List<String> lore = new ArrayList<>();
            for (Object o : l) lore.add(String.valueOf(o));
            m.put("lore", lore);
        }
        if (yaml.get("material") != null) m.put("material", String.valueOf(yaml.get("material")));
        for (Map.Entry<String, String> b : BOOLEANS.entrySet()) {
            if (yaml.get(b.getValue()) instanceof Boolean v) m.put(b.getKey(), v);
        }
        if (yaml.get("usage") instanceof Number n) m.put("usage", n.intValue());
        if (yaml.get("customModelData") != null && !String.valueOf(yaml.get("customModelData")).isBlank()) {
            m.put("custom_model_data", yaml.get("customModelData"));
        }
        if (yaml.get("itemModel") != null && !String.valueOf(yaml.get("itemModel")).isBlank()) m.put("item_model", String.valueOf(yaml.get("itemModel")));
        if (yaml.get("durability") instanceof Number n) m.put("durability", n.intValue());
        Map<String, Object> ench = new LinkedHashMap<>();
        for (Object o : map(yaml.get("enchantments")).values()) {
            Map<String, Object> e = map(o);
            if (e.get("enchantment") != null) ench.put(String.valueOf(e.get("enchantment")).toLowerCase(Locale.ROOT), e.get("level"));
        }
        if (!ench.isEmpty()) m.put("enchantments", ench);
        List<Object> attrs = new ArrayList<>();
        for (Object o : map(yaml.get("attributes")).values()) {
            Map<String, Object> e = map(o);
            Map<String, Object> at = new LinkedHashMap<>();
            for (String k : List.of("attribute", "amount", "operation", "slot")) if (e.get(k) != null) at.put(k, e.get(k));
            if (!at.isEmpty()) attrs.add(at);
        }
        if (!attrs.isEmpty()) m.put("attributes", attrs);
        List<String> hide = new ArrayList<>();
        Map<String, Object> hiders = map(yaml.get("hiders"));
        for (Map.Entry<String, String> e : HIDERS.entrySet()) if (Boolean.TRUE.equals(hiders.get(e.getValue()))) hide.add(e.getKey());
        if (!hide.isEmpty()) m.put("hide", hide);
        return m;
    }

    /** Top-level keys the model leaves alone (kept on every edit). */
    static List<String> otherKeys(Map<String, Object> yaml) {
        List<String> out = new ArrayList<>();
        for (String k : yaml.keySet()) if (!MODELLED.contains(k)) out.add(k);
        return out;
    }

    // ---- tree helpers --------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) {
        if (o instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
            return out;
        }
        return new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> deepCopy(Map<String, Object> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : m.entrySet()) out.put(e.getKey(), copyValue(e.getValue()));
        return out;
    }

    private static Object copyValue(Object v) {
        if (v instanceof Map<?, ?> mm) return deepCopy(map(mm));
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>();
            for (Object o : l) out.add(copyValue(o));
            return out;
        }
        return v;
    }
}
