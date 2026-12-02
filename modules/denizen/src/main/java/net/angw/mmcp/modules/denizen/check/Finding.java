package net.angw.mmcp.modules.denizen.check;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One problem in a script. {@code error}: Denizen will refuse or misread the script; {@code warning}: very likely a
 * mistake; {@code minor}: style or old syntax. Lines are 1-based (0 = the whole file).
 */
public record Finding(int line, String severity, String code, String message) {
    public static final String ERROR = "error";
    public static final String WARNING = "warning";
    public static final String MINOR = "minor";

    static Finding error(int line, String code, String message) {
        return new Finding(line, ERROR, code, message);
    }

    static Finding warning(int line, String code, String message) {
        return new Finding(line, WARNING, code, message);
    }

    static Finding minor(int line, String code, String message) {
        return new Finding(line, MINOR, code, message);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("line", line);
        m.put("severity", severity);
        m.put("code", code);
        m.put("message", message);
        return m;
    }
}
