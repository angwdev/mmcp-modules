package net.angw.mmcp.modules.denizen.meta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The parts of one tag's inside text ({@code player.flag[x].size||0}): a port of SharpDenizenTools' {@code TagHelper.Parse}.
 * Parts are split on dots outside brackets; each may carry a {@code [parameter]}; {@code ||} starts the fallback.
 * Text is lower-cased, as Denizen's tag names are case-insensitive.
 */
public final class TagText {
    public static final class Part {
        public final String text;
        public String parameter;
        public final int start;

        Part(String text, int start) {
            this.text = text;
            this.start = start;
        }

        @Override
        public String toString() {
            return parameter == null ? text : text + "[" + parameter + "]";
        }
    }

    public final List<Part> parts = new ArrayList<>();
    public String fallback;
    public final List<String> errors = new ArrayList<>();

    private TagText() {}

    public static TagText parse(String tag) {
        TagText out = new TagText();
        String t = tag.toLowerCase(Locale.ROOT);
        int brackets = 0;
        int firstBracket = 0;
        int start = 0;
        boolean foundBracket = false;
        boolean misformat = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '[') {
                brackets++;
                if (brackets == 1) {
                    out.parts.add(new Part(t.substring(start, i).strip(), start));
                    foundBracket = true;
                    start = i;
                    firstBracket = i;
                }
            } else if (c == ']') {
                brackets--;
                if (brackets == -1) out.errors.add("too many ']' symbols");
                if (brackets == 0) out.parts.getLast().parameter = t.substring(firstBracket + 1, i);
            } else if (c == '.' && brackets == 0) {
                if (!foundBracket) out.parts.add(new Part(t.substring(start, i).strip(), start));
                foundBracket = false;
                start = i + 1;
            } else if (c == '|' && brackets == 0 && i + 1 < t.length() && t.charAt(i + 1) == '|') {
                if (!foundBracket) out.parts.add(new Part(t.substring(start, i).strip(), start));
                // i is an index into the lower-cased text, which can be longer than the original (U+0130 becomes two
                // characters); the original is only used when the two line up.
                out.fallback = t.length() == tag.length() ? tag.substring(i + 2) : t.substring(i + 2);
                return out;
            } else if (foundBracket && brackets == 0 && !misformat && !Character.isWhitespace(c)) {
                misformat = true;
                out.errors.add("text after a closing ']' before the next '.'");
            }
        }
        if (brackets > 0) out.errors.add("too many '[' symbols");
        if (!foundBracket) out.parts.add(new Part(t.substring(start).strip(), start));
        return out;
    }
}
