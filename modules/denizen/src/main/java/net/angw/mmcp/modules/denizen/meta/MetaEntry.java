package net.angw.mmcp.modules.denizen.meta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One entry of Denizen's meta documentation (a {@code // <--[type] ... // -->} block in Denizen's sources): a command,
 * tag, event, mechanism, object type, language, action or data value set. One class for every type keeps the JSON
 * flat; fields a type does not use stay null and are left out of the JSON.
 *
 * <p>Field meanings follow SharpDenizenTools' {@code MetaObjects} (MIT), whose parsing rules {@link MetaSourceParser}
 * ports.
 */
public final class MetaEntry {
    public static final String COMMAND = "command";
    public static final String TAG = "tag";
    public static final String EVENT = "event";
    public static final String MECHANISM = "mechanism";
    public static final String OBJECT = "objecttype";
    public static final String LANGUAGE = "language";
    public static final String ACTION = "action";
    public static final String DATA = "data";

    public String type;
    /** Commands, languages, object types: {@code @name}. Tags: the full attribute. Events/actions: the first line. Mechanisms: {@code Object.name}. */
    public String name;
    public String group;
    public String plugin;
    public String deprecated;
    public List<String> warnings;
    public List<String> synonyms;
    /** Link to the source line on GitHub (at the pinned commit). */
    public String source;
    public String description;

    // command
    public String syntax;
    @com.google.gson.annotations.SerializedName("short")
    public String shortDescription;
    public Integer required;
    public Integer maximum;
    public List<String> usages;
    public String guide;

    // command, mechanism: related tags
    public List<String> tags;

    // tag
    public String returns;
    public String mechanism;

    // tag, event, mechanism, property
    public List<String> examples;

    // event
    public List<String> events;
    public List<String> switches;
    public String triggers;
    public List<String> context;
    public List<String> determine;
    public String player;
    public String npc;
    public Boolean cancellable;
    public Boolean location;

    // action
    public List<String> actions;

    // mechanism
    public String object;
    public String input;

    // object type
    public String prefix;
    public String base;
    @com.google.gson.annotations.SerializedName("implements")
    public List<String> implementsTypes;
    public String format;
    public String matchable;

    // data
    public List<String> values;

    /** Every key as written, in order (used while loading for {@code extension} blocks; not saved). */
    public transient Map<String, List<String>> raw = new LinkedHashMap<>();

    static List<String> add(List<String> list, String value) {
        List<String> l = list == null ? new ArrayList<>() : list;
        l.add(value);
        return l;
    }

    /**
     * Lower-case name used for lookups. Tags: the attribute without {@code <>} and {@code [...]} parameters.
     * Mechanisms: {@code object.name}.
     */
    public String cleanName() {
        if (TAG.equals(type)) return MetaSourceParser.cleanTag(name).toLowerCase(java.util.Locale.ROOT);
        if (MECHANISM.equals(type)) return fullName().toLowerCase(java.util.Locale.ROOT);
        return name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
    }

    /** Mechanisms: {@code Object.name}; everything else: {@link #name}. */
    public String fullName() {
        return MECHANISM.equals(type) && object != null ? object + "." + name : name;
    }

    /** The part of a tag's clean name before the first dot ({@code playertag} for {@code <PlayerTag.name>}). */
    public String tagBase() {
        String c = cleanName();
        int dot = c.indexOf('.');
        return dot < 0 ? c : c.substring(0, dot);
    }

    @Override
    public String toString() {
        return type + " " + name;
    }
}
