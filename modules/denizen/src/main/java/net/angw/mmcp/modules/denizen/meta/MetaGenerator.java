package net.angw.mmcp.modules.denizen.meta;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

/**
 * Build-time generator for the Denizen addon (run by {@code :addons:denizen:denizenMeta}):
 * <pre>
 * MetaGenerator --source DIR=LINK [--source DIR=LINK ...] --guide DIR=LINK --lock FILE --meta OUT.json.gz --docs OUTDIR
 * </pre>
 * Each {@code --source} is an unpacked source tree (Denizen, Denizen-Core) and the GitHub blob URL at the pinned
 * commit; every {@code .java} file below it is scanned for meta blocks. {@code --guide} is the Beginners Guide's
 * {@code source/} folder and the guide website. Writes the structured meta ({@link Meta#RESOURCE}) and one markdown
 * page per entry plus index pages and the guide chapters. Prints load errors; they do not fail the build (Denizen's own
 * meta has a few).
 */
public final class MetaGenerator {
    private MetaGenerator() {}

    public static void main(String[] args) throws IOException {
        List<String[]> sources = new ArrayList<>();
        String[] guide = null;
        Path lock = null;
        Path metaOut = null;
        Path docsOut = null;
        for (int i = 0; i + 1 < args.length; i += 2) {
            String v = args[i + 1];
            switch (args[i]) {
                case "--source" -> sources.add(v.split("=", 2));
                case "--guide" -> guide = v.split("=", 2);
                case "--lock" -> lock = Path.of(v);
                case "--meta" -> metaOut = Path.of(v);
                case "--docs" -> docsOut = Path.of(v);
                default -> throw new IllegalArgumentException("unknown option " + args[i]);
            }
        }
        if (sources.isEmpty() || metaOut == null || docsOut == null) {
            throw new IllegalArgumentException("usage: --source DIR=LINK ... [--guide DIR=LINK] [--lock FILE] --meta FILE --docs DIR");
        }

        MetaSourceParser parser = new MetaSourceParser();
        int files = 0;
        for (String[] s : sources) {
            Path root = Path.of(s[0]);
            List<Path> javas;
            try (Stream<Path> w = Files.walk(root)) {
                javas = w.filter(p -> p.toString().endsWith(".java") && Files.isRegularFile(p)).sorted().toList();
            }
            for (Path p : javas) {
                String rel = root.relativize(p).toString().replace('\\', '/');
                parser.parseFile(s[1] + "/" + rel, Files.readAllLines(p, StandardCharsets.UTF_8));
                files++;
            }
        }
        MetaSourceParser.Result r = parser.finish();

        Meta.Data data = new Meta.Data();
        data.entries.addAll(r.entries());
        data.data.putAll(r.dataValues());
        if (lock != null) {
            Properties p = new Properties();
            p.load(new StringReader(Files.readString(lock, StandardCharsets.UTF_8)));
            for (String k : p.stringPropertyNames()) data.sources.put(k, p.getProperty(k));
        }
        Files.createDirectories(metaOut.getParent());
        try (OutputStream os = new GZIPOutputStream(Files.newOutputStream(metaOut));
             Writer w = new OutputStreamWriter(os, StandardCharsets.UTF_8)) {
            Meta.write(data, w);
        }

        Meta meta = new Meta(data);
        MetaPages pages = new MetaPages(meta);
        if (Files.isDirectory(docsOut)) deleteTree(docsOut);
        Files.createDirectories(docsOut);
        int written = 0;
        for (MetaEntry e : meta.entries()) {
            write(docsOut, pages.path(e), pages.page(e));
            written++;
        }
        for (Map.Entry<String, String> idx : pages.indexes().entrySet()) {
            write(docsOut, idx.getKey(), idx.getValue());
            written++;
        }
        if (guide != null) written += guidePages(Path.of(guide[0]), guide[1], docsOut);

        Map<String, Integer> counts = new TreeMap<>();
        for (MetaEntry e : meta.entries()) counts.merge(e.type, 1, Integer::sum);
        System.out.println("denizen meta: " + files + " source files, " + counts + ", " + r.errors().size() + " load errors, "
                + written + " pages");
        for (String err : r.errors()) System.out.println("  meta: " + err);
    }

    /** The Beginners Guide's chapters as {@code guide/<path>}, each headed with its page on the guide website. */
    private static int guidePages(Path src, String site, Path out) throws IOException {
        Path guides = src.resolve("guides");
        List<Path> mds;
        try (Stream<Path> w = Files.walk(guides)) {
            mds = w.filter(p -> p.toString().endsWith(".md") && Files.isRegularFile(p)).sorted().toList();
        }
        StringBuilder index = new StringBuilder("# Denizen Beginner's Guide\n\nThe official guide (<" + site + ">), chapter by "
                + "chapter. Read it in order when new to Denizen; `denizen-write-a-script` points at the chapters that matter most.\n\n");
        String section = null;
        for (Path p : mds) {
            String rel = guides.relativize(p).toString().replace('\\', '/');
            String path = "guide/" + rel.substring(0, rel.length() - 3);
            String md = Files.readString(p, StandardCharsets.UTF_8);
            String url = site + "guides/" + rel.substring(0, rel.length() - 3) + ".html";
            write(out, path, md.strip() + "\n\n---\nFrom the Denizen Beginner's Guide (MIT): <" + url + ">\n");
            String dir = rel.contains("/") ? rel.substring(0, rel.indexOf('/')) : "";
            if (!dir.equals(section)) {
                index.append("\n## ").append(dir).append("\n\n");
                section = dir;
            }
            index.append("- ").append(title(md, rel)).append(" · `").append(MetaPages.URI).append(path).append("`\n");
        }
        write(out, "guide", index.toString());
        return mds.size() + 1;
    }

    private static String title(String md, String fallback) {
        for (String l : md.split("\n")) {
            if (l.startsWith("# ")) return l.substring(2).strip();
        }
        return fallback;
    }

    private static void write(Path root, String page, String text) throws IOException {
        Path f = root.resolve(page + ".md");
        Files.createDirectories(f.getParent());
        Files.writeString(f, text, StandardCharsets.UTF_8);
    }

    private static void deleteTree(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList()) Files.delete(p);
        }
    }
}
