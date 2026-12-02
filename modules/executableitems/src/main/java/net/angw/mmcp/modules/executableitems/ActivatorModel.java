package net.angw.mmcp.modules.executableitems;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.angw.mmcp.modules.executableitems.MiniCommands.Line;
import net.angw.mmcp.modules.executableitems.MiniCommands.ListKind;
import net.angw.mmcp.modules.executableitems.MiniCommands.Registry;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.Untrusted;

/**
 * An item's activators ({@code activators.<id>} in the item file): what triggers them, cooldown, uses, slots, and their
 * command lists. Builds and edits activators for the WRITE tool from allowlisted lines only, keeps keys it does not
 * model, and tells which existing activators are read-only at the WRITE tier (any line that is not allowlisted, a
 * command list it does not model, or a condition that runs console commands when it fails).
 */
final class ActivatorModel {
    private ActivatorModel() {}

    /**
     * What the installed ExecutableItems says about triggers: every name, the premium-only ones, the loop ones, and which
     * trigger offers which extra command list (target, entity, block, target item).
     */
    record Triggers(Set<String> all, Set<String> premium, Set<String> loop, Map<ListKind, Set<String>> supports) {
        boolean offers(String trigger, ListKind list) {
            return list == ListKind.PLAYER || supports.getOrDefault(list, Set.of()).contains(trigger);
        }
    }

    /**
     * The activator limits config.yml sets: activators per item, the label's and the cooldown message's length, the
     * longest cooldown, uses spent per activation, the LOOP interval range, and what a new activator gets (label, and a
     * cooldown message; an empty one is not shown).
     */
    record Limits(int maxActivators, int maxNameLength, int maxCooldownSeconds, int maxCooldownMessageLength,
                  String defaultCooldownMessage, int maxUsesPerActivation, int minLoopTicks, int maxLoopTicks, String defaultName) {
        /** The built-in limits (the bundled config.yml's values). */
        static final Limits DEFAULTS = new Limits(16, 128, 86_400, 256,
                "&cYou are in cooldown ! &7(&e%time_H%&6H &e%time_M%&6M &e%time_S%&6S&7)", 64, 10, 72_000, "&eActivator");
    }

    /** slots[] names → EI's detailedSlots numbers (-1 is the main hand, 40 the off hand, 36-39 armour). */
    static final Map<String, Integer> SLOT_NAMES = Map.of("main_hand", -1, "off_hand", 40, "feet", 36, "legs", 37, "chest", 38, "head", 39);

    /** Every argument {@link #apply} understands. */
    static final List<String> FIELDS = List.of("trigger", "name", "player_commands", "target_commands", "entity_commands", "block_commands",
            "target_item_commands", "cooldown_seconds", "cooldown_message", "uses_per_activation", "cancel_event", "slots", "loop_ticks");

    static String listArg(ListKind k) {
        return k.id() + "_commands";
    }

    /** The id for a new activator: the one asked for, or the next free activatorN. */
    static String newId(Map<String, Object> activators, String asked) {
        if (asked != null) {
            if (!asked.matches("[A-Za-z0-9_]{1,32}")) throw ToolError.invalid("'activator' must be 1-32 letters, digits or '_'");
            if (activators.containsKey(asked)) throw ToolError.invalid("The item already has an activator '" + asked + "'");
            return asked;
        }
        for (int i = 0; ; i++) if (!activators.containsKey("activator" + i)) return "activator" + i;
    }

    /** The lines of every command list in an activator, classified. Lists are any key ending in Commands except detailedCommands. */
    static Map<ListKind, List<Line>> lists(Registry reg, Map<String, Object> act) {
        Map<ListKind, List<Line>> out = new EnumMap<>(ListKind.class);
        for (ListKind k : ListKind.values()) {
            if (act.get(k.key) instanceof List<?> l && !l.isEmpty()) {
                List<String> lines = new ArrayList<>();
                for (Object o : l) lines.add(String.valueOf(o));
                out.put(k, MiniCommands.classifyAll(reg, k, lines));
            }
        }
        return out;
    }

    /** Command-list keys SCore might run that the model does not know (a later SCore, a legacy 'commands:'). */
    static List<String> unknownCommandKeys(Map<String, Object> act) {
        List<String> out = new ArrayList<>();
        for (String k : act.keySet()) {
            boolean known = k.equals("detailedCommands");
            for (ListKind lk : ListKind.values()) if (lk.key.equals(k)) known = true;
            if (!known && (k.endsWith("Commands") || k.equals("commands")) && act.get(k) instanceof List<?> l && !l.isEmpty()) out.add(k);
        }
        return out;
    }

    /**
     * Why the WRITE tier may not change this activator; empty when it may. Each entry has MMCP's {@code reason} and, as
     * untrusted text, what it is about: the {@code text} of a line (with its {@code list} and {@code line} number) or
     * the {@code key} of a list MMCP does not model.
     */
    static List<Map<String, Object>> readOnlyReasons(Registry reg, Map<String, Object> act) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String k : unknownCommandKeys(act)) out.add(keyReason(k, "a command list MMCP does not model"));
        for (String path : ItemModel.conditionCommandLists(act)) {
            out.add(keyReason(path, "console commands that run when this condition fails; MMCP does not model them"));
        }
        for (Map.Entry<ListKind, List<Line>> e : lists(reg, act).entrySet()) {
            for (MiniCommands.Problem p : MiniCommands.problems(reg.policy(), e.getValue())) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("list", listArg(e.getKey()));
                if (p.line() > 0) m.put("line", p.line());
                if (p.text() != null) m.put("text", Untrusted.wrap("ei_command", p.text()));
                m.put("reason", p.reason());
                out.add(m);
            }
        }
        return out;
    }

    private static Map<String, Object> keyReason(String key, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", Untrusted.wrap("ei_key", key));
        m.put("reason", reason);
        return m;
    }

    /** One {@link #readOnlyReasons} entry in MMCP's words alone (no text from the file), for an error message. */
    static String summary(Map<String, Object> reason) {
        String where = reason.containsKey("list") ? reason.get("list") + (reason.containsKey("line") ? " line " + reason.get("line") : "") + ": " : "";
        return where + reason.get("reason");
    }

    /**
     * Applies the activator fields present in {@code a} to {@code act} (in place; a new activator starts empty). Every
     * line must be allowlisted (by {@code reg}'s policy); everything is checked before the first change.
     */
    static List<String> apply(Map<String, Object> act, Args a, Registry reg, Limits lim, Triggers triggers, boolean premium, boolean creating) {
        Map<String, Object> set = new LinkedHashMap<>();
        String trigger = act.get("option") == null ? null : String.valueOf(act.get("option"));
        if (a.has("trigger")) {
            trigger = a.nonBlank("trigger").toUpperCase(Locale.ROOT);
            if (!triggers.all().contains(trigger)) {
                throw new ToolError(ErrorCode.INVALID_ARGUMENT, "Unknown trigger '" + trigger + "'", "ei_query action=schema section=triggers lists them");
            }
            if (!premium && triggers.premium().contains(trigger)) {
                throw new ToolError(ErrorCode.UNSUPPORTED, "Trigger " + trigger + " needs ExecutableItems Premium");
            }
            set.put("option", trigger);
        } else if (creating) {
            throw ToolError.invalid("'trigger' is required for a new activator (for example PLAYER_RIGHT_CLICK)");
        }
        if (a.has("name")) set.put("name", Checks.shownText("name", a.string("name"), lim.maxNameLength()));

        List<String> problems = new ArrayList<>();
        for (ListKind k : ListKind.values()) {
            String arg = listArg(k);
            if (!a.has(arg)) continue;
            List<String> lines = a.stringList(arg);
            int maxLines = reg.policy().maxLines();
            if (lines.size() > maxLines) throw ToolError.invalid("'" + arg + "' has more than " + maxLines + " lines");
            if (!lines.isEmpty() && trigger != null && !triggers.offers(trigger, k)) {
                throw ToolError.invalid("Trigger " + trigger + " has no " + k.id() + " target, so '" + arg + "' would never run");
            }
            List<Line> classified = MiniCommands.classifyAll(reg, k, lines);
            for (String p : MiniCommands.writeProblems(reg.policy(), classified)) problems.add(arg + ": " + p);
            List<String> stored = new ArrayList<>();
            for (String l : lines) stored.add(l.strip());
            set.put(k.key, stored);
        }
        if (!problems.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("problems", problems);
            throw new ToolError(ErrorCode.FORBIDDEN, "Some command lines cannot be stored at the WRITE tier: " + problems.getFirst(),
                    "Use allowlisted mini-commands (ei_query action=schema section=mini_commands); console commands and other "
                            + "mini-commands need ei_activator_commands (ADMIN)", details);
        }

        Map<String, Object> cooldown = null;
        if (a.has("cooldown_seconds") || a.has("cooldown_message")) {
            cooldown = ItemModel.map(act.get("cooldownFeatures"));
            if (a.has("cooldown_seconds")) {
                cooldown.put("cooldown", Checks.intIn("cooldown_seconds", a.raw().get("cooldown_seconds"), 0, lim.maxCooldownSeconds()));
                cooldown.put("isCooldownInTicks", false);
            }
            if (a.has("cooldown_message")) {
                cooldown.put("cooldownMsg", Checks.shownText("cooldown_message", a.string("cooldown_message"), lim.maxCooldownMessageLength()));
                cooldown.put("displayCooldownMessage", !a.string("cooldown_message").isEmpty());
            } else if (!cooldown.containsKey("cooldownMsg")) {
                cooldown.put("cooldownMsg", lim.defaultCooldownMessage());
                cooldown.put("displayCooldownMessage", !lim.defaultCooldownMessage().isEmpty());
            }
        }
        if (a.has("uses_per_activation")) {
            // EI's usageModification: how the item's remaining uses change per activation (-1 uses one up).
            set.put("usageModification", -Checks.intIn("uses_per_activation", a.raw().get("uses_per_activation"), 0, lim.maxUsesPerActivation()));
        }
        if (a.has("cancel_event")) set.put("cancelEvent", Checks.bool("cancel_event", a.raw().get("cancel_event")));
        if (a.has("slots")) set.put("detailedSlots", slots(a.list("slots")));

        boolean loop = trigger != null && triggers.loop().contains(trigger);
        if (a.has("loop_ticks")) {
            if (!loop) throw ToolError.invalid("'loop_ticks' only applies to a LOOP trigger");
            set.put("delay", Checks.intIn("loop_ticks", a.raw().get("loop_ticks"), lim.minLoopTicks(), Math.max(lim.minLoopTicks(), lim.maxLoopTicks())));
            set.put("delayInTick", true);
        } else if (loop && creating) {
            throw ToolError.invalid("A LOOP activator needs 'loop_ticks' (how often it runs, at least " + lim.minLoopTicks() + " ticks)");
        } else if (loop && a.has("trigger") && !(act.get("delay") instanceof Number)) {
            throw ToolError.invalid("Switching to a LOOP trigger needs 'loop_ticks'");
        }
        if (loop && !a.has("loop_ticks") && act.get("delay") instanceof Number d) {
            boolean ticks = Boolean.TRUE.equals(act.get("delayInTick"));
            if ((ticks ? d.intValue() : d.intValue() * 20) < lim.minLoopTicks()) {
                throw ToolError.invalid("This LOOP activator runs more often than every " + lim.minLoopTicks() + " ticks; set 'loop_ticks'");
            }
        }
        if (creating) {
            set.putIfAbsent("name", lim.defaultName());
            set.putIfAbsent("usageModification", 0);
            set.putIfAbsent("cancelEvent", false);
            set.putIfAbsent("detailedSlots", new ArrayList<>(List.of(-1)));
            set.put("silenceOutput", true);
            if (cooldown == null) {
                cooldown = new LinkedHashMap<>();
                cooldown.put("cooldown", 0);
                cooldown.put("isCooldownInTicks", false);
                cooldown.put("cooldownMsg", lim.defaultCooldownMessage());
                cooldown.put("displayCooldownMessage", !lim.defaultCooldownMessage().isEmpty());
            }
        }
        if (cooldown != null) set.put("cooldownFeatures", cooldown);
        if (set.isEmpty()) throw ToolError.invalid("Nothing to change: give at least one of " + FIELDS);

        // A trigger change can make a kept list unreachable: refuse rather than leave dead lines behind silently.
        if (trigger != null) {
            for (ListKind k : ListKind.values()) {
                Object lines = set.containsKey(k.key) ? set.get(k.key) : act.get(k.key);
                if (lines instanceof List<?> l && !l.isEmpty() && !triggers.offers(trigger, k)) {
                    throw ToolError.invalid("Trigger " + trigger + " has no " + k.id() + " target but the activator has " + listArg(k)
                            + "; clear them (" + listArg(k) + ": []) in the same call");
                }
            }
        }
        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, Object> e : set.entrySet()) {
            if (!e.getValue().equals(act.get(e.getKey()))) changed.add(e.getKey());
            act.put(e.getKey(), e.getValue());
        }
        return changed;
    }

    private static List<Integer> slots(List<Object> raw) {
        if (raw.isEmpty() || raw.size() > 41) throw ToolError.invalid("'slots' needs 1 to 41 entries");
        List<Integer> out = new ArrayList<>();
        for (Object o : raw) {
            int slot;
            if (o instanceof String s && SLOT_NAMES.containsKey(s.toLowerCase(Locale.ROOT))) {
                slot = SLOT_NAMES.get(s.toLowerCase(Locale.ROOT));
            } else if (o instanceof String s && s.matches("[0-9]{1,2}") && Integer.parseInt(s) <= 40) {
                // The schema types slots as strings, so a slot number arrives as "5"; a JSON number is taken too.
                slot = Integer.parseInt(s);
            } else if (o instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) && n.intValue() >= 0 && n.intValue() <= 40) {
                slot = n.intValue();
            }
            else throw ToolError.invalid("'slots' entries are " + SLOT_NAMES.keySet() + " or inventory slot numbers 0-40");
            if (!out.contains(slot)) out.add(slot);
        }
        return out;
    }

    /** One activator as the tools show it: trigger, settings, lines with their classification, and whether WRITE may edit it. */
    static Map<String, Object> view(Registry reg, String id, Map<String, Object> act) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("activator", id);
        m.put("trigger", act.get("option") == null ? null : String.valueOf(act.get("option")));
        if (act.get("name") != null) m.put("name", String.valueOf(act.get("name")));
        Map<String, Object> cd = ItemModel.map(act.get("cooldownFeatures"));
        if (cd.get("cooldown") instanceof Number n && n.doubleValue() > 0) {
            m.put(Boolean.TRUE.equals(cd.get("isCooldownInTicks")) ? "cooldown_ticks" : "cooldown_seconds", n);
        }
        if (act.get("usageModification") instanceof Number n && n.intValue() != 0) m.put("uses_per_activation", -n.intValue());
        if (Boolean.TRUE.equals(act.get("cancelEvent"))) m.put("cancel_event", true);
        if (act.get("detailedSlots") instanceof List<?> l) m.put("slots", l);
        if (act.get("delay") instanceof Number d) m.put(Boolean.TRUE.equals(act.get("delayInTick")) ? "loop_ticks" : "loop_seconds", d);
        Map<String, Object> lists = new LinkedHashMap<>();
        for (Map.Entry<ListKind, List<Line>> e : lists(reg, act).entrySet()) {
            List<Object> lines = new ArrayList<>();
            for (Line l : e.getValue()) {
                Map<String, Object> lm = new LinkedHashMap<>();
                lm.put("line", l.text());
                lm.putAll(l.toMap());
                lines.add(lm);
            }
            lists.put(listArg(e.getKey()), lines);
        }
        m.put("commands", lists);
        List<Map<String, Object>> ro = readOnlyReasons(reg, act);
        m.put("write_tier_editable", ro.isEmpty());
        if (!ro.isEmpty()) m.put("read_only_because", ro);
        List<String> other = new ArrayList<>();
        for (String k : act.keySet()) {
            if (!List.of("option", "name", "cooldownFeatures", "usageModification", "cancelEvent", "detailedSlots", "delay", "delayInTick",
                    "silenceOutput").contains(k) && ListKind.of(k) == null) {
                Object v = act.get(k);
                boolean empty = v == null || Boolean.FALSE.equals(v) || (v instanceof Number n && n.doubleValue() == 0)
                        || (v instanceof String str && str.isEmpty()) || (v instanceof Map<?, ?> mm && mm.isEmpty())
                        || (v instanceof List<?> ll && ll.isEmpty());
                if (!empty) other.add(k);
            }
        }
        if (!other.isEmpty()) m.put("other_settings", other);
        return m;
    }
}
