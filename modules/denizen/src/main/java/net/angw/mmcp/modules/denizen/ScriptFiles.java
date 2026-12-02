package net.angw.mmcp.modules.denizen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;

/**
 * The only place MMCP writes Denizen scripts: {@code plugins/Denizen/scripts/mmcp/}. Paths are relative to that folder,
 * at most four levels deep, letters, digits, '_' and '-' only, ending in {@code .dsc}. No {@code ..}, no absolute
 * paths, and no symbolic links anywhere between the folder and the file, so a write can never land outside it.
 * MMCP's own {@code file_write} keeps refusing the Denizen scripts folder; this ADMIN-only path is the way in.
 */
final class ScriptFiles {
    static final String FOLDER = "mmcp";
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9_-]{1,48}");
    private static final Pattern FILE = Pattern.compile("[A-Za-z0-9_-]{1,48}\\.dsc");
    /** Default of scripts.max-bytes in the module's config.yml. */
    static final int DEFAULT_MAX_BYTES = 256 * 1024;

    private ScriptFiles() {}

    /** INVALID_ARGUMENT when {@code content} is over {@code maxBytes} in UTF-8 (scripts.max-bytes). */
    static void checkSize(String content, int maxBytes) {
        if (content.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            throw ToolError.invalid("content is over " + size(maxBytes) + " (scripts.max-bytes in the module's config.yml)");
        }
    }

    /** A byte count for a message: "256 KB", "1.5 MB", "900 bytes". */
    static String size(long bytes) {
        if (bytes < 1024) return bytes + " bytes";
        if (bytes < 1024 * 1024) return trim(bytes / 1024d) + " KB";
        return trim(bytes / (1024d * 1024)) + " MB";
    }

    private static String trim(double d) {
        double r = Math.round(d * 10) / 10d;
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
    }

    /** Normalises {@code path} ({@code shop/greeter.dsc}; a leading {@code mmcp/} is accepted) or throws INVALID_ARGUMENT. */
    static String normalize(String path) {
        if (path == null || path.isBlank()) throw ToolError.invalid("path is required, e.g. greeter.dsc or shop/greeter.dsc");
        String p = path.strip().replace('\\', '/');
        if (p.startsWith("/") || p.contains("..") || p.contains("//") || p.contains(":")) {
            throw ToolError.invalid("path must be relative to plugins/Denizen/scripts/mmcp/, without '..': " + path);
        }
        if (p.startsWith(FOLDER + "/")) p = p.substring(FOLDER.length() + 1);
        String[] parts = p.split("/", -1);
        if (parts.length > 4) throw ToolError.invalid("path is too deep (at most 4 levels): " + path);
        for (int i = 0; i < parts.length; i++) {
            boolean last = i == parts.length - 1;
            if (!(last ? FILE : SEGMENT).matcher(parts[i]).matches()) {
                throw ToolError.invalid(last
                        ? "file name must be letters, digits, '_' or '-' and end in .dsc: " + parts[i]
                        : "folder names are letters, digits, '_' or '-': " + parts[i]);
            }
        }
        return String.join("/", parts);
    }

    /**
     * The file for {@code path} below {@code root} (the mmcp folder), after checking that neither the root nor any
     * existing folder or file on the way is a symbolic link. Does not create anything.
     */
    static Path resolve(Path root, String path) throws IOException {
        String rel = normalize(path);
        Path base = root.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(base)) throw refused(base);
        Path file = base.resolve(rel).normalize();
        if (!file.startsWith(base)) throw ToolError.invalid("path leaves the mmcp scripts folder: " + path);
        Path cur = base;
        for (Path part : base.relativize(file)) {
            cur = cur.resolve(part);
            if (Files.isSymbolicLink(cur)) throw refused(cur);
            if (Files.exists(cur, LinkOption.NOFOLLOW_LINKS) && !cur.equals(file) && !Files.isDirectory(cur, LinkOption.NOFOLLOW_LINKS)) {
                throw ToolError.invalid("not a folder: " + base.relativize(cur));
            }
        }
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw ToolError.invalid("not a regular file: " + rel);
        }
        if (Files.exists(base) && !base.toRealPath().equals(base.toRealPath(LinkOption.NOFOLLOW_LINKS))) throw refused(base);
        return file;
    }

    private static ToolError refused(Path p) {
        return new ToolError(ErrorCode.FORBIDDEN, "Symbolic link in the scripts path: " + p.getFileName(),
                "MMCP only writes real files under plugins/Denizen/scripts/mmcp/");
    }

    /** Every {@code .dsc} file below {@code root}, as relative paths, sorted; links are skipped. */
    static List<String> list(Path root) throws IOException {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return out;
        try (var s = Files.walk(root, 4)) {
            for (Path p : s.sorted().toList()) {
                if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS) && p.getFileName().toString().endsWith(".dsc")) {
                    out.add(root.relativize(p).toString().replace('\\', '/'));
                }
            }
        }
        return out;
    }
}
