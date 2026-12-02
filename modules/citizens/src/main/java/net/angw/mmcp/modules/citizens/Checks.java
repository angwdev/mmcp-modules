package net.angw.mmcp.modules.citizens;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;

/**
 * Argument checks that need no server: text that players will see, shop prices, who a click command runs as, and
 * Citizens' flat data keys. Kept apart from the tools so it can be unit-tested.
 */
final class Checks {
    private Checks() {}

    private static final Set<String> COLOURS = Set.of("black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold",
            "gray", "grey", "dark_gray", "dark_grey", "blue", "green", "aqua", "red", "light_purple", "yellow", "white");
    private static final Set<String> COLOUR_TAGS = Set.of("color", "colour", "c");
    private static final Set<String> DECORATIONS = Set.of("bold", "b", "italic", "i", "em", "underlined", "u", "strikethrough", "st",
            "obfuscated", "obf");
    private static final Set<String> SPAN_TAGS = Set.of("gradient", "transition", "rainbow");
    private static final Set<String> PLAIN_TAGS = Set.of("reset", "br", "newline");
    /** Citizens' own short colours (its Messaging turns <a>, <e>, <c> into green, yellow, red before MiniMessage). */
    private static final Set<String> CITIZENS_SHORT = Set.of("a", "e", "c");
    /** What Citizens fills in before MiniMessage reads the text; accepted as whole tokens only. */
    private static final Set<String> PLACEHOLDERS = Set.of("id", "npc", "owner", "p", "player", "player_uuid", "random_player",
            "random_world_player", "random_npc", "random_npc_id", "nearest_npc_id", "nearest_player", "world");
    private static final Pattern HEX_COLOUR = Pattern.compile("#[0-9a-f]{6}");
    private static final Pattern PHASE = Pattern.compile("-?[0-9]+(\\.[0-9]+)?");
    private static final Pattern RAINBOW_ARG = Pattern.compile("!?[0-9]*");
    private static final String TAG_HINT = "Allowed tags: colours (<red>, <#ff8800>, <color:red>), <bold>, <italic>, <underlined>, "
            + "<strikethrough>, <obfuscated>, <reset>, <gradient:red:blue>, <rainbow>, <transition:red:blue:0.5>, <br>, and Citizens "
            + "placeholders such as <p> and <npc>. A literal '<' cannot be written: MiniMessage's \\< escape is not accepted here, "
            + "because Citizens fills in placeholders first and that can turn an escaped '<' back into a tag. Click, hover and "
            + "insertion tags are never accepted.";

    /**
     * Text a player will see (NPC names, hologram and speech lines, shop titles). Citizens renders MiniMessage, and a
     * {@code <click:run_command:...>} line becomes a button that runs a command as whoever clicks, so only a fixed set of
     * tags is accepted: every {@code <} must start a complete tag from that set. The text is checked lower-cased with
     * {@link Locale#ROOT}, as MiniMessage reads tag names (U+212A lower-cases to {@code k}). Citizens fills in its
     * placeholders before MiniMessage parses, so a tag could otherwise be put together from two fields that each look
     * harmless ({@code <cl<npc>:run_command:...>} and an NPC named {@code ick}); with whole tags only, no field can hold
     * or complete a part of a tag.
     */
    static String shownText(String field, String s, int max) {
        if (s == null) throw ToolError.invalid("'" + field + "' is required");
        if (s.length() > max) throw ToolError.invalid("'" + field + "' is longer than " + max + " characters");
        String low = s.toLowerCase(Locale.ROOT);
        for (int i = low.indexOf('<'); i >= 0; ) {
            int end = low.indexOf('>', i);
            if (end < 0) {
                throw new ToolError(ErrorCode.FORBIDDEN, "'" + field + "' has a '<' that is not a complete tag", TAG_HINT);
            }
            String body = low.substring(i + 1, end);
            if (!allowedTag(body)) {
                throw new ToolError(ErrorCode.FORBIDDEN, "'" + field + "' has a '<' that does not start an allowed tag: <"
                        + (body.length() > 40 ? body.substring(0, 40) + "..." : body) + ">", TAG_HINT);
            }
            i = low.indexOf('<', end + 1);
        }
        if (low.contains("clickevent") || low.contains("click_event")) {
            throw new ToolError(ErrorCode.FORBIDDEN, "'" + field + "' contains a JSON click event",
                    "Shown text may not carry click actions; plain text and the colour and style tags are fine");
        }
        if (s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) throw ToolError.invalid("'" + field + "' must be one line (use <br> in speech text)");
        return s;
    }

    /** {@code body} is the lower-cased text between {@code <} and {@code >}: {@code [/]name[:arg...]}, nothing else. */
    private static boolean allowedTag(String body) {
        boolean closing = body.startsWith("/");
        String[] parts = (closing ? body.substring(1) : body).split(":", -1);
        String name = parts[0];
        int args = parts.length - 1;
        if (closing) return args == 0 && (colour(name) || CITIZENS_SHORT.contains(name) || COLOUR_TAGS.contains(name) || DECORATIONS.contains(name) || SPAN_TAGS.contains(name));
        if (CITIZENS_SHORT.contains(name) && args == 0) return true; // <c> alone is Citizens' red; <c:blue> is MiniMessage's
        if (PLACEHOLDERS.contains(name) || PLAIN_TAGS.contains(name) || colour(name)) return args == 0;
        if (COLOUR_TAGS.contains(name)) return args == 1 && colour(parts[1]);
        if (DECORATIONS.contains(name)) return args == 0 || (args == 1 && (parts[1].equals("true") || parts[1].equals("false")));
        if (name.startsWith("!") && DECORATIONS.contains(name.substring(1))) return args == 0;
        if (name.equals("rainbow")) return args == 0 || (args == 1 && RAINBOW_ARG.matcher(parts[1]).matches());
        if (name.equals("gradient") || name.equals("transition")) {
            for (int i = 1; i < parts.length; i++) {
                if (!colour(parts[i]) && !PHASE.matcher(parts[i]).matches()) return false;
            }
            return true;
        }
        return false;
    }

    private static boolean colour(String s) {
        return COLOURS.contains(s) || HEX_COLOUR.matcher(s).matches();
    }

    static List<String> shownLines(String field, List<String> lines, int maxLines, int maxLen) {
        if (lines.size() > maxLines) throw ToolError.invalid("'" + field + "' has more than " + maxLines + " lines");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) out.add(shownText(field + "[" + i + "]", lines.get(i), maxLen));
        return out;
    }

    /** One side of a shop trade: what a player pays (cost) or gets (result). */
    sealed interface Price permits ItemPrice, MoneyPrice, LevelsPrice {}

    record ItemPrice(String item, int amount) implements Price {}

    record MoneyPrice(double amount) implements Price {}

    record LevelsPrice(int levels) implements Price {}

    /**
     * The most a shop price may hold: entries per cost or result list, items per item entry, money and XP levels
     * (shops.* in the module's config.yml).
     */
    record PriceLimits(int maxEntries, int maxItemAmount, double maxMoney, int maxLevels) {
        static final PriceLimits DEFAULTS = new PriceLimits(8, 64 * 9, 1_000_000_000d, 10_000);
    }

    /** Parses a cost or result list: each entry has exactly one of item (+amount), money or levels (XP levels). */
    static List<Price> prices(String field, List<Args> entries, PriceLimits limits) {
        if (entries.size() > limits.maxEntries()) throw ToolError.invalid("'" + field + "' has more than " + limits.maxEntries() + " entries");
        List<Price> out = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            Args e = entries.get(i);
            String where = field + "[" + i + "]";
            int kinds = (e.has("item") ? 1 : 0) + (e.has("money") ? 1 : 0) + (e.has("levels") ? 1 : 0);
            if (kinds != 1) throw ToolError.invalid(where + " needs exactly one of item, money or levels");
            if (e.has("item")) {
                String item = e.nonBlank("item");
                int amount = e.optInt("amount", 1);
                if (amount < 1 || amount > limits.maxItemAmount()) {
                    throw ToolError.invalid(where + ".amount must be between 1 and " + limits.maxItemAmount());
                }
                out.add(new ItemPrice(item, amount));
            } else if (e.has("money")) {
                if (e.has("amount")) throw ToolError.invalid(where + ": 'amount' goes with item only; put the sum in money");
                // Rounded to cents first: 0.001 would pass "above 0" and then be stored as 0.
                double m = Math.round(e.number("money") * 100) / 100d;
                if (!(m > 0) || m > limits.maxMoney()) {
                    throw ToolError.invalid(where + ".money must be at least 0.01 and at most " + num(limits.maxMoney()));
                }
                out.add(new MoneyPrice(m));
            } else {
                if (e.has("amount")) throw ToolError.invalid(where + ": 'amount' goes with item only; put the count in levels");
                int lv = e.integer("levels");
                if (lv < 1 || lv > limits.maxLevels()) throw ToolError.invalid(where + ".levels must be between 1 and " + limits.maxLevels());
                out.add(new LevelsPrice(lv));
            }
        }
        return out;
    }

    /** {@code name}'s number, or {@code def} when it is absent; INVALID_ARGUMENT outside {@code [min, max]}. */
    static double numberIn(Args a, String name, double def, double min, double max) {
        double v = a.optDouble(name, def);
        if (!(v >= min && v <= max)) {
            throw ToolError.invalid("'" + name + "' must be between " + num(min) + " and " + num(max) + " (got " + num(v) + ")");
        }
        return v;
    }

    /** A limit for a message: whole numbers without a decimal point. */
    static String num(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** A Citizens trader (villager trade screen) shows only item costs, at most two stacks. */
    static void traderCost(List<Price> cost) {
        if (cost.isEmpty()) throw ToolError.invalid("A trader shop item needs an item cost");
        for (Price p : cost) {
            if (!(p instanceof ItemPrice)) {
                throw ToolError.invalid("A trader shop can only take items as cost (the villager trade screen has no money or XP); "
                        + "use shop type 'default' for money or level prices");
            }
        }
        if (cost.size() > 2) throw ToolError.invalid("A trader shop item takes at most two cost items");
    }

    /** Inventory size of a Citizens shop type (mirrors ShopTrait.ShopType in Citizens 2.0.44). */
    static int shopSize(String type) {
        return switch (type) {
            case "chest_1x9" -> 9;
            case "chest_2x9" -> 18;
            case "chest_3x9" -> 27;
            case "chest_4x9" -> 36;
            default -> 45; // default, trader
        };
    }

    /** Slots the shop viewer uses for page buttons and the editor (previous, edit, next). */
    static List<Integer> reservedSlots(String type) {
        if (type.equals("chest_1x9")) return List.of(7, 6, 8);
        int size = shopSize(type);
        return List.of(size - 6, size - 5, size - 4);
    }

    /** A slot an item may go in; trader shops ignore slots (the trade list is in page and slot order). */
    static void shopSlot(String type, int slot) {
        int size = shopSize(type);
        if (slot < 0 || slot >= size) throw ToolError.invalid("slot must be between 0 and " + (size - 1) + " for shop type " + type);
        if (!type.equals("trader") && reservedSlots(type).contains(slot)) {
            throw ToolError.invalid("slot " + slot + " holds the page buttons in a " + type + " shop; reserved: " + reservedSlots(type));
        }
    }

    /** Who a click command runs as. {@code server} and {@code op} count as server power for the command policy. */
    enum RunAs {
        PLAYER(true, false), OP(true, true), SERVER(false, false);

        final boolean player;
        final boolean op;

        RunAs(boolean player, boolean op) {
            this.player = player;
            this.op = op;
        }

        boolean asServer() {
            return this != PLAYER;
        }

        static RunAs of(String s) {
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ToolError.invalid("'as' must be one of player, op, server (got '" + s + "')");
            }
        }

        static RunAs of(boolean player, boolean op) {
            if (!player) return SERVER;
            return op ? OP : PLAYER;
        }

        String describe() {
            return switch (this) {
                case PLAYER -> "as the clicking player, with their own permissions";
                case OP -> "as the clicking player with operator rights for that command";
                case SERVER -> "as the server console";
            };
        }
    }

    /** A click command line as Citizens stores it: no leading slash; Citizens fills in <p> and other placeholders. */
    static String commandLine(String s, int maxLength) {
        String line = s == null ? "" : s.trim();
        while (line.startsWith("/")) line = line.substring(1).trim();
        if (line.isEmpty()) throw ToolError.invalid("'command' must not be blank");
        if (line.length() > maxLength) throw ToolError.invalid("'command' is longer than " + maxLength + " characters");
        return line;
    }

    /** Citizens placeholders that become one safe word at click time, by what stands in for them in the policy check. */
    private static final Pattern PLAYER_NAME = Pattern.compile("(?i)<(p|player|random_player|nearest_player)>|%player%");
    private static final Pattern NPC_ID = Pattern.compile("(?i)<(id|random_npc_id|nearest_npc_id)>");
    private static final Pattern PLAYER_UUID = Pattern.compile("(?i)<player_uuid>");
    /** NPC names, owner names and world names are free text, and {@code random_world_player} can pick a player-type NPC. */
    private static final Pattern FREE_TEXT = Pattern.compile("(?i)<(npc|owner|random_npc|random_world_player|world)>");
    private static final Pattern PERCENT = Pattern.compile("%[^%]+%");

    /**
     * The line MMCP's command policy has to judge for a stored click command. Citizens fills in placeholders when a
     * player clicks, long after the check: ones that become a single safe word ({@code <p>}, {@code <id>},
     * {@code <player_uuid>}) get a stand-in here; ones that become free text ({@code <npc>} is the NPC's name, which
     * {@code npc_edit rename} can change at any time) and PlaceholderAPI's {@code %...%} are refused, because their value
     * could supply the command itself, or a {@code run} for an {@code execute} line, after the check.
     */
    static String commandProbe(String line) {
        Matcher free = FREE_TEXT.matcher(line);
        if (free.find()) {
            throw new ToolError(ErrorCode.FORBIDDEN, "'command' uses the placeholder " + free.group() + ", which Citizens replaces "
                    + "with free text when a player clicks, so the command that would run cannot be checked now",
                    "Use <p> (the clicker's name), <id> (the NPC's id) or <player_uuid>, or write the text out");
        }
        String probe = PLAYER_NAME.matcher(line).replaceAll("Player");
        probe = NPC_ID.matcher(probe).replaceAll("0");
        probe = PLAYER_UUID.matcher(probe).replaceAll("00000000-0000-0000-0000-000000000000");
        Matcher percent = PERCENT.matcher(probe);
        if (percent.find()) {
            throw new ToolError(ErrorCode.FORBIDDEN, "'command' has a %...% placeholder (" + percent.group() + "), which PlaceholderAPI "
                    + "would fill in when a player clicks, so the command that would run cannot be checked now",
                    "Only %player% is accepted; a line may hold at most one other '%'");
        }
        return probe;
    }

    /**
     * Citizens' {@code DataKey.getValuesDeep()} gives dotted keys ({@code commands.0.command}); this nests them so a
     * client sees {@code commands: {0: {command: ...}}}. Values that are already maps are nested as well.
     */
    static Map<String, Object> nest(Map<String, Object> flat) {
        Map<String, Object> root = new TreeMap<>(Checks::compareKeys);
        for (Map.Entry<String, Object> e : flat.entrySet()) put(root, e.getKey(), e.getValue());
        return root;
    }

    @SuppressWarnings("unchecked")
    private static void put(Map<String, Object> root, String dotted, Object value) {
        if (value instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) put(root, dotted + "." + e.getKey(), e.getValue());
            return;
        }
        String[] parts = dotted.split("\\.");
        Map<String, Object> at = root;
        for (int i = 0; i < parts.length - 1; i++) {
            Object next = at.get(parts[i]);
            if (!(next instanceof Map<?, ?>)) {
                next = new TreeMap<String, Object>(Checks::compareKeys);
                at.put(parts[i], next);
            }
            at = (Map<String, Object>) next;
        }
        at.put(parts[parts.length - 1], value);
    }

    /** Numeric keys in number order (0, 1, 2, 10), others alphabetically after them. */
    private static int compareKeys(String a, String b) {
        boolean na = a.chars().allMatch(Character::isDigit) && !a.isEmpty() && a.length() < 10;
        boolean nb = b.chars().allMatch(Character::isDigit) && !b.isEmpty() && b.length() < 10;
        if (na && nb) return Integer.compare(Integer.parseInt(a), Integer.parseInt(b));
        if (na != nb) return na ? -1 : 1;
        return a.compareTo(b);
    }

    /** A plain ordered copy, for results. */
    static Map<String, Object> ordered(Map<String, Object> m) {
        return new LinkedHashMap<>(m);
    }
}
