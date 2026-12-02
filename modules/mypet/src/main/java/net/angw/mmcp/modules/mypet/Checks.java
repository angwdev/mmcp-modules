package net.angw.mmcp.modules.mypet;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.EntityHook;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;

/** The addon's rules, with no Bukkit or MyPet state, so they are unit-tested. */
final class Checks {
    private Checks() {}

    // ------------------------------------------------------------------ who may touch a pet

    /** An in-game task ({@code /agent}) whose roles stay below ADMIN. MCP clients have no actor. */
    static boolean limitedInGame(CallContext ctx) {
        return ctx != null && ctx.actor() != null && ctx.scope() != Effect.ADMIN;
    }

    /**
     * Owner rule: an in-game task below ADMIN acts on the asking player's own pets only. MCP clients and ADMIN tasks
     * may act on anyone's. Throws FORBIDDEN; call it before changing anything.
     */
    static void requireOwner(CallContext ctx, UUID owner) {
        if (!limitedInGame(ctx) || ctx.actor().equals(owner)) return;
        throw new ToolError(ErrorCode.FORBIDDEN, "An in-game task can only act on the asking player's own pets.",
                "Another player's pets need an MCP client or a role that reaches ADMIN.");
    }

    /**
     * {@code mypet_edit} gives XP, levels, health and food for free: an operator's tool. An in-game task below ADMIN may
     * only use the actions in {@code allowed} ({@code agent-tasks.edit-actions}, by default only rename, on its own
     * pets); the rest would let a player level their pet by asking the agent.
     */
    static void requireOperator(CallContext ctx, String action, List<String> allowed) {
        if (!limitedInGame(ctx) || allowed.contains(action)) return;
        throw new ToolError(ErrorCode.FORBIDDEN, "mypet_edit " + action + " is an operator action; an in-game task cannot use it.",
                "Pets level up by playing. Use mypet_command for what an owner can do (call, behaviour, rename).");
    }

    /**
     * Why the entity hook refuses {@code action} on a pet owned by {@code owner}, or null.
     * <ul>
     *   <li>ATTACK: only the owner's own in-game task, or an ADMIN caller. A body told to hit someone's pet would be
     *       an attack on that player by proxy.</li>
     *   <li>USE (right-click, feeding, a lead): the owner's task, an MCP client, or ADMIN.</li>
     *   <li>CHANGE and REMOVE through the generic entity tools: ADMIN only; MyPet owns the entity and would respawn or
     *       lose it. The mypet_* tools are the way.</li>
     * </ul>
     */
    static String hookRefusal(EntityHook.Action action, UUID owner, CallContext ctx) {
        if (ctx != null && ctx.scope() == Effect.ADMIN) return null;
        UUID actor = ctx == null ? null : ctx.actor();
        boolean ownersTask = actor != null && actor.equals(owner);
        return switch (action) {
            case ATTACK -> ownersTask ? null : "it is a MyPet pet; only its owner's own /agent task may make the body hit it";
            case USE -> ownersTask || actor == null ? null : "it is another player's MyPet pet";
            case CHANGE, REMOVE -> "it is a MyPet pet; use mypet_command, mypet_edit or mypet_remove instead";
        };
    }

    // ------------------------------------------------------------------ MyPet outcomes in words

    /** What each {@code Pet.SpawnFlags} value means, and what to do about it. Keys are the enum names. */
    static final Map<String, String[]> SPAWN_WORDS = Map.ofEntries(
            Map.entry("Success", new String[]{"the pet is out and next to its owner", null}),
            Map.entry("AlreadyHere", new String[]{"the pet was already out", null}),
            Map.entry("NoSpace", new String[]{"there is no room for the pet next to its owner",
                    "move the owner to an open spot and call again"}),
            Map.entry("Dead", new String[]{"the pet is dead and waiting to respawn",
                    "wait for respawn_seconds (mypet_query), or heal it with mypet_edit heal"}),
            Map.entry("Canceled", new String[]{"another plugin cancelled the call", "check region or minigame rules there"}),
            Map.entry("OwnerDead", new String[]{"the owner is dead", "call again after the owner respawns"}),
            Map.entry("Flying", new String[]{"the owner is flying", "call again once the owner is on the ground"}),
            Map.entry("Spectator", new String[]{"the owner is in spectator mode", "switch the owner to another game mode"}),
            Map.entry("WrongWorldGroup", new String[]{"the pet belongs to another world group",
                    "go to a world of the pet's world group, or select a pet of this one"}),
            Map.entry("NotAllowed", new String[]{"pets are not allowed here (region or arena rules)",
                    "move outside the protected region"}),
            Map.entry("InvalidPosition", new String[]{"the owner's position is not a valid place for the pet",
                    "move to solid ground in a loaded area"}),
            Map.entry("SourceUnavailable", new String[]{"the pet's model or entity type is not available on this server",
                    "check MyPet's console log; the pet type may need a newer MyPet"}),
            Map.entry("Peaceful", new String[]{"the world is on peaceful difficulty and this pet is a hostile mob",
                    "change the difficulty, or use a different pet"}));

    /** {@code outcome} (an enum name) as a result map: success flag, words, and a hint when it failed. */
    static Map<String, Object> spawnOutcome(String outcome) {
        String[] w = SPAWN_WORDS.get(outcome);
        boolean ok = outcome.equals("Success") || outcome.equals("AlreadyHere");
        if (w == null) return Map.of("outcome", outcome, "ok", ok, "meaning", "unknown MyPet outcome");
        return w[1] == null ? Map.of("outcome", outcome, "ok", ok, "meaning", w[0])
                : Map.of("outcome", outcome, "ok", ok, "meaning", w[0], "what_to_do", w[1]);
    }

    // ------------------------------------------------------------------ behaviour

    static final List<String> MODES = List.of("Normal", "Friendly", "Aggressive", "Raid", "Farm", "Duel");

    /**
     * The mode name in MyPet's spelling, if {@code usable} (what the pet's skilltree gives) contains it. Case does not
     * matter. Throws INVALID_ARGUMENT for an unknown mode, FORBIDDEN with the usable list for one the pet lacks.
     */
    static String behaviorMode(String requested, List<String> usable) {
        String want = null;
        for (String m : MODES) if (m.equalsIgnoreCase(requested.trim())) want = m;
        if (want == null) throw ToolError.invalid("Unknown behaviour mode '" + requested + "'; modes: " + MODES);
        if (!usable.contains(want)) {
            throw new ToolError(ErrorCode.FORBIDDEN, "This pet cannot use " + want + " mode; it can use " + usable + ".",
                    "Modes come from the pet's skilltree and level (mypet_query skilltrees).",
                    Map.of("usable", usable));
        }
        return want;
    }

    // ------------------------------------------------------------------ edit amounts

    /** XP for add_xp: at least 0.01 and at most {@code max} ({@code edit.max-add-xp}). */
    static double xp(double v, double max) {
        if (!(v >= 0.01) || v > max) throw ToolError.invalid("'xp' must be between 0.01 and " + plain(max));
        return v;
    }

    /** A level for set_level: 1 to {@code max} ({@code edit.max-level}); MyPet's own level cap is checked separately. */
    static int level(int v, int max) {
        if (v < 1 || v > max) throw ToolError.invalid("'level' must be between 1 and " + max);
        return v;
    }

    private static String plain(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    // ------------------------------------------------------------------ names

    /** The tags MyPet renders in pet names (its sanitised MiniMessage: colours, decorations, reset, gradient, rainbow). */
    private static final Set<String> DECORATIONS = Set.of("bold", "b", "italic", "i", "em", "underlined", "u",
            "strikethrough", "st", "obfuscated", "obf", "reset", "gradient", "rainbow", "color", "colour", "c");
    private static final Pattern TAG = Pattern.compile("<([^<>]*)>");
    private static final Pattern HEX = Pattern.compile("#[0-9a-f]{6}");

    /**
     * A new pet name: one line, only the tags MyPet itself renders (no click, hover or insertion tags: other plugins
     * may show the name with a full MiniMessage parser), at most {@code maxVisible} characters once tags are removed and
     * {@code maxLength} with them.
     */
    static String petName(String raw, int maxVisible, int maxLength) {
        if (raw == null || raw.isBlank()) throw ToolError.invalid("'name' must not be empty");
        if (raw.length() > maxLength) throw ToolError.invalid("'name' is longer than " + maxLength + " characters");
        if (raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0) throw ToolError.invalid("'name' must be one line");
        if (raw.indexOf('§') >= 0) throw ToolError.invalid("'name' may not use § codes; use MiniMessage colours like <red>");
        Matcher m = TAG.matcher(raw);
        StringBuilder visible = new StringBuilder();
        int last = 0;
        while (m.find()) {
            visible.append(raw, last, m.start());
            last = m.end();
            if (!allowedTag(m.group(1).toLowerCase(Locale.ROOT))) {
                throw new ToolError(ErrorCode.FORBIDDEN, "'name' has a tag MyPet does not show in names: <" + cut(m.group(1)) + ">",
                        "Pet names take colours (<red>, <#ff8800>, <gradient:red:blue>), <bold>/<italic>/... and <reset> only.");
            }
        }
        visible.append(raw.substring(last));
        if (visible.indexOf("<") >= 0 || visible.indexOf(">") >= 0) {
            throw ToolError.invalid("'name' has a '<' or '>' that is not part of a colour tag");
        }
        String shown = visible.toString().strip();
        if (shown.isEmpty()) throw ToolError.invalid("'name' has no visible text");
        if (shown.length() > maxVisible) {
            throw ToolError.invalid("'name' shows " + shown.length() + " characters; MyPet allows " + maxVisible);
        }
        return raw.strip();
    }

    private static boolean allowedTag(String body) {
        String b = body.startsWith("/") ? body.substring(1) : body;
        if (b.startsWith("!")) b = b.substring(1);
        String[] parts = b.split(":", -1);
        String name = parts[0];
        if (parts.length == 1 && (colour(name) || DECORATIONS.contains(name))) return true;
        if (name.equals("gradient") || name.equals("color") || name.equals("colour") || name.equals("c")) {
            for (int i = 1; i < parts.length; i++) if (!colour(parts[i]) && !parts[i].matches("-?[0-9.]+")) return false;
            return true;
        }
        if (name.equals("rainbow")) return parts.length <= 2 && (parts.length == 1 || parts[1].matches("!?[0-9]*"));
        return DECORATIONS.contains(name) && parts.length == 2 && (parts[1].equals("true") || parts[1].equals("false"));
    }

    private static final Set<String> NAMED_COLOURS = Set.of("black", "dark_blue", "dark_green", "dark_aqua", "dark_red",
            "dark_purple", "gold", "gray", "grey", "dark_gray", "dark_grey", "blue", "green", "aqua", "red",
            "light_purple", "yellow", "white");

    private static boolean colour(String s) {
        return NAMED_COLOURS.contains(s) || HEX.matcher(s).matches();
    }

    private static String cut(String s) {
        return s.length() > 40 ? s.substring(0, 40) + "..." : s;
    }

    // ------------------------------------------------------------------ pet lookup

    /**
     * Picks a pet by {@code ref} (its UUID, or its visible name ignoring case and colour tags) from {@code names}
     * (uuid → visible name). Null {@code ref}: the only pet, or the first when {@code firstIfMany}. Throws NOT_FOUND
     * or, for a name two pets share, INVALID_ARGUMENT listing their UUIDs.
     */
    static String pick(String ref, Map<String, String> names, boolean firstIfMany, String who) {
        if (names.isEmpty()) throw ToolError.notFound(who + " has no such pet", "mypet_query {player} lists them");
        if (ref == null || ref.isBlank()) {
            if (names.size() == 1 || firstIfMany) return names.keySet().iterator().next();
            throw ToolError.invalid(who + " has " + names.size() + " pets; say which with 'pet' (UUID or name): " + names.keySet());
        }
        String r = ref.trim();
        if (names.containsKey(r.toLowerCase(Locale.ROOT))) return r.toLowerCase(Locale.ROOT);
        List<String> hits = names.entrySet().stream()
                .filter(e -> e.getValue() != null && e.getValue().strip().equalsIgnoreCase(r))
                .map(Map.Entry::getKey).toList();
        if (hits.size() == 1) return hits.getFirst();
        if (hits.size() > 1) throw ToolError.invalid("Several of " + who + "'s pets are called '" + r + "'; use the UUID: " + hits);
        throw ToolError.notFound("No pet '" + r + "' for " + who, "mypet_query {player} lists them");
    }

    /** Visible text of a stored name (MiniMessage tags removed), for matching and messages. */
    static String visibleName(String name) {
        return name == null ? "" : TAG.matcher(name).replaceAll("").strip();
    }
}
