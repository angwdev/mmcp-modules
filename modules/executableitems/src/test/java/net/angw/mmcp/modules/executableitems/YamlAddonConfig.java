package net.angw.mmcp.modules.executableitems;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.angw.mmcp.api.AddonConfig;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** An {@link AddonConfig} over YAML text, with the getters' semantics of MMCP's own (defaults, clamping). Tests only. */
final class YamlAddonConfig implements AddonConfig {
    private final YamlConfiguration cfg = new YamlConfiguration();

    YamlAddonConfig(String yaml) {
        try {
            cfg.loadFromString(yaml);
        } catch (InvalidConfigurationException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** The jar's bundled config.yml. */
    static YamlAddonConfig bundled() {
        try (InputStream in = YamlAddonConfig.class.getResourceAsStream("/config.yml")) {
            if (in == null) throw new IllegalStateException("no config.yml on the classpath");
            return new YamlAddonConfig(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public boolean contains(String path) {
        return cfg.contains(path);
    }

    @Override
    public boolean getBoolean(String path, boolean def) {
        return cfg.get(path) instanceof Boolean b ? b : def;
    }

    @Override
    public String getString(String path, String def) {
        Object v = cfg.get(path);
        return v == null || v instanceof ConfigurationSection || v instanceof List<?> ? def : v.toString().trim();
    }

    @Override
    public int getInt(String path, int def, int min, int max) {
        return (int) getLong(path, def, min, max);
    }

    @Override
    public long getLong(String path, long def, long min, long max) {
        return Math.clamp(cfg.get(path) instanceof Number n ? n.longValue() : def, min, max);
    }

    @Override
    public double getDouble(String path, double def, double min, double max) {
        double n = cfg.get(path) instanceof Number x ? x.doubleValue() : def;
        return Math.clamp(Double.isNaN(n) ? def : n, min, max);
    }

    @Override
    public List<String> getStringList(String path, List<String> def) {
        if (!cfg.isList(path)) return def;
        List<String> out = new ArrayList<>();
        for (String s : cfg.getStringList(path)) if (s != null && !s.isBlank()) out.add(s.trim());
        return List.copyOf(out);
    }

    @Override
    public List<String> keys(String path) {
        ConfigurationSection s = path.isEmpty() ? cfg : cfg.getConfigurationSection(path);
        return s == null ? List.of() : List.copyOf(s.getKeys(false));
    }
}
