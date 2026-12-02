package net.angw.mmcp.modules.denizen.check;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import net.angw.mmcp.modules.denizen.check.ScriptTree.Item;
import net.angw.mmcp.modules.denizen.check.ScriptTree.Key;
import net.angw.mmcp.modules.denizen.check.ScriptTree.ListNode;
import net.angw.mmcp.modules.denizen.check.ScriptTree.MapNode;
import net.angw.mmcp.modules.denizen.check.ScriptTree.Node;
import net.angw.mmcp.modules.denizen.check.ScriptTree.Value;
import net.angw.mmcp.modules.denizen.meta.Meta;
import net.angw.mmcp.modules.denizen.meta.MetaEntry;
import net.angw.mmcp.modules.denizen.meta.TagText;

/**
 * Lints a Denizen script without loading it: structure, container types and their keys, commands and argument counts,
 * tags, event lines and switches, assignment actions and mechanism names, all against the bundled meta. A port of the
 * relevant checks of SharpDenizenTools' {@code ScriptChecker} (MIT, commit 26db7feb), with the same codes and
 * severities where they exist there. Pure: no server needed.
 */
public final class ScriptChecker {
    /** SharpDenizenTools' {@code KnownScriptType}. */
    record Kind(Set<String> required, Set<String> likelyBad, Set<String> valueKeys, Set<String> listKeys, Set<String> scriptKeys,
                boolean strict, boolean randomScripts) {}

    static final Map<String, Kind> KINDS = Map.ofEntries(
            Map.entry("interact", kind("steps", "script,actions,events", "enabled", "", "steps.*", true, true)),
            Map.entry("custom", kind("", "script,actions,events,steps", "inherit,*", "", "tags.*,mechanisms.*", false, false)),
            Map.entry("procedure", kind("script", "events,actions,steps", "definitions", "", "script,*", true, true)),
            Map.entry("task", kind("script", "events,actions,steps", "definitions", "", "script", false, true)),
            Map.entry("world", kind("events", "script,actions,steps", "enabled", "", "events.*", false, true)),
            Map.entry("data", kind("", "script,actions,steps,events", "*", "*", "", false, false)),
            Map.entry("assignment", kind("actions", "script,steps,events", "default constants.*,constants.*,enabled", "interact scripts", "actions.*", true, true)),
            Map.entry("book", kind("title,author,text", "script,actions,steps,events", "title,author,signed", "text", "", true, false)),
            Map.entry("command", kind("name,description,usage,script", "steps,actions,events",
                    "name,description,usage,permission,permission message,enabled,aliases", "aliases", "allowed help,tab complete,script", false, true)),
            Map.entry("economy", kind("priority,name single,name plural,digits,format,balance,has,withdraw,deposit", "script,actions,steps,events",
                    "priority,name single,name plural,digits,format,balance,has,enabled", "", "withdraw,deposit", true, false)),
            Map.entry("entity", kind("entity_type", "script,actions,steps,events", "entity_type,flags.*,mechanisms.*", "flags.*,mechanisms.*", "", true, false)),
            Map.entry("format", kind("format", "script,actions,steps,events", "format", "", "", true, false)),
            Map.entry("inventory", kind("inventory", "script,steps,actions,events", "inventory,title,size,definitions.*,gui", "slots", "procedural items", true, false)),
            Map.entry("item", kind("material", "script,steps,actions,events",
                    "material,mechanisms.*,display name,durability,recipes.*,no_id,color,book,flags.*,allow in material recipes",
                    "mechanisms.*,lore,enchantments,recipes.*,flags.*", "", true, false)),
            Map.entry("map", kind("", "script,steps,actions,events", "original,display name,auto update,objects.*,contextual", "", "", true, false)),
            Map.entry("enchantment", kind("", "script,steps,actions,events",
                    "id,rarity,category,full_name,min_level,max_level,min_cost,max_cost,treasure_only,is_curse,is_tradable,is_discoverable,is_compatible,can_enchant,damage_bonus,damage_protection,enabled",
                    "slots", "after attack,after hurt", true, false)));

    static final Set<String> ALWAYS_SCRIPT_KEYS = Set.of("script", "scripts", "subscripts", "subtasks", "inject", "injects", "injectables", "subprocedures");
    static final Set<String> ALWAYS_DATA_KEYS = Set.of("data", "description");
    private static final Pattern SCRIPT_NAME_CHARS = Pattern.compile("[a-z0-9_]+");
    private static final Set<String> ARG_PREFIXES_NOT_COUNTED = Set.of("save:", "if:", "player:", "npc:");
    private static final Set<String> RUN_OPTIONS = Set.of("instant", "instantly", "local", "locally");

    /**
     * How much a check lists and follows: at most {@code maxFindings} findings (the counts still cover all), and tags
     * inside tag parameters followed {@code maxTagDepth} deep (real scripts stay in single digits).
     */
    public record Limits(int maxFindings, int maxTagDepth) {
        public static final Limits DEFAULTS = new Limits(200, 32);

        public Limits {
            if (maxFindings < 1 || maxTagDepth < 1) throw new IllegalArgumentException("limits must be at least 1");
        }
    }

    private static Kind kind(String req, String bad, String values, String lists, String scripts, boolean strict, boolean random) {
        return new Kind(set(req), set(bad), set(values), set(lists), set(scripts), strict, random);
    }

    private static Set<String> set(String csv) {
        Set<String> s = new HashSet<>();
        for (String p : csv.split(",")) if (!p.isBlank()) s.add(p.strip());
        return Set.copyOf(s);
    }

    private final Meta meta;
    private final Set<String> knownScripts;
    private final Set<String> extraCommands;
    private final Set<String> extraTagBases;
    private final Pattern objectNotation;
    private final Limits limits;
    private final List<Finding> findings = new ArrayList<>();
    private int tooDeepLine;

    /**
     * @param knownScripts lower-case names of scripts that exist besides this file (loaded on the server), or null to
     *                     skip checking {@code run}/{@code inject} targets
     */
    public ScriptChecker(Meta meta, Set<String> knownScripts) {
        this(meta, knownScripts, Set.of(), Set.of());
    }

    /**
     * @param extraCommands lower-case command names registered on the server but not in the meta (from Denizen
     *                      addons such as Depenizen): known, without argument-count checks
     * @param extraTagBases tag bases registered on the server but not in the meta
     */
    public ScriptChecker(Meta meta, Set<String> knownScripts, Set<String> extraCommands, Set<String> extraTagBases) {
        this(meta, knownScripts, extraCommands, extraTagBases, Limits.DEFAULTS);
    }

    /** @param limits how many findings are listed and how deep nested tags are followed */
    public ScriptChecker(Meta meta, Set<String> knownScripts, Set<String> extraCommands, Set<String> extraTagBases, Limits limits) {
        this.meta = meta;
        this.limits = limits;
        this.knownScripts = knownScripts;
        this.extraCommands = extraCommands;
        this.extraTagBases = extraTagBases;
        List<String> prefixes = new ArrayList<>();
        for (MetaEntry o : meta.all(MetaEntry.OBJECT)) {
            if (o.prefix != null && !o.prefix.equals("none") && o.prefix.matches("[a-z]+")) prefixes.add(o.prefix);
        }
        prefixes.sort(Comparator.comparingInt(String::length).reversed());
        objectNotation = Pattern.compile("(?<![\\w.@<])(?:" + String.join("|", prefixes) + ")@[\\w\\-]");
    }

    /**
     * The result of a check: findings sorted by line, and the script containers the file defines. The counts cover
     * every finding; {@code findings} holds at most {@link Limits#maxFindings()} of them (200 by default), the most
     * severe first chosen, and {@code truncated}
     * says how many were left out.
     */
    public record Result(List<Finding> findings, List<String> scripts, int errors, int warnings, int minor, int truncated) {
        public boolean ok() {
            return errors == 0;
        }
    }

    public Result check(String text) {
        findings.clear();
        tooDeepLine = 0;
        basicLines(text);
        MapNode root = ScriptTree.parse(text, findings);
        List<String> names = new ArrayList<>();
        for (Key c : root.keys.values()) names.add(c.raw().toLowerCase(Locale.ROOT));
        Set<String> local = new HashSet<>(names);
        for (Key c : root.keys.values()) container(c, local);
        findings.sort(Comparator.comparingInt(Finding::line));
        int e = 0;
        int w = 0;
        int m = 0;
        for (Finding f : findings) {
            switch (f.severity()) {
                case Finding.ERROR -> e++;
                case Finding.WARNING -> w++;
                default -> m++;
            }
        }
        int max = limits.maxFindings();
        int truncated = Math.max(0, findings.size() - max);
        List<Finding> out = findings;
        if (truncated > 0) {
            // Too many to list: keep errors before warnings before minor ones (each in line order), then show by line.
            List<Finding> bySeverity = new ArrayList<>(findings);
            bySeverity.sort(Comparator.comparingInt(ScriptChecker::rank));
            out = new ArrayList<>(bySeverity.subList(0, max));
            out.sort(Comparator.comparingInt(Finding::line));
        }
        return new Result(List.copyOf(out), names, e, w, m, truncated);
    }

    private static int rank(Finding f) {
        return switch (f.severity()) {
            case Finding.ERROR -> 0;
            case Finding.WARNING -> 1;
            default -> 2;
        };
    }

    private void add(Finding f) {
        findings.add(f);
    }

    // ---- whole-file line checks -------------------------------------------------------------------------------------

    private void basicLines(String text) {
        String[] lines = text.replace("\r", "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            String t = l.strip();
            if (t.startsWith("#")) continue;
            int n = i + 1;
            if (t.endsWith("{") || t.equals("}") || t.startsWith("- {")) {
                add(Finding.error(n, "brace_syntax", "Outdated { braced } syntax; use the modern 'colon:' syntax "
                        + "(https://guide.denizenscript.com/guides/troubleshooting/updates-since-videos.html#colon-syntax)."));
            }
            if (t.contains("<def[")) {
                add(Finding.warning(n, "old_defs", "Old <def[name]> syntax; write <[name]>."));
            }
            if (t.indexOf('§') >= 0) {
                add(Finding.minor(n, "color_code_misformat", "Don't use the section symbol for colours; use tags like <&c>, <red> or <&color[red]>."));
            }
            if (t.startsWith("- /")) {
                add(Finding.error(n, "slash_command", "Denizen commands have no leading '/'. To run a server command use `- execute as_server \"...\"`."));
            }
        }
    }

    // ---- containers -------------------------------------------------------------------------------------------------

    private void container(Key c, Set<String> localScripts) {
        String name = c.raw();
        String low = name.toLowerCase(Locale.ROOT);
        int line = c.line();
        if (!(c.value() instanceof MapNode body)) {
            add(Finding.error(line, "invalid_container", "Script `" + name + "` is invalid: it must hold keys (type: ..., and so on)."));
            return;
        }
        if (name.contains(" ")) add(Finding.minor(line, "spaced_script_name", "Script names should not contain spaces; use '_'."));
        else if (!SCRIPT_NAME_CHARS.matcher(low).matches()) add(Finding.minor(line, "non_alphanumeric_script_name", "Script names should use only letters, digits and '_'."));
        if (name.length() < 4) add(Finding.warning(line, "short_script_name", "Overly short script name; use a longer, unique name."));
        if (meta.command(low) != null || KINDS.containsKey(low)) {
            add(Finding.warning(line, "enumerated_script_name", "Dangerous script name: it is also a Denizen command or keyword."));
        }
        if (knownScripts != null && knownScripts.contains(low)) {
            add(Finding.error(line, "duplicate_script_name", "A script named `" + name + "` is already loaded from another file; script names are global."));
        }
        Key typeKey = body.get("type");
        if (typeKey == null || !(typeKey.value() instanceof Value typeValue)) {
            add(Finding.error(line, "no_type_key", "Script `" + name + "` has no 'type' key."));
            return;
        }
        String type = typeValue.text().toLowerCase(Locale.ROOT).strip();
        Kind kind = KINDS.get(type);
        if (kind == null) {
            add(Finding.error(typeKey.line(), "wrong_type", "Unknown script type `" + type + "`. Known: " + String.join(", ", new java.util.TreeSet<>(KINDS.keySet())) + "."));
            return;
        }
        for (String req : kind.required()) {
            if (body.get(req) == null) add(Finding.warning(typeKey.line(), "missing_key_" + type, "Missing required key `" + req + "` for a " + type + " script."));
        }
        for (String bad : kind.likelyBad()) {
            if (body.get(bad) != null) add(Finding.warning(body.get(bad).line(), "bad_key_" + type, "Unexpected key `" + bad + "` (probably doesn't belong in a " + type + " script)."));
        }
        Set<String> scriptDefs = new HashSet<>();
        Key defs = body.get("definitions");
        if (defs != null && defs.value() instanceof Value dv) {
            for (String d : dv.text().toLowerCase(Locale.ROOT).split("\\|")) {
                int br = d.indexOf('[');
                scriptDefs.add((br < 0 ? d : d.substring(0, br)).strip());
            }
        }
        for (Key k : body.keys.values()) {
            String key = k.raw().toLowerCase(Locale.ROOT);
            if (key.equals("debug") || key.equals("speed") || key.equals("type")) continue;
            Node v = k.value();
            if (v instanceof ListNode list) {
                if (matches(key, ALWAYS_DATA_KEYS) || type.equals("data")) basicList(list, false, k);
                else if (matches(key, kind.scriptKeys()) || ALWAYS_SCRIPT_KEYS.contains(key)) script(list, newContext(type, scriptDefs), localScripts);
                else if (matches(key, kind.listKeys())) basicList(list, true, k);
                else if (matches(key, kind.valueKeys())) add(Finding.warning(k.line(), "list_should_be_value", "Key `" + k.raw() + "` should be a single value, not a list."));
                else if (kind.strict()) add(Finding.warning(k.line(), "unknown_key_" + type, "Unexpected list key `" + k.raw() + "` for a " + type + " script."));
                else if (kind.randomScripts()) script(list, newContext(type, scriptDefs), localScripts);
                else basicList(list, true, k);
            } else if (v instanceof Value val) {
                Context ctx = new Context();
                if (type.equals("economy") && (key.equals("format") || key.equals("has"))) ctx.defs.add("amount");
                else if (type.equals("format") && key.equals("format")) ctx.defs.addAll(List.of("text", "name"));
                else if (type.equals("command") && key.equals("permission message")) ctx.defs.add("permission");
                else if (type.equals("data")) ctx.unknowable = true;
                if (matches(key, kind.valueKeys()) || key.equals("description")) dataLine(val.line(), val.text(), ctx);
                else if (matches(key, kind.listKeys()) || matches(key, kind.scriptKeys())) {
                    add(Finding.warning(k.line(), "bad_key_" + type, "Key `" + k.raw() + "` should be a list or script, not a single value."));
                } else if (kind.strict() && !key.equals("data")) {
                    add(Finding.warning(k.line(), "unknown_key_" + type, "Unexpected key `" + k.raw() + "` for a " + type + " script."));
                } else dataLine(val.line(), val.text(), ctx);
            } else if (v instanceof MapNode sub) {
                String star = key + ".*";
                boolean known = kind.valueKeys().contains(star) || kind.listKeys().contains(star) || kind.scriptKeys().contains(star)
                        || ALWAYS_SCRIPT_KEYS.contains(key) || kind.valueKeys().contains("*") || kind.listKeys().contains("*") || kind.scriptKeys().contains("*");
                boolean canBeScript = !type.equals("data") && !matches(key, ALWAYS_DATA_KEYS);
                if (known) subMaps(sub, canBeScript, star, kind, type, scriptDefs, localScripts);
                else if (kind.strict() && !key.equals("data")) add(Finding.warning(k.line(), "unknown_key_" + type, "Unexpected sub-map key `" + k.raw() + "` for a " + type + " script."));
                else subMaps(sub, canBeScript && !key.startsWith("definemap"), star, kind, type, scriptDefs, localScripts);
                if (key.equals("mechanisms") && (type.equals("item") || type.equals("entity"))) mechanismKeys(sub);
            }
        }
        switch (type) {
            case "command" -> commandScript(body);
            case "assignment" -> assignment(body);
            case "world" -> world(body);
            default -> { }
        }
    }

    private static boolean matches(String key, Set<String> set) {
        return set.contains(key) || set.contains(key + ".*") || set.contains("*");
    }

    private void subMaps(MapNode map, boolean canBeScript, String star, Kind kind, String type, Set<String> scriptDefs, Set<String> localScripts) {
        for (Key k : map.keys.values()) {
            Node v = k.value();
            if (v instanceof Value val) dataLine(val.line(), val.text(), null);
            else if (v instanceof ListNode list) {
                if (canBeScript && (kind.scriptKeys().contains(star) || (!kind.listKeys().contains(star) && kind.randomScripts()))) {
                    script(list, newContext(type, scriptDefs), localScripts);
                } else basicList(list, canBeScript, k);
            } else if (v instanceof MapNode inner) subMaps(inner, canBeScript, star, kind, type, scriptDefs, localScripts);
        }
    }

    private void basicList(ListNode list, boolean canBeScript, Key key) {
        for (Item it : list.items) {
            if (it.block() != null) {
                if (canBeScript) add(Finding.warning(key.line(), "script_should_be_list", "Key `" + key.raw() + "` holds a script where a data list was expected."));
                continue;
            }
            dataLine(it.line(), it.text(), null);
        }
    }

    private void dataLine(int line, String text, Context ctx) {
        argument(line, text, ctx, false, 0);
    }

    // ---- scripts and commands ---------------------------------------------------------------------------------------

    /** Definitions and save entries known at this point of a script. */
    static final class Context {
        final Set<String> defs = new HashSet<>();
        final Set<String> saves = new HashSet<>();
        boolean unknowable;
        boolean unknowableSaves;
    }

    private static Context newContext(String type, Set<String> scriptDefs) {
        Context c = new Context();
        c.defs.addAll(scriptDefs);
        if (type.equals("task")) c.defs.addAll(List.of("shot_entities", "last_entity", "location", "hit_entities"));
        else if (type.equals("economy")) c.defs.add("amount");
        for (int i = 1; i <= 10; i++) c.defs.add(String.valueOf(i));
        return c;
    }

    private void script(ListNode list, Context ctx, Set<String> localScripts) {
        // inject shares the caller's definitions: anything may be defined
        if (containsCommand(list, "inject")) {
            ctx.unknowable = true;
            ctx.unknowableSaves = true;
        }
        for (Item it : list.items) {
            command(it.line(), it.text(), ctx, localScripts);
            if (it.block() instanceof ListNode inner) script(inner, ctx, localScripts);
            else if (it.block() instanceof MapNode mapBlock) {
                if (!ScriptTree.firstWord(it.text()).equals("definemap")) {
                    add(Finding.warning(it.line(), "block_is_map", "The block under `" + ScriptTree.shorten(it.text()) + "` holds keys; a command block holds '- ' lines."));
                }
                for (Key k : mapBlock.keys.values()) if (k.value() instanceof Value v) dataLine(v.line(), v.text(), ctx);
            }
        }
    }

    private static boolean containsCommand(ListNode list, String name) {
        for (Item it : list.items) {
            if (ScriptTree.firstWord(it.text()).equals(name)) return true;
            if (it.block() instanceof ListNode inner && containsCommand(inner, name)) return true;
        }
        return false;
    }

    private void command(int line, String text, Context ctx, Set<String> localScripts) {
        objectNotation(line, text);
        String t = text.replace('\n', ' ').strip();
        int sp = t.indexOf(' ');
        String rawName = sp < 0 ? t : t.substring(0, sp);
        String name = rawName.toLowerCase(Locale.ROOT);
        if (name.startsWith("~") || name.startsWith("^")) name = name.substring(1);
        List<String> args = sp < 0 ? List.of() : buildArgs(line, t.substring(sp + 1));
        MetaEntry cmd = meta.command(name);
        if (cmd == null) {
            if (!name.equals("case") && !name.equals("default") && !extraCommands.contains(name)) {
                add(Finding.error(line, "unknown_command", "Unknown command `" + name + "` (typo? denizen_meta search finds commands)."));
            }
            for (String a : args) argument(line, a, ctx, true, 0);
            return;
        }
        if (cmd.deprecated != null && !cmd.deprecated.isBlank()) {
            add(Finding.error(line, "deprecated_command", "Command `" + cmd.name + "` is deprecated: " + oneLine(cmd.deprecated)));
        }
        int count = 0;
        for (String a : args) {
            String low = a.toLowerCase(Locale.ROOT);
            boolean skip = false;
            for (String p : ARG_PREFIXES_NOT_COUNTED) if (low.startsWith(p)) skip = true;
            if (!skip) count++;
        }
        int min = cmd.required == null ? 0 : cmd.required;
        if (count < min) {
            add(Finding.error(line, "too_few_args", "`" + cmd.name + "` needs at least " + min + " arguments; got " + count + ". Syntax: " + cmd.syntax));
        }
        if (cmd.maximum != null && count > cmd.maximum) {
            add(Finding.error(line, "too_many_args", "`" + cmd.name + "` takes at most " + cmd.maximum + " arguments; got " + count
                    + ". Did you forget 'quotes' around text with spaces? Syntax: " + cmd.syntax));
        }
        commandSpecifics(line, name, args, ctx, localScripts);
        for (String a : args) {
            String low = a.toLowerCase(Locale.ROOT);
            if (low.startsWith("save:")) {
                ctx.saves.add(low.substring(5));
                if (low.contains("<")) ctx.unknowableSaves = true;
            }
        }
        for (String a : args) argument(line, a, ctx, true, 0);
    }

    private void commandSpecifics(int line, String name, List<String> args, Context ctx, Set<String> localScripts) {
        switch (name) {
            case "define", "definemap" -> {
                if (!args.isEmpty()) {
                    String def = before(before(args.getFirst(), ":"), ".").toLowerCase(Locale.ROOT);
                    if (def.contains("<")) ctx.unknowable = true;
                    else ctx.defs.add(def);
                }
            }
            case "foreach", "repeat", "while" -> {
                if (!name.equals("while")) {
                    String as = "value";
                    for (String a : args) if (a.toLowerCase(Locale.ROOT).startsWith("as:")) as = a.substring(3);
                    if (as.contains("<")) ctx.unknowable = true;
                    ctx.defs.add(as.toLowerCase(Locale.ROOT));
                }
                if (!name.equals("repeat")) ctx.defs.add("loop_index");
                if (name.equals("foreach")) {
                    String key = "key";
                    for (String a : args) if (a.toLowerCase(Locale.ROOT).startsWith("key:")) key = a.substring(4);
                    ctx.defs.add(key.toLowerCase(Locale.ROOT));
                }
            }
            case "queue" -> {
                if (args.size() == 1 && (args.getFirst().equalsIgnoreCase("stop") || args.getFirst().equalsIgnoreCase("clear"))) {
                    add(Finding.minor(line, "queue_clear", "Old 'queue clear/stop'; use the `stop` command."));
                }
            }
            case "give" -> {
                for (String a : args) {
                    if (a.equals("<player>") || a.equals("<player.name>") || a.equals("<npc>")) {
                        add(Finding.warning(line, "give_player", "`give` already gives to the linked player; use to:<inventory> for someone else."));
                        break;
                    }
                }
            }
            case "run", "runlater", "inject" -> {
                if (knownScripts == null) return;
                for (String a : args) {
                    String low = a.toLowerCase(Locale.ROOT);
                    if (RUN_OPTIONS.contains(low) || low.contains(":") || low.contains(".")) continue;
                    if (!low.contains("<") && !localScripts.contains(low) && !knownScripts.contains(low)) {
                        add(Finding.warning(line, "unknown_script", "No script named `" + a + "` in this file or among the loaded scripts."));
                    }
                    break;
                }
            }
            case "adjust" -> {
                for (int i = 1; i < args.size(); i++) mechanismName(line, before(args.get(i), ":"));
            }
            default -> { }
        }
    }

    private void mechanismKeys(MapNode mechanisms) {
        for (Key k : mechanisms.keys.values()) mechanismName(k.line(), k.raw());
    }

    private void mechanismName(int line, String name) {
        String n = name.strip().toLowerCase(Locale.ROOT);
        if (n.isEmpty() || n.contains("<") || n.contains("[")) return;
        if (!meta.isMechanismName(n)) {
            add(Finding.warning(line, "unknown_mechanism", "Unknown mechanism `" + n + "` (denizen_meta mechanism lists the valid ones)."));
        }
    }

    /** Splits command arguments on spaces outside quotes and tags (SharpDenizenTools {@code BuildArgs}). */
    List<String> buildArgs(int line, String input) {
        String s = input.strip();
        List<String> out = new ArrayList<>();
        int start = 0;
        int len = s.length();
        char quote = 0;
        int firstQuote = -1;
        int inTags = 0;
        int inParams = 0;
        boolean fallback = false;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c == ' ' && quote == 0 && inTags == 0 && !fallback) {
                if (i > start) out.add(s.substring(start, i));
                start = i + 1;
            } else if (c == '<') {
                if (i + 1 < len && validTagStart(s.charAt(i + 1))) inTags++;
            } else if (c == '>' && inTags > 0) {
                inTags--;
                if (inTags == 0) fallback = false;
            } else if (c == '[' && inTags > 0) {
                inParams++;
            } else if (c == ']' && inParams > 0) {
                inParams--;
            } else if (c == '|' && i > 0 && s.charAt(i - 1) == '|' && inTags == 1) {
                fallback = true;
            } else if (c == '"' || c == '\'') {
                if (quote == 0 && inParams == 0) {
                    if (firstQuote < 0) firstQuote = i;
                    if (i == 0 || s.charAt(i - 1) == ' ') {
                        quote = c;
                        start = i + 1;
                    }
                } else if (quote == c && (i + 1 >= len || s.charAt(i + 1) == ' ')) {
                    quote = 0;
                    if (i >= start) {
                        String matched = s.substring(start, i);
                        out.add(matched);
                        int marks = 0;
                        boolean space = false;
                        for (char sc : matched.toCharArray()) {
                            if (sc == '<') marks++;
                            else if (sc == '>') marks--;
                            else if (sc == ' ' && marks == 0) space = true;
                        }
                        if (!(space || (marks != 0 && matched.contains(" "))) && !matched.endsWith(":")) {
                            add(Finding.minor(line, "bad_quotes", "Pointless quotes (the quoted argument has no spaces)."));
                        }
                    }
                    i++;
                    start = i + 1;
                }
            }
        }
        if (quote != 0) add(Finding.warning(line, "missing_quotes", "Uneven quotes (forgot to close a quote?)."));
        if (start < len) out.add(s.substring(start));
        return out;
    }

    private static boolean validTagStart(char c) {
        return Character.isLetterOrDigit(c) || c == '&' || c == '_' || c == '[';
    }

    // ---- arguments and tags -----------------------------------------------------------------------------------------

    private void objectNotation(int line, String text) {
        if (text.indexOf('@') < 0) return;
        if (objectNotation.matcher(text).find()) {
            add(Finding.warning(line, "raw_object_notation", "Raw object notation (like p@name); use the object's constructor tag instead, e.g. <player[name]>."));
        }
    }

    /** @param nesting how many tag parameters or fallbacks this text is inside; past {@link Limits#maxTagDepth()} it is not followed */
    private void argument(int line, String arg, Context ctx, boolean isCommand, int nesting) {
        if (nesting > limits.maxTagDepth()) {
            if (tooDeepLine != line) {
                tooDeepLine = line;
                add(Finding.warning(line, "tag_too_deep", "Tags are nested more than " + limits.maxTagDepth() + " deep; the inner ones were not checked."));
            }
            return;
        }
        if (!isCommand) objectNotation(line, arg);
        String a = arg.replace("<-", "al").replace(":->", "arr");
        if (arg.length() > 2 && count(a, '<') != count(a, '>')) {
            add(Finding.warning(line, "uneven_tags", "Uneven number of '<' and '>' (forgot to close a tag?)."));
        }
        int idx = a.indexOf('<');
        while (idx != -1) {
            int depth = 0;
            int end = -1;
            for (int i = idx; i < a.length(); i++) {
                if (a.charAt(i) == '<') depth++;
                else if (a.charAt(i) == '>') {
                    depth--;
                    if (depth == 0) {
                        end = i;
                        break;
                    }
                }
            }
            if (end == -1) break;
            tag(line, a.substring(idx + 1, end), ctx, nesting);
            idx = a.indexOf('<', end);
        }
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++;
        return n;
    }

    private void tag(int line, String tag, Context ctx, int nesting) {
        if (tag.isEmpty() || tag.startsWith(" ") || tag.startsWith("-") || tag.startsWith("=")) return; // a comparison, not a tag
        TagText parsed = TagText.parse(tag);
        for (String err : parsed.errors) add(Finding.warning(line, "tag_format_break", "Tag <" + ScriptTree.shorten(tag) + ">: " + err + "."));
        if (parsed.parts.isEmpty()) return;
        TagText.Part base = parsed.parts.getFirst();
        String b = base.text;
        if (!b.isEmpty() && !meta.isTagBase(b) && !extraTagBases.contains(b)) {
            add(Finding.warning(line, "bad_tag_base", "Unknown tag base `" + b + "` in <" + ScriptTree.shorten(tag) + "> (denizen_meta tag finds valid tags)."));
        } else if (b.endsWith("tag") && meta.objectType(b) != null) {
            add(Finding.warning(line, "xtag_notation", "`" + b + "` is documentation notation; use a real tag base (e.g. <player>, not <PlayerTag>)."));
        }
        if ((b.isEmpty() || b.equals("definition")) && base.parameter != null && ctx != null && !ctx.unknowable) {
            String def = before(base.parameter.toLowerCase(Locale.ROOT), ".");
            if (!def.contains("<") && !ctx.defs.contains(def)) {
                add(Finding.warning(line, "def_of_nothing", "Definition <[" + def + "]> is never defined before this line (typo?)."));
            }
        } else if (b.equals("entry") && base.parameter != null && ctx != null && !ctx.unknowableSaves) {
            String e = base.parameter.toLowerCase(Locale.ROOT);
            if (!e.contains("<") && !ctx.saves.contains(e)) {
                add(Finding.warning(line, "entry_of_nothing", "entry[" + e + "] refers to no save:" + e + " argument above."));
            }
        }
        for (int i = 1; i < parsed.parts.size(); i++) {
            TagText.Part p = parsed.parts.get(i);
            if (!meta.isTagPart(p.text) && !(i == 1 && (b.equals("entry") || b.equals("context")))) {
                add(Finding.warning(line, "bad_tag_part", "Unknown tag part `" + p.text + "` in <" + ScriptTree.shorten(tag) + ">."));
            } else {
                String dep = meta.tagDeprecation(p.text);
                if (dep != null && i > 0) add(Finding.minor(line, "deprecated_tag_part", "Tag part `" + p.text + "` is deprecated: " + oneLine(dep)));
            }
        }
        for (TagText.Part p : parsed.parts) if (p.parameter != null) argument(line, p.parameter, ctx, false, nesting + 1);
        if (parsed.fallback != null) argument(line, parsed.fallback, ctx, false, nesting + 1);
    }

    // ---- per-type checks --------------------------------------------------------------------------------------------

    private void commandScript(MapNode body) {
        Key name = body.get("name");
        Key usage = body.get("usage");
        if (name != null && name.value() instanceof Value n && usage != null && usage.value() instanceof Value u) {
            if (!u.text().startsWith("/" + n.text() + " ") && !u.text().equals("/" + n.text())) {
                add(Finding.minor(u.line(), "command_script_usage", "`usage` should start with /" + n.text() + " (name is what players type; usage is for /help)."));
            }
        }
        Key aliases = body.get("aliases");
        if (name != null && name.value() instanceof Value n && aliases != null && aliases.value() instanceof ListNode al) {
            for (Item it : al.items) {
                if (it.text().equalsIgnoreCase(n.text())) add(Finding.warning(it.line(), "command_script_aliasname", "An alias equal to the command's name does nothing."));
            }
        }
    }

    private void assignment(MapNode body) {
        Key actions = body.get("actions");
        if (actions == null || !(actions.value() instanceof MapNode map)) return;
        for (Key k : map.keys.values()) {
            if (k.raw().contains("@")) add(Finding.warning(k.line(), "action_object_notation", "Object notation is not allowed in action lines."));
            if (meta.action(k.raw()) == null) {
                add(Finding.warning(k.line(), "action_missing", "Unknown assignment action `" + k.raw() + "` (denizen_meta search with type action lists them)."));
            }
        }
    }

    private void world(MapNode body) {
        Key events = body.get("events");
        if (events == null) return;
        if (!(events.value() instanceof MapNode map)) {
            add(Finding.error(events.line(), "events_not_map", "`events:` must hold event lines ending in ':' (on player breaks block: ...)."));
            return;
        }
        for (Key k : map.keys.values()) {
            String raw = k.raw();
            String low = raw.toLowerCase(Locale.ROOT);
            if (!low.startsWith("on ") && !low.startsWith("after ")) {
                add(Finding.error(k.line(), "event_prefix", "Event lines start with 'on ' or 'after ': `" + ScriptTree.shorten(raw) + "`."));
                continue;
            }
            if (raw.contains("@") && objectNotation.matcher(raw).find()) {
                add(Finding.warning(k.line(), "event_object_notation", "Object notation is not allowed in event lines."));
            }
            List<Meta.EventMatch> matches = meta.matchEvent(raw);
            if (matches.isEmpty()) {
                add(Finding.warning(k.line(), "event_missing", "No documented event matches `" + ScriptTree.shorten(raw) + "` (denizen_meta event checks a line)."));
                continue;
            }
            Meta.EventMatch best = matches.getFirst();
            if (best.score() <= 3) {
                add(Finding.warning(k.line(), "event_missing", "No documented event matches `" + ScriptTree.shorten(raw) + "`; closest: `"
                        + best.event().name + "` (incomplete?)."));
                continue;
            }
            Meta.EventLine el = meta.eventLine(Meta.stripOn(raw));
            for (Map.Entry<String, String> sw : el.switches().entrySet()) {
                String s = sw.getKey();
                String v = sw.getValue().toLowerCase(Locale.ROOT);
                if ((s.equals("cancelled") || s.equals("ignorecancelled")) && !v.equals("true") && !v.equals("false")) {
                    add(Finding.warning(k.line(), "bad_switch_value", "'" + s + "' must be true or false."));
                } else if ((s.equals("priority") || s.equals("chance")) && !isNumber(v)) {
                    add(Finding.warning(k.line(), "bad_switch_value", "'" + s + "' must be a number."));
                }
            }
            for (String s : best.unknownSwitches()) {
                add(Finding.warning(k.line(), "unknown_switch", "Switch `" + s + ":` is not known for `" + best.event().name + "`."));
            }
        }
    }

    private static boolean isNumber(String s) {
        try {
            Double.parseDouble(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String before(String s, String sep) {
        int i = s.indexOf(sep);
        return i < 0 ? s : s.substring(0, i);
    }

    private static String oneLine(String s) {
        String t = s.replace('\n', ' ').strip();
        return t.length() > 200 ? t.substring(0, 197) + "..." : t;
    }
}
