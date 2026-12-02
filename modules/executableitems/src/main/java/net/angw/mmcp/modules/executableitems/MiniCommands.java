package net.angw.mmcp.modules.executableitems;

import net.angw.mmcp.api.Untrusted;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Classifies the command lines of an ExecutableItems activator the way SCore will run them, without a server.
 *
 * <p>SCore treats a line as one of its own mini-commands when it starts with a registered name (longest match,
 * case-insensitive, for the command list it is in); every other line runs as a console command
 * ({@code Bukkit.dispatchCommand(console, ...)}) after placeholders are filled. Some words act anywhere in a line
 * ({@code +++} splits it, {@code //} turns the rest into a message, {@code LOOP END} or {@code RANDOM END} end a block,
 * {@code FOR [} expands it). So a line that MMCP stores from a WRITE tool must be exactly one allowlisted mini-command
 * or a strict delay, loop or random directive; anything else needs the ADMIN tool and MMCP's command policy.
 */
final class MiniCommands {
    private MiniCommands() {}

    /** An activator's command lists, the YAML key each lives under, and SCore's manager for it. */
    enum ListKind {
        PLAYER("playerCommands", "player"),
        TARGET("targetCommands", "player"),
        ENTITY("entityCommands", "entity"),
        BLOCK("blockCommands", "block"),
        TARGET_ITEM("targetItemCommands", "target_item");

        final String key;
        /** Which registry the list resolves names in (target commands run as player commands on the target). */
        final String registry;

        ListKind(String key, String registry) {
            this.key = key;
            this.registry = registry;
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        static ListKind of(String id) {
            for (ListKind k : values()) if (k.id().equals(id) || k.key.equals(id)) return k;
            return null;
        }

        static List<String> ids() {
            List<String> out = new ArrayList<>();
            for (ListKind k : values()) out.add(k.id());
            return out;
        }
    }

    /** One registered mini-command: its names (the first is the canonical one) and whether it runs nested lines. */
    record Cmd(List<String> names, boolean runsCommands) {
        String canonical() {
            return names.getFirst();
        }
    }

    /**
     * The mini-commands SCore knows, per command list, and the {@link Policy} lines are judged by. Built from the running
     * SCore (with the policy read from config.yml at each use), or from a fixture in tests (with {@link Policy#DEFAULTS}).
     */
    record Registry(Map<ListKind, List<Cmd>> commands, Policy policy) {
        List<Cmd> of(ListKind k) {
            return commands.getOrDefault(k, List.of());
        }

        /** {@code registries}: "player", "entity", "block", "target_item" → that manager's commands. */
        static Registry of(Map<String, List<Cmd>> registries) {
            Map<ListKind, List<Cmd>> m = new EnumMap<>(ListKind.class);
            for (ListKind k : ListKind.values()) m.put(k, List.copyOf(registries.getOrDefault(k.registry, List.of())));
            return new Registry(m, Policy.DEFAULTS);
        }

        Registry withPolicy(Policy p) {
            return p.equals(policy) ? this : new Registry(commands, p);
        }
    }

    /**
     * MMCP's WRITE rules for activator lines: the allowlist, the caps on amounts (by mini-command name), the longest
     * delay, the largest loop count, how many lines a list and how many characters a line may have at WRITE, and the
     * longest line that is classified at all.
     */
    record Policy(Set<String> allowed, Map<String, Double> caps, int maxDelayTicks, int maxLoop, int maxLines, int maxLineLength,
                  int maxClassifyLength) {
        /** The built-in policy (the bundled config.yml's values). */
        static final Policy DEFAULTS = new Policy(ALLOWED, CAPS, 72_000, 100, 64, 512, 8192);
    }

    enum Verdict {
        /** A mini-command on MMCP's WRITE allowlist, with arguments inside the caps. */
        ALLOWED,
        /** A delay, loop or random directive in its strict form. */
        DIRECTIVE,
        /** Any other mini-command: not on the WRITE allowlist. */
        DENIED,
        /** A mini-command that runs nested command lines (SUDO, AROUND, IF...). */
        RUNNER,
        /** Not a mini-command: SCore runs it as a console command. */
        CONSOLE,
        /** Syntax SCore would split, rewrite or misread, so the stored line is not what it looks like. */
        BAD_SYNTAX
    }

    /**
     * A command a mini-command hands to the server itself when it runs, outside SCore's nested-line handling.
     *
     * @param line     the command as the policy must see it (placeholders still in it)
     * @param asServer true when the console runs it, false when the player does
     * @param problem  why it cannot be checked at all (null when it can)
     */
    record Dispatch(String line, boolean asServer, String problem) {}

    /**
     * @param command    the mini-command's canonical name, the console command's root, or the directive
     * @param reason     why it is not ALLOWED/DIRECTIVE (null when it is)
     * @param nested     for SUDO and SUDO_OP: the command line they run
     * @param dispatches for CHAT and the block-setting mini-commands: what they may run as the player or the console
     */
    record Line(String text, Verdict verdict, String command, String reason, String nested, List<Dispatch> dispatches) {
        Line(String text, Verdict verdict, String command, String reason, String nested) {
            this(text, verdict, command, reason, nested, List.of());
        }

        boolean writable() {
            return verdict == Verdict.ALLOWED || verdict == Verdict.DIRECTIVE;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", switch (verdict) {
                case ALLOWED, DENIED, RUNNER -> "mini_command";
                case DIRECTIVE -> "directive";
                case CONSOLE -> "console_command";
                case BAD_SYNTAX -> "bad_syntax";
            });
            if (command != null) {
                // A console line's root is whatever the item's author wrote; mini-command names come from SCore.
                boolean ours = verdict != Verdict.CONSOLE && verdict != Verdict.BAD_SYNTAX;
                m.put("command", ours ? command : Untrusted.wrap("ei_command", command));
            }
            m.put("write_tier", writable());
            if (reason != null) m.put("reason", reason);
            return m;
        }
    }

    // ---- the allowlist -------------------------------------------------------------------------------------------

    /**
     * What a WRITE client may store by default, without the {@link #CAUTION} group: messages, particles, animations,
     * dashes and launches, capped damage and healing, item cosmetics, small utilities. Everything else needs the ADMIN
     * tool. config.yml can turn the caution group off and add or remove names ({@link #allowed}).
     */
    static final Set<String> BASE_ALLOWED = names(
            // messages (the whole line is checked as shown text)
            "SEND_MESSAGE", "SENDMESSAGE", "SEND_BLANK_MESSAGE", "SENDBLANKMESSAGE", "SEND_CENTERED_MESSAGE", "SENDCENTEREDMESSAGE",
            "ACTIONBAR", "BOSSBAR",
            // visuals
            "PARTICLE", "GLOWING", "SET_GLOW", "SETGLOW", "REMOVE_GLOW", "REMOVEGLOW", "SPIN", "SET_PLAYER_TIME", "SETPLAYERTIME",
            "SET_PLAYER_WEATHER", "SETPLAYERWEATHER", "EQUIPMENT_VISUAL_REPLACE", "EQUIPMENT_VISUAL_CANCEL",
            "~ANIMATION_BREAK_BOOTS", "BREAK_BOOTS_ANIMATION", "~ANIMATION_BREAK_CHESTPLATE", "BREAK_CHESTPLATE_ANIMATION",
            "~ANIMATION_BREAK_MAIN_HAND", "BREAK_MAIN_HAND_ANIMATION", "~ANIMATION_BREAK_HELMET", "BREAK_HELMET_ANIMATION",
            "~ANIMATION_BREAK_LEGGINGS", "BREAK_LEGGINGS_ANIMATION", "~ANIMATION_BREAK_OFF_HAND", "BREAK_OFF_HAND_ANIMATION",
            "~ANIMATION_HURT", "HURT_ANIMATION", "~ANIMATION_SWING_MAIN_HAND", "SWING_MAIN_HAND", "~ANIMATION_SWING_OFF_HAND",
            "SWING_OFF_HAND", "~ANIMATION_TELEPORT_ENDER", "TELEPORT_ENDER_ANIMATION", "~ANIMATION_TOTEM", "TOTEM_ANIMATION",
            // movement and projectiles
            "DASH", "BACK_DASH", "BACKDASH", "FRONTDASH", "CUSTOMDASH1", "CUSTOMDASH2", "CUSTOMDASH3", "JUMP", "LAUNCH", "LOCATED_LAUNCH",
            "PROJECTILE_CUSTOMDASH1", "SET_PITCH", "SETPITCH", "SET_YAW", "SETYAW", "FIREWORK_BOOST", "MINECART_BOOST", "LAUNCH_ENTITY",
            "LAUNCHENTITY",
            // combat and health, capped below
            "DAMAGE", "DAMAGE_NO_KNOCKBACK", "HEAL", "REGAIN_HEALTH", "REGAIN HEALTH", "REGAIN_FOOD", "REGAIN FOOD", "REGAIN_SATURATION",
            "REGAIN SATURATION", "OXYGEN", "BURN", "REMOVE_BURN", "REMOVEBURN", "STUN_ENABLE", "STUN_DISABLE", "GLACIAL_FREEZE",
            // the item's own look
            "SET_ITEM_NAME", "SETITEMNAME", "SET_ITEM_LORE", "SET_LORE", "SETLORE", "ADD_ITEM_LORE", "ADD_LORE", "ADDLORE", "REMOVE_LORE",
            "REMOVELORE", "SET_ITEM_COLOR", "SETITEMCOLOR", "SET_ITEM_CUSTOM_MODEL_DATA", "SETITEMCUSTOMMODELDATA", "SET_ITEM_MODEL",
            "SETITEMMODEL", "SET_ITEM_TOOLTIPSTYLE", "SETITEMTOOLTIPSTYLE", "SET_ITEM_POTIONCOLOR", "SETITEMPOTIONCOLOR",
            "SET_EQUIPPABLE_MODEL", "SETEQUIPPABLEMODEL", "SET_ARMOR_TRIM", "SETARMORTRIM", "FORMAT_ENCHANTMENTS", "MODIFY_DURABILITY",
            "MODIFYDURABILITY", "MODIFY_ITEM_DURABILITY",
            // small utilities
            "EICOOLDOWN", "SET_ITEM_COOLDOWN", "SET_MATERIAL_COOLDOWN", "SETMATERIALCOOLDOWN", "CANCEL_PICKUP", "CANCELPICKUP",
            "CLOSE_INVENTORY", "DO_NOTHING", "DISABLE_FLY_ACTIVATION", "DISABLE_GLIDE_ACTIVATION", "FLY_OFF", "FLY OFF", "SWAP_HAND",
            "SWAPHAND", "SORT_INVENTORY", "SORTINVENTORY", "OPEN_WORKBENCH", "OPEN_ANVIL", "PICKUP_MAGNET", "ITEM_MAGNET", "PULL_ITEMS");

    /**
     * The spike's "caution" group, allowed at WRITE at the user's request (2026-12-01): moving players, spawning
     * entities, lightning and explosions, adding enchantments or attributes, area mining and farming, a few perks.
     * {@code write-allowlist.caution-group: false} in config.yml takes it off the allowlist.
     */
    static final Set<String> CAUTION = names(
    "TELEPORT", "TELEPORT_ON_CURSOR", "TELEPORTONCURSOR", "UNSAFE_TELEPORT_ON_CURSOR", "UNSAFE_TELEPORTONCURSOR", "WORLD_TELEPORT",
    "WORLDTELEPORT", "TELEPORT_ENTITY_TO_PLAYER", "TELEPORT ENTITY TO PLAYER", "TELEPORT_PLAYER_TO_ENTITY", "TELEPORT_POSITION",
    "TELEPORT POSITION", "SPAWN_ENTITY", "SPAWN_ENTITY_ON_CURSOR", "SPAWNENTITYONCURSOR", "STRIKELIGHTNING", "EXPLODE",
    "ADD_ITEM_ENCHANTMENT", "ADD_ENCHANTMENT", "ADDENCHANTMENT", "REMOVE_ENCHANTMENT", "REMOVEENCHANTMENT", "ADD_ITEM_ATTRIBUTE",
    "ADD_ATTRIBUTE", "ADDITEMATTRIBUTE", "SET_ITEM_ATTRIBUTE", "SET_ATTRIBUTE", "SETITEMATTRIBUTE", "ADD_TEMPORARY_ATTRIBUTE",
    "MINEINCUBE", "INLINE_MINEINCUBE", "MINEINSPHERE", "VEIN_BREAKER", "SMELT", "FARMINCUBE", "PLANT_IN_SQUARE", "FERTILIZEINCUBE",
    "APPLY_BONEMEAL", "DRAININCUBE", "OPEN_ENDERCHEST", "GRAVITY_DISABLE", "GRAVITY_ENABLE", "INVULNERABILITY", "DAMAGE_RESISTANCE",
    "DAMAGE_BOOST", "ABSORPTION", "PLAYER_RIDE_ON_ENTITY", "SET_ITEM_MATERIAL", "SETITEMMATERIAL");

    /** The default allowlist: {@link #BASE_ALLOWED} and {@link #CAUTION}. */
    static final Set<String> ALLOWED = allowed(true, List.of(), List.of());

    /**
     * The allowlist as config.yml sets it: the base names, the caution group when {@code caution}, plus {@code add},
     * minus {@code remove} (names in any case). Adding a mini-command that runs nested lines or hands a command to the
     * server (SUDO, AROUND, CHAT, SET_BLOCK...) changes nothing: those are refused before the allowlist is consulted.
     */
    static Set<String> allowed(boolean caution, List<String> add, List<String> remove) {
        Set<String> s = new HashSet<>(BASE_ALLOWED);
        if (caution) s.addAll(CAUTION);
        for (String n : add) s.add(n.strip().toUpperCase(Locale.ROOT));
        for (String n : remove) s.remove(n.strip().toUpperCase(Locale.ROOT));
        return Set.copyOf(s);
    }

    /** Mini-commands that run nested command lines. SCore's own flag misses some, so the list is ours (plus the flag). */
    static final Set<String> RUNNERS = names("SUDO", "SUDO_OP", "SUDOOP", "IF", "WHILE", "AROUND", "MOB_AROUND", "NEAREST", "MOB_NEAREST",
            "ALL_PLAYERS", "ALL_MOBS", "HITSCAN_ENTITIES", "HITSCAN_PLAYERS");

    /** CHAT makes the player say its text; text that starts with '/' is a command the player runs. Never on the allowlist. */
    static final Set<String> CHAT = names("CHAT");

    /**
     * Mini-commands that place a block and, when their material is not a plain Bukkit material name, do it with
     * {@code execute at ... run setblock ...} on the console. Never on the allowlist.
     */
    static final Set<String> SETBLOCK_DISPATCHERS = names("SET_BLOCK", "SETBLOCK", "SET_BLOCK_POS", "SETBLOCKPOS", "REPLACE_BLOCK",
            "REPLACEBLOCK", "SETTEMPBLOCK");

    /** The console command the block-setting mini-commands build (the block name is one word and adds no command). */
    static final String SETBLOCK_LINE = "execute at Player run setblock 0 0 0 stone replace";

    /**
     * Upper bound of every number in commands that hurt or heal, by command name: {@code damage} for DAMAGE and
     * DAMAGE_NO_KNOCKBACK, {@code heal} for HEAL and REGAIN_HEALTH, {@code food} for REGAIN_FOOD and REGAIN_SATURATION,
     * {@code burnSeconds} for BURN (hearts are 2 points).
     */
    static Map<String, Double> caps(double damage, double heal, double food, double burnSeconds) {
        return Map.of(
                "DAMAGE", damage, "DAMAGE_NO_KNOCKBACK", damage, "HEAL", heal, "REGAIN_HEALTH", heal, "REGAIN HEALTH", heal,
                "REGAIN_FOOD", food, "REGAIN FOOD", food, "REGAIN_SATURATION", food, "REGAIN SATURATION", food, "BURN", burnSeconds);
    }

    /** The default caps. */
    static final Map<String, Double> CAPS = caps(40, 40, 20, 30);

    private static final Pattern DELAY_TICKS = Pattern.compile("(DELAY_TICK|DELAYTICK) (\\d{1,6})");
    private static final Pattern DELAY_SECONDS = Pattern.compile("DELAY (\\d{1,5})");
    private static final Pattern LOOP_START = Pattern.compile("(LOOP_START|LOOP START:) (\\d{1,4})");
    private static final Pattern RANDOM_RUN = Pattern.compile("(RANDOM_RUN|RANDOM RUN:) (\\d{1,3})");
    private static final Set<String> BLOCK_ENDS = Set.of("LOOP_END", "LOOP END", "RANDOM_END", "RANDOM END");
    /** Words SCore acts on wherever they appear in a line (it tests with contains()). */
    private static final List<String> ANYWHERE = List.of("LOOP_START ", "LOOP START: ", "LOOP_END", "LOOP END", "RANDOM_RUN ",
            "RANDOM RUN: ", "RANDOM_END", "RANDOM END", "FOR [", "END_FOR", "ENDFOR");
    /** A {@code name:} prefix of a mini-command setting ({@code amount:5}). */
    private static final Pattern SETTING_PREFIX = Pattern.compile("^[A-Za-z_]+:");
    /** What SCore's colour pass may drop from the start of CHAT text: colour codes, MiniMessage tags, spaces. */
    private static final Pattern VANISHING_PREFIX = Pattern.compile("^(\\s|[&§].|<[^<>]*>)*");
    private static final Pattern TAG = Pattern.compile("<[^<>]*>");
    /** Where SCore splits the nested part of a runner line into lines. */
    private static final Pattern NESTED_SEPARATOR = Pattern.compile("<\\+(::step[0-9]*)?>");
    /** The start of a CONDITIONS(...) prefix, and every ')' (one of them ends it). */
    private static final Pattern CONDITIONS_EDGE = Pattern.compile("CONDITIONS\\(|\\)");
    /** SCore's colour pass deletes this word from a console line (and from CHAT text) just before it runs. */
    static final String NO_COLOR = "NO_COLOR";
    private static final String NO_COLOR_REASON = "SCore removes the word NO_COLOR from a command line just before it runs, so the "
            + "command that runs would not be the one that was checked";

    private static Set<String> names(String... n) {
        Set<String> s = new HashSet<>();
        for (String x : n) s.add(x.toUpperCase(Locale.ROOT));
        return Set.copyOf(s);
    }

    // ---- classification ------------------------------------------------------------------------------------------

    /**
     * SCore's colour pass ({@code StringConverter.coloredString}): it runs on every activator line before SCore splits it
     * on '+++' and '//' and reads its command, and again on a console line just before it is dispatched. Set to SCore's
     * own function when the addon is enabled; {@link #emulatedColour} (which assumes every tag may vanish) until then.
     */
    static volatile UnaryOperator<String> colourPass = MiniCommands::emulatedColour;

    private static final String COLOUR_REASON = "SCore's colour pass (colour codes, MiniMessage tags, NO_COLOR) changes this "
            + "line before it runs, ";

    /**
     * What a line is, judged both as written and as SCore will read it after its colour pass (applied until nothing
     * changes, at most three times). A line that reads differently once coloured is refused: what runs would not be what
     * was checked ('+<reset>++' becomes '+++', 'DAM<b></b>AGE 900' becomes 'DAMAGE 900'). Console and nested command lines
     * may not change at all.
     */
    static Line classify(Registry reg, ListKind list, String raw) {
        Line l = classifyAsWritten(reg, list, raw);
        if (raw == null || l.verdict() == Verdict.BAD_SYNTAX) return l;
        String s = raw.strip();
        List<Dispatch> dispatches = new ArrayList<>(l.dispatches());
        String cur = s;
        for (int pass = 1; ; pass++) {
            String next;
            try {
                next = colourPass.apply(cur);
            } catch (RuntimeException | LinkageError e) {
                return bad(raw, "MMCP could not work out what SCore's colour pass makes of this line");
            }
            if (next == null) return bad(raw, "MMCP could not work out what SCore's colour pass makes of this line");
            next = next.strip();
            if (next.equals(cur)) break;
            if (pass > 3) return bad(raw, COLOUR_REASON + "again and again");
            if (l.verdict() == Verdict.CONSOLE || l.verdict() == Verdict.RUNNER) {
                return bad(raw, COLOUR_REASON + "so the command that runs would not be the one that was checked; write it "
                        + "without them");
            }
            Line c = classifyAsWritten(reg, list, next);
            // Refused when SCore would read another command, or a line that is broken or not what was judged here; a
            // line refused at WRITE as written stays refused even if colouring would make it harmless (a click tag gone).
            boolean same = c.verdict() == l.verdict() || (l.verdict() == Verdict.DENIED && c.verdict() == Verdict.ALLOWED);
            if (c.verdict() == Verdict.BAD_SYNTAX || !same || !java.util.Objects.equals(c.command(), l.command())) {
                return bad(raw, COLOUR_REASON + "and SCore would read it as something else; write it without them");
            }
            for (Dispatch d : c.dispatches()) if (!dispatches.contains(d)) dispatches.add(d);
            cur = next;
        }
        return dispatches.size() == l.dispatches().size() ? l
                : new Line(l.text(), l.verdict(), l.command(), l.reason(), l.nested(), List.copyOf(dispatches));
    }

    /**
     * A stand-in for SCore's colour pass where SCore is not loaded (tests): NO_COLOR removed (then nothing else, as SCore
     * does), '&' (not "& ") turned into '§', "\\<" unescaped and every tag but the nested-line separators removed. It
     * removes more than MiniMessage would (unknown tags stay as text there), so it refuses more, never less.
     */
    static String emulatedColour(String s) {
        if (s.contains(NO_COLOR)) return s.replace(NO_COLOR, "").trim();
        String t = s.replace("& ", "\u0000").replace('&', '\u00a7').replace("\u0000", "& ").replace("\\<", "<");
        Matcher m = TAG.matcher(t);
        StringBuilder out = new StringBuilder();
        while (m.find()) m.appendReplacement(out, NESTED_SEPARATOR.matcher(m.group()).matches() ? Matcher.quoteReplacement(m.group()) : "");
        m.appendTail(out);
        return out.toString();
    }

    private static Line classifyAsWritten(Registry reg, ListKind list, String raw) {
        if (raw == null) return bad("", "empty line");
        String s = raw.strip();
        if (s.isEmpty()) return bad(raw, "empty line");
        Policy policy = reg.policy();
        if (s.length() > policy.maxClassifyLength()) return bad(raw, "longer than " + policy.maxClassifyLength() + " characters");
        if (s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) return bad(raw, "a line break inside one line");
        if (s.contains("+++")) return bad(raw, "'+++' makes SCore split the line into several commands; use one line each");
        if (s.contains("//") && !s.contains("https://")) {
            return bad(raw, "'//' makes SCore send the rest as a message; use a separate SEND_MESSAGE line");
        }
        if (s.startsWith("/")) return bad(raw, "a leading '/' makes SCore run the line as a console command; leave it out");
        if (s.regionMatches(true, 0, "score run-", 0, 10)) return bad(raw, "'score run-' lines are internal to SCore");
        if (s.toUpperCase(Locale.ROOT).contains("NOTHING*")) return bad(raw, "'NOTHING*' is only meaningful inside a RANDOM block; not allowed here");
        // In every list: SCore swaps the line for "ACTIONBAR <the item's display name> <seconds>" before it splits lines
        // on '+++', so text in the item's name would become command lines of its own.
        if (s.equalsIgnoreCase("ACTIONBAR ON")) {
            return bad(raw, "'ACTIONBAR ON' makes SCore build a command line from the item's name; write ACTIONBAR <text> <seconds>");
        }
        if (s.equalsIgnoreCase("ACTIONBAR OFF")) return bad(raw, "'ACTIONBAR OFF' only closes an 'ACTIONBAR ON' block, which is not allowed");

        Line directive = directive(raw, s, policy);
        if (directive != null) return directive;
        for (String w : ANYWHERE) {
            if (s.contains(w)) return bad(raw, "contains '" + w.strip() + "', which SCore acts on anywhere in a line");
        }
        String first = s.split("\\s+", 2)[0];
        if (first.contains("%")) return bad(raw, "a placeholder in the command name: what runs would only be known when it runs");

        Cmd best = null;
        String bestName = null;
        for (Cmd c : reg.of(list)) {
            for (String n : c.names()) {
                if ((bestName == null || n.length() > bestName.length()) && startsWithName(s, n)) {
                    best = c;
                    bestName = n;
                }
            }
        }
        if (best == null) {
            if (s.contains("<+>")) return bad(raw, "'<+>' separates nested commands; it is not allowed here");
            if (s.contains(NO_COLOR)) return bad(raw, NO_COLOR_REASON);
            return new Line(raw, Verdict.CONSOLE, first.toLowerCase(Locale.ROOT),
                    "not a " + list.id() + " mini-command, so SCore runs it as a console command", null);
        }
        // A longer name could match once placeholders are filled ("TELEPORT %x%" -> "TELEPORT POSITION ..."): refuse.
        String rest = s.substring(bestName.length());
        if (rest.stripLeading().startsWith("%")) {
            for (Cmd c : reg.of(list)) {
                for (String n : c.names()) {
                    if (n.length() > bestName.length() && n.regionMatches(true, 0, bestName + " ", 0, bestName.length() + 1)) {
                        return bad(raw, "after placeholders this line could become the mini-command " + n);
                    }
                }
            }
        }
        String canonical = best.canonical().toUpperCase(Locale.ROOT);
        boolean runs = best.runsCommands();
        for (String n : best.names()) if (RUNNERS.contains(n.toUpperCase(Locale.ROOT))) runs = true;
        if (runs) {
            if (s.contains(NO_COLOR)) return bad(raw, NO_COLOR_REASON);
            String nested = null;
            if (canonical.equals("SUDO") || canonical.equals("SUDO_OP") || canonical.equals("SUDOOP")) nested = rest.strip();
            return new Line(raw, Verdict.RUNNER, canonical, canonical + " runs nested command lines", nested);
        }
        if (s.contains("<+>")) return bad(raw, "'<+>' separates nested commands; it is not allowed here");
        // Checked before the allowlist: a mini-command that hands a command to the server is never storable from WRITE.
        List<Dispatch> dispatches = dispatches(best, rest);
        if (!dispatches.isEmpty() || anyIn(best, CHAT) || anyIn(best, SETBLOCK_DISPATCHERS) || !anyIn(best, policy.allowed())) {
            return new Line(raw, Verdict.DENIED, canonical, canonical + " is not on MMCP's WRITE allowlist (needs ei_activator_commands)", null,
                    dispatches);
        }
        String argProblem = argumentProblem(policy.caps(), best, rest, s);
        if (argProblem != null) return new Line(raw, Verdict.DENIED, canonical, argProblem, null);
        return new Line(raw, Verdict.ALLOWED, canonical, null, null);
    }

    static List<Line> classifyAll(Registry reg, ListKind list, List<String> lines) {
        List<Line> out = new ArrayList<>();
        for (String l : lines) out.add(classify(reg, list, l));
        return out;
    }

    /**
     * Why a list cannot be stored from WRITE.
     *
     * @param line   1-based line number, 0 when the problem is about the list as a whole
     * @param text   the line's own text (staff-written for an existing list: wrap it before returning it), or null
     * @param reason MMCP's words; never holds any of the line's text
     */
    record Problem(int line, String text, String reason) {
        String format() {
            return line == 0 ? reason : "line " + line + (text == null ? "" : " '" + text + "'") + ": " + reason;
        }
    }

    /** Whether every line is storable from WRITE (no longer than the policy's line length), and the loop/random blocks are balanced. */
    static List<Problem> problems(Policy policy, List<Line> lines) {
        List<Problem> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            if (!l.writable()) out.add(new Problem(i + 1, l.text(), l.reason()));
            else if (l.text().strip().length() > policy.maxLineLength()) {
                out.add(new Problem(i + 1, null, "longer than " + policy.maxLineLength() + " characters"));
            }
        }
        for (String p : blockProblems(lines)) out.add(new Problem(0, null, p));
        return out;
    }

    /** {@link #problems} as text, each with the line it is about. */
    static List<String> writeProblems(Policy policy, List<Line> lines) {
        List<String> out = new ArrayList<>();
        for (Problem p : problems(policy, lines)) out.add(p.format());
        return out;
    }

    /**
     * Every place a nested line could start in a runner line (AROUND, IF, NEAREST...), as the text from there on. MMCP
     * cannot tell where the runner's own arguments end, so every word of every piece is a possible start. Pieces are
     * split where SCore splits them: at {@code <+>}, at the {@code <+::stepN>} of deeper nesting, and, in a piece with
     * {@code CONDITIONS(...)}, right after a ')' (SCore takes what follows it as the command, with no space needed).
     */
    static List<String> nestedStarts(String line) {
        String[] head = line.strip().split("\\s+", 2);
        if (head.length < 2) return List.of();
        Set<String> out = new LinkedHashSet<>();
        for (String piece : NESTED_SEPARATOR.split(head[1])) {
            List<String> parts = new ArrayList<>(List.of(piece));
            if (piece.contains("CONDITIONS(")) parts.addAll(Arrays.asList(CONDITIONS_EDGE.split(piece)));
            for (String part : parts) {
                String[] words = part.strip().split("\\s+");
                for (int i = 0; i < words.length; i++) {
                    if (!words[i].isEmpty()) out.add(String.join(" ", Arrays.copyOfRange(words, i, words.length)));
                }
            }
        }
        return List.copyOf(out);
    }

    /** LOOP and RANDOM blocks open before they close, do not nest, and are closed. */
    static List<String> blockProblems(List<Line> lines) {
        List<String> out = new ArrayList<>();
        int loops = 0;
        int randoms = 0;
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            if (l.verdict() != Verdict.DIRECTIVE) continue;
            switch (l.command()) {
                case "LOOP_START" -> loops++;
                case "LOOP_END" -> loops--;
                case "RANDOM_RUN" -> randoms++;
                case "RANDOM_END" -> randoms--;
                default -> { }
            }
            if (loops < 0 || randoms < 0 || loops > 1 || randoms > 1) {
                out.add("line " + (i + 1) + ": LOOP and RANDOM blocks must open before they close and may not nest");
                loops = Math.max(0, Math.min(1, loops));
                randoms = Math.max(0, Math.min(1, randoms));
            }
        }
        if (loops != 0) out.add("a LOOP START has no LOOP END");
        if (randoms != 0) out.add("a RANDOM RUN has no RANDOM END");
        return out;
    }

    static boolean startsWithName(String entry, String name) {
        int len = name.length();
        if (len == 0 || !entry.regionMatches(true, 0, name, 0, len)) return false;
        if (entry.length() == len) return true;
        char next = entry.charAt(len);
        return !Character.isLetterOrDigit(next) && next != '_';
    }

    private static boolean anyIn(Cmd c, Set<String> set) {
        for (String n : c.names()) if (set.contains(n.toUpperCase(Locale.ROOT))) return true;
        return false;
    }

    private static Line directive(String raw, String s, Policy policy) {
        int maxDelay = policy.maxDelayTicks();
        Matcher m = DELAY_TICKS.matcher(s);
        if (m.matches()) {
            int t = Integer.parseInt(m.group(2));
            return t > maxDelay ? bad(raw, "a delay longer than " + maxDelay + " ticks")
                    : new Line(raw, Verdict.DIRECTIVE, "DELAYTICK", null, null);
        }
        m = DELAY_SECONDS.matcher(s);
        if (m.matches()) {
            int sec = Integer.parseInt(m.group(1));
            return sec * 20L > maxDelay ? bad(raw, "a delay longer than " + maxDelay / 20 + " seconds")
                    : new Line(raw, Verdict.DIRECTIVE, "DELAY", null, null);
        }
        m = LOOP_START.matcher(s);
        if (m.matches()) {
            int n = Integer.parseInt(m.group(2));
            return n < 1 || n > policy.maxLoop() ? bad(raw, "a loop count outside 1.." + policy.maxLoop())
                    : new Line(raw, Verdict.DIRECTIVE, "LOOP_START", null, null);
        }
        m = RANDOM_RUN.matcher(s);
        if (m.matches()) {
            int n = Integer.parseInt(m.group(2));
            return n < 1 ? bad(raw, "RANDOM RUN needs a count of at least 1") : new Line(raw, Verdict.DIRECTIVE, "RANDOM_RUN", null, null);
        }
        if (BLOCK_ENDS.contains(s)) {
            return new Line(raw, Verdict.DIRECTIVE, s.startsWith("LOOP") ? "LOOP_END" : "RANDOM_END", null, null);
        }
        String up = s.toUpperCase(Locale.ROOT);
        for (String d : List.of("DELAY_TICK", "DELAYTICK", "DELAY")) {
            if (up.startsWith(d + " ") || up.equals(d)) return bad(raw, d + " needs one whole number (" + d + " 20)");
        }
        return null;
    }

    /**
     * What a matched mini-command hands to the server itself: CHAT text that starts with '/' (the player runs it as a
     * command) and the console {@code setblock} of the block-setting commands. Empty for every other command, and for
     * CHAT that is plain chat.
     *
     * <p>SCore colours CHAT text before the player says it: the word NO_COLOR is removed wherever it stands, and
     * MiniMessage tags may leave nothing behind. So the text is read as written, as SCore builds it from the arguments,
     * and with NO_COLOR and tags taken out; if any of those starts with '/', that command is reported.
     */
    static List<Dispatch> dispatches(Cmd best, String rest) {
        if (anyIn(best, SETBLOCK_DISPATCHERS)) return List.of(new Dispatch(SETBLOCK_LINE, true, null));
        if (!anyIn(best, CHAT)) return List.of();
        Set<String> texts = new LinkedHashSet<>();
        for (String text : List.of(chatText(rest), rest.strip().replace("text:", ""))) {
            String plain = text.replace(NO_COLOR, "").trim();
            texts.add(text);
            texts.add(plain);
            texts.add(TAG.matcher(text).replaceAll(""));
            texts.add(TAG.matcher(plain).replaceAll(""));
        }
        Set<Dispatch> out = new LinkedHashSet<>();
        for (String text : texts) {
            String said = VANISHING_PREFIX.matcher(text).replaceFirst("");
            if (said.startsWith("%")) {
                out.add(new Dispatch(said, false, "a placeholder at the start of CHAT text could become a '/' command when it runs"));
            } else if (said.startsWith("/")) {
                String command = said.substring(1).strip();
                boolean placeholderName = command.split("\\s+", 2)[0].contains("%");
                out.add(new Dispatch(command, false, command.isEmpty() ? "CHAT '/' without a command"
                        : placeholderName ? "a placeholder in the command name CHAT runs" : null));
            }
        }
        return List.copyOf(out);
    }

    /**
     * For a nested line of AROUND, IF...: what it would dispatch if it is CHAT or a block-setting mini-command. Matched
     * by name alone (the nested line may run under another list's commands), longest name first as SCore does.
     */
    static List<Dispatch> nestedDispatches(String line) {
        String s = line.strip();
        String bestName = null;
        for (Set<String> set : List.of(CHAT, SETBLOCK_DISPATCHERS)) {
            for (String n : set) {
                if ((bestName == null || n.length() > bestName.length()) && startsWithName(s, n)) bestName = n;
            }
        }
        return bestName == null ? List.of() : dispatches(new Cmd(List.of(bestName), false), s.substring(bestName.length()));
    }

    /**
     * The text SCore's CHAT says for these arguments: the {@code text:} argument (else the first one) followed by the
     * other arguments, each with a space after it and none before the first.
     */
    static String chatText(String rest) {
        String entry = rest.trim();
        if (entry.isEmpty()) return "";
        List<String> args = new ArrayList<>(Arrays.asList(entry.split(" ")));
        String base = null;
        for (String a : args) {
            if (a.startsWith("text:")) {
                base = a.replace("text:", "");
                args.remove(a);
                break;
            }
        }
        if (base == null) base = args.isEmpty() ? "" : args.remove(0);
        StringBuilder message = new StringBuilder(base);
        for (String a : args) message.append(a).append(' ');
        if (!args.isEmpty()) message.setLength(message.length() - 1);
        return message.toString();
    }

    /** The cap of a matched command: looked up under every name it has, not only the one the line used. */
    static Double capFor(Map<String, Double> caps, Cmd best) {
        Double cap = null;
        for (String n : best.names()) {
            Double c = caps.get(n.toUpperCase(Locale.ROOT));
            if (c != null && (cap == null || c < cap)) cap = c;
        }
        return cap;
    }

    /** Argument checks for allowlisted commands; null when fine. */
    private static String argumentProblem(Map<String, Double> caps, Cmd best, String rest, String line) {
        String up = best.canonical().toUpperCase(Locale.ROOT);
        if (Checks.hasClickTag(line)) return "contains a click or insertion tag (shown text may not carry click actions)";
        Double cap = capFor(caps, best);
        if (cap != null) {
            if (rest.contains("%")) return up + " amounts may not be placeholders at the WRITE tier (they are capped at " + fmt(cap) + ")";
            for (String tok : rest.strip().split("\\s+")) {
                if (tok.isEmpty()) continue;
                String problem = cappedTokenProblem(up, tok, cap);
                if (problem != null) return problem;
            }
        }
        return null;
    }

    /**
     * One argument of a capped command. SCore reads amounts with {@code Double.parseDouble}, which also takes
     * {@code 4e2}, {@code +100}, {@code 100d}, {@code 0x1p9}, {@code NaN} and {@code Infinity}, so the same parser
     * decides here. For {@code name:value} SCore removes every {@code name:} in the argument, so
     * {@code amount:1amount:000} is 1000 to it: the argument is checked as written, without its first {@code name:}
     * and with all of them removed. What is left with a digit in it and is no number is refused as well.
     */
    private static String cappedTokenProblem(String command, String tok, double cap) {
        Matcher prefix = SETTING_PREFIX.matcher(tok);
        String value = prefix.find() ? tok.substring(prefix.end()) : tok;
        String rebuilt = value.equals(tok) ? tok : tok.replace(tok.substring(0, prefix.end()), "");
        for (String v : new LinkedHashSet<>(List.of(tok, value, rebuilt))) {
            Double d = scoreNumber(v);
            if (d == null) continue;
            if (d.isNaN() || d.isInfinite()) return command + " has an amount that is not a finite number";
            if (Math.abs(d) > cap) return command + " has an amount above the WRITE cap of " + fmt(cap);
        }
        if (scoreNumber(rebuilt) == null && rebuilt.chars().anyMatch(Character::isDigit)) {
            return command + " has an argument with digits that is not a plain number (amounts are capped at " + fmt(cap) + ")";
        }
        return null;
    }

    /** {@code s} as SCore's number parser reads it; null when it is not a number to it. */
    static Double scoreNumber(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static Line bad(String raw, String reason) {
        return new Line(raw, Verdict.BAD_SYNTAX, null, reason, null);
    }

    /** Test helper and fallback: parses "list TAB name|alias [TAB runs]" lines. */
    static Registry parseFixture(List<String> lines) {
        Map<String, List<Cmd>> m = new LinkedHashMap<>();
        for (String l : lines) {
            if (l.isBlank() || l.startsWith("#")) continue;
            String[] p = l.split("\t");
            m.computeIfAbsent(p[0], k -> new ArrayList<>()).add(new Cmd(Arrays.asList(p[1].split("\\|")), p.length > 2 && p[2].equals("runs")));
        }
        return Registry.of(m);
    }
}
