package net.angw.mmcp.modules.executableitems;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.angw.mmcp.api.ToolError;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Item files as plain trees: Bukkit's YAML reader and writer (the same ExecutableItems uses), converted to and from
 * nested maps so the models need no Bukkit types.
 */
final class EiYaml {
    private EiYaml() {}

    static Map<String, Object> parse(String text, String what) {
        YamlConfiguration c = new YamlConfiguration();
        try {
            c.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw ToolError.invalid(what + " is not valid YAML: " + firstLine(e.getMessage()));
        }
        return tree(c);
    }

    static Map<String, Object> tree(ConfigurationSection s) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : s.getKeys(false)) m.put(k, value(s.get(k)));
        return m;
    }

    private static Object value(Object v) {
        if (v instanceof ConfigurationSection cs) return tree(cs);
        if (v instanceof Map<?, ?> mm) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : mm.entrySet()) out.put(String.valueOf(e.getKey()), value(e.getValue()));
            return out;
        }
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>();
            for (Object o : l) out.add(value(o));
            return out;
        }
        return v;
    }

    static YamlConfiguration config(Map<String, Object> tree) {
        YamlConfiguration c = new YamlConfiguration();
        fill(c, tree);
        return c;
    }

    private static void fill(ConfigurationSection s, Map<String, Object> tree) {
        for (Map.Entry<String, Object> e : tree.entrySet()) {
            if (e.getValue() instanceof Map<?, ?> mm) {
                fill(s.createSection(e.getKey()), ItemModel.map(mm));
            } else {
                s.set(e.getKey(), e.getValue());
            }
        }
    }

    static String dump(Map<String, Object> tree) {
        return config(tree).saveToString();
    }

    private static String firstLine(String s) {
        if (s == null) return "parse error";
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl);
    }
}
