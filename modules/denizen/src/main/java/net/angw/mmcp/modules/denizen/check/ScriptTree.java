package net.angw.mmcp.modules.denizen.check;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A Denizen script file as a tree with line numbers: maps of keys, plain values, and lists of command lines (a command
 * ending in ':' carries an indented block). Built by indentation, the way Denizen's YAML is written, so structure
 * mistakes come back as findings with the line they are on instead of one YAML exception.
 */
final class ScriptTree {
    /** Commands whose line ends with ':' and opens an indented block. */
    static final Set<String> BLOCK_COMMANDS = Set.of("if", "else", "foreach", "repeat", "while", "choose", "case", "default",
            "definemap", "waituntil", "sync", "async", "try", "catch", "elseif");

    sealed interface Node permits Value, MapNode, ListNode {}

    record Value(int line, String text) implements Node {}

    record Key(String raw, int line, Node value) {}

    static final class MapNode implements Node {
        final Map<String, Key> keys = new LinkedHashMap<>();
        final int line;

        MapNode(int line) {
            this.line = line;
        }

        Key get(String name) {
            return keys.get(name.toLowerCase(Locale.ROOT));
        }
    }

    record Item(int line, String text, Node block) {}

    static final class ListNode implements Node {
        final List<Item> items = new ArrayList<>();
    }

    private record Line(int number, int indent, String content) {}

    private final List<Line> lines = new ArrayList<>();
    private final List<Finding> findings;
    private int pos;

    private ScriptTree(List<Finding> findings) {
        this.findings = findings;
    }

    /** Parses {@code text}; structure problems are added to {@code findings}. Returns the top-level map (script containers). */
    static MapNode parse(String text, List<Finding> findings) {
        ScriptTree t = new ScriptTree(findings);
        String[] raw = text.replace("\r", "").split("\n", -1);
        for (int i = 0; i < raw.length; i++) {
            String l = raw[i];
            String stripped = l.strip();
            if (stripped.isEmpty() || stripped.startsWith("#")) continue;
            int indent = 0;
            boolean tab = false;
            while (indent < l.length() && (l.charAt(indent) == ' ' || l.charAt(indent) == '\t')) {
                if (l.charAt(indent) == '\t') tab = true;
                indent++;
            }
            if (tab) {
                findings.add(Finding.error(i + 1, "raw_tab_symbol", "Tab used for indentation; YAML only accepts spaces (use 2 or 4)."));
            }
            t.lines.add(new Line(i + 1, indent, stripped));
        }
        MapNode root = new MapNode(1);
        if (t.lines.isEmpty()) return root;
        Line first = t.lines.getFirst();
        if (first.indent() != 0) {
            findings.add(Finding.error(first.number(), "indented_start", "The first script line is indented; script names start at column 1."));
        }
        Node n = t.block(first.indent());
        if (n instanceof MapNode m) return m;
        findings.add(Finding.error(first.number(), "no_container", "The file starts with a list entry; it must start with a script name and a ':'."));
        return root;
    }

    private Node block(int indent) {
        Line first = lines.get(pos);
        return isListLine(first.content()) ? list(indent, false) : map(indent);
    }

    private static boolean isListLine(String content) {
        return content.equals("-") || content.startsWith("- ");
    }

    /** Skips lines indented deeper than {@code indent}; returns how many. */
    private int skipDeeper(int indent) {
        int n = 0;
        while (pos < lines.size() && lines.get(pos).indent() > indent) {
            pos++;
            n++;
        }
        return n;
    }

    private MapNode map(int indent) {
        MapNode map = new MapNode(lines.get(pos).number());
        while (pos < lines.size()) {
            Line l = lines.get(pos);
            if (l.indent() < indent) break;
            if (l.indent() > indent) {
                findings.add(Finding.warning(l.number(), "spacing_grew_weird", "Spacing grew for no reason (missing a ':' on the line above, or over-indented?)."));
                skipDeeper(indent);
                continue;
            }
            if (isListLine(l.content())) {
                findings.add(Finding.warning(l.number(), "weird_line_growth", "List entry where a key was expected (a ':' missing or misplaced above, or wrong indentation?)."));
                pos++;
                skipDeeper(indent);
                continue;
            }
            String[] kv = splitKey(l.content());
            pos++;
            if (kv == null) {
                findings.add(Finding.warning(l.number(), "identifier_missing_line", "Line purpose unknown: no ':' for a key and no '-' for a list entry."));
                skipDeeper(indent);
                continue;
            }
            String key = kv[0];
            if (key.contains("<")) findings.add(Finding.warning(l.number(), "tag_in_key", "Keys cannot contain tags."));
            Node value;
            if (!kv[1].isEmpty()) {
                value = new Value(l.number(), unquote(kv[1]));
                if (pos < lines.size() && lines.get(pos).indent() > indent) {
                    findings.add(Finding.warning(lines.get(pos).number(), "growing_spaces", "Indented lines under a key that already has a value."));
                    skipDeeper(indent);
                }
            } else if (pos < lines.size() && lines.get(pos).indent() > indent) {
                value = block(lines.get(pos).indent());
            } else if (pos < lines.size() && lines.get(pos).indent() == indent && isListLine(lines.get(pos).content())) {
                // YAML lets a key's list sit at the key's own indentation ("script:" then "- narrate ...")
                value = list(indent, true);
            } else {
                findings.add(Finding.error(l.number(), "empty_section", "Script section `" + key + "` is empty (add contents, or remove it)."));
                value = new ListNode();
            }
            String low = key.toLowerCase(Locale.ROOT);
            if (map.keys.containsKey(low)) {
                findings.add(Finding.error(l.number(), "duplicate_key", "Duplicate key `" + key + "`: a key of the same name already exists in this section."));
            } else {
                map.keys.put(low, new Key(key, l.number(), value));
            }
        }
        return map;
    }

    /** @param atKeyIndent the list sits at its key's indentation, so a key line at that indentation ends it */
    private ListNode list(int indent, boolean atKeyIndent) {
        ListNode list = new ListNode();
        while (pos < lines.size()) {
            Line l = lines.get(pos);
            if (l.indent() < indent) break;
            if (l.indent() > indent) {
                findings.add(Finding.warning(l.number(), "growing_spaces_in_script", "Spacing grew for no reason (missing a ':' at the end of the command above?)."));
                skipDeeper(indent);
                continue;
            }
            if (!isListLine(l.content())) {
                if (atKeyIndent) break;
                findings.add(Finding.warning(l.number(), "key_in_list", "Key where a list entry was expected (missing '- ' or wrong indentation?)."));
                pos++;
                skipDeeper(indent);
                continue;
            }
            String text = l.content().substring(1).strip();
            pos++;
            Node block = null;
            if (pos < lines.size() && lines.get(pos).indent() > indent) {
                if (text.endsWith(":")) {
                    block = block(lines.get(pos).indent());
                    text = text.substring(0, text.length() - 1).strip();
                } else {
                    findings.add(Finding.warning(lines.get(pos).number(), "growing_spaces_in_script",
                            "Indented lines under `" + shorten(text) + "`, which does not end with ':'."));
                    skipDeeper(indent);
                }
            } else if (text.endsWith(":") && BLOCK_COMMANDS.contains(firstWord(text))) {
                findings.add(Finding.error(l.number(), "empty_command_section", "`" + shorten(text) + "` opens a block, but nothing is indented under it."));
                text = text.substring(0, text.length() - 1).strip();
                block = new ListNode();
            }
            list.items.add(new Item(l.number(), text, block));
        }
        return list;
    }

    static String firstWord(String text) {
        String t = text.endsWith(":") ? text.substring(0, text.length() - 1) : text;
        int sp = t.indexOf(' ');
        String w = (sp < 0 ? t : t.substring(0, sp)).toLowerCase(Locale.ROOT);
        return w.startsWith("~") || w.startsWith("^") ? w.substring(1) : w;
    }

    /** {@code key: value}, {@code key:} or null when the line has no key. A ':' followed by a non-space stays in the key. */
    static String[] splitKey(String content) {
        int idx = content.indexOf(": ");
        if (idx >= 0) return new String[] {unquote(content.substring(0, idx).strip()), content.substring(idx + 2).strip()};
        if (content.endsWith(":")) return new String[] {unquote(content.substring(0, content.length() - 1).strip()), ""};
        return null;
    }

    static String unquote(String v) {
        if (v.length() >= 2 && (v.charAt(0) == '"' || v.charAt(0) == '\'') && v.charAt(v.length() - 1) == v.charAt(0)) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    static String shorten(String s) {
        return s.length() > 60 ? s.substring(0, 57) + "..." : s;
    }
}
