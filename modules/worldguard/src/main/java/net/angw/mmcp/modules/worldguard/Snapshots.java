package net.angw.mmcp.modules.worldguard;

import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.managers.storage.StorageException;
import com.sk89q.worldguard.protection.managers.storage.file.YamlRegionFile;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import org.bukkit.Bukkit;

/**
 * One region's state as an MMCP backup, independent of WorldGuard's storage driver (YAML or SQL): the region in
 * WorldGuard's own YAML format ({@link YamlRegionFile}, so every flag, custom ones included, round-trips) plus a small
 * properties file with what that format cannot say about one region alone: its world, whether it existed, its parent
 * and its children. A region that did not exist is a snapshot too: restoring it removes the region (undoes a create).
 */
final class Snapshots {
    static final int FORMAT = 1;
    private final AddonServices s;

    Snapshots(AddonServices s) {
        this.s = s;
    }

    /** @param copy a detached copy without parent, or null when the region did not exist */
    record Snap(String world, String id, ProtectedRegion copy, String parent, List<String> children) {
    }

    /** @param region the region as backed up (no parent set), or null when it did not exist */
    record Loaded(Backups.Backup backup, String world, String id, ProtectedRegion region, String parent, List<String> children) {
    }

    /** Main thread. */
    static Snap take(String world, RegionManager rm, String id) {
        ProtectedRegion r = rm.getRegion(id);
        if (r == null) return new Snap(world, id, null, null, List.of());
        List<String> children = new ArrayList<>();
        for (ProtectedRegion x : rm.getRegions().values()) {
            if (x.getParent() == r) children.add(x.getId());
        }
        return new Snap(world, r.getId(), copy(r), r.getParent() == null ? null : r.getParent().getId(), children);
    }

    /** A copy that later edits of {@code r} do not reach (own owner/member domains and flag map), without parent. */
    static ProtectedRegion copy(ProtectedRegion r) {
        ProtectedRegion c;
        if (r instanceof GlobalProtectedRegion) {
            c = new GlobalProtectedRegion(r.getId());
        } else if (r instanceof ProtectedCuboidRegion) {
            c = new ProtectedCuboidRegion(r.getId(), r.getMinimumPoint(), r.getMaximumPoint());
        } else if (r instanceof ProtectedPolygonalRegion) {
            c = new ProtectedPolygonalRegion(r.getId(), new ArrayList<>(r.getPoints()), r.getMinimumPoint().y(), r.getMaximumPoint().y());
        } else {
            throw new ToolError(ErrorCode.UNSUPPORTED, "Regions of type " + r.getType().getName() + " cannot be backed up");
        }
        c.setOwners(new DefaultDomain(r.getOwners()));
        c.setMembers(new DefaultDomain(r.getMembers()));
        c.setFlags(new HashMap<>(r.getFlags()));
        c.setPriority(r.getPriority());
        return c;
    }

    /** Writes the snapshot and stores it as a backup; returns the backup id. Off the server thread. */
    synchronized String save(String label, Snap snap) throws IOException {
        Path dir = s.dataDir().toAbsolutePath().normalize().resolve("snapshots");
        Files.createDirectories(dir);
        String base = Shapes.fileName(snap.world()) + "__" + Shapes.fileName(snap.id());
        Path yml = dir.resolve(base + ".yml");
        Path meta = dir.resolve(base + ".properties");
        try {
            new YamlRegionFile("mmcp-backup", yml.toFile()).saveAll(snap.copy() == null ? Set.of() : Set.of(snap.copy()));
            Properties p = new Properties();
            p.setProperty("format", String.valueOf(FORMAT));
            p.setProperty("world", snap.world());
            p.setProperty("region", snap.id());
            p.setProperty("existed", String.valueOf(snap.copy() != null));
            if (snap.parent() != null) p.setProperty("parent", snap.parent());
            p.setProperty("children", String.valueOf(snap.children().size()));
            for (int i = 0; i < snap.children().size(); i++) p.setProperty("child." + i, snap.children().get(i));
            StringWriter w = new StringWriter();
            p.store(w, null);
            // Without the date comment Properties writes, so an unchanged region gives an identical (deduplicated) backup.
            StringBuilder text = new StringBuilder();
            for (String line : w.toString().split("\\R")) {
                if (!line.startsWith("#") && !line.isBlank()) text.append(line).append('\n');
            }
            Files.writeString(meta, text.toString(), StandardCharsets.UTF_8);
            Path server = Bukkit.getPluginsFolder().getAbsoluteFile().toPath().normalize().getParent();
            return s.backups().save(label, List.of(rel(server, meta), rel(server, yml))).id();
        } catch (StorageException e) {
            throw new IOException("Could not write the region snapshot: " + e.getMessage(), e);
        } finally {
            Files.deleteIfExists(yml);
            Files.deleteIfExists(meta);
        }
    }

    /** Reads a snapshot back. Off the server thread. */
    Loaded load(String backupId) throws Exception {
        Backups.Backup b = s.backups().get(backupId)
                .orElseThrow(() -> ToolError.notFound("No backup " + backupId, "worldguard_query action=backups"));
        Path meta = null;
        Path yml = null;
        for (String f : b.files()) {
            if (f.endsWith(".properties")) meta = s.backups().file(b, f);
            else if (f.endsWith(".yml")) yml = s.backups().file(b, f);
        }
        if (meta == null || !Files.isRegularFile(meta)) throw ToolError.notFound("Backup " + backupId + " holds no region snapshot");
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(meta, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        if (!String.valueOf(FORMAT).equals(p.getProperty("format"))) throw ToolError.invalid("Backup " + backupId + " has an unknown snapshot format");
        String world = p.getProperty("world");
        String id = p.getProperty("region");
        List<String> children = new ArrayList<>();
        int n = Integer.parseInt(p.getProperty("children", "0"));
        for (int i = 0; i < n; i++) {
            String c = p.getProperty("child." + i);
            if (c != null) children.add(c);
        }
        ProtectedRegion region = null;
        if (Boolean.parseBoolean(p.getProperty("existed"))) {
            if (yml == null || !Files.isRegularFile(yml)) throw ToolError.notFound("Backup " + backupId + " is missing its region file");
            for (ProtectedRegion r : new YamlRegionFile("mmcp-restore", yml.toFile()).loadAll(WorldGuard.getInstance().getFlagRegistry())) {
                if (r.getId().equalsIgnoreCase(id)) region = r;
            }
            if (region == null) throw ToolError.notFound("Backup " + backupId + " does not hold region " + id);
        }
        return new Loaded(b, world, id, region, p.getProperty("parent"), children);
    }

    private static String rel(Path server, Path file) {
        return server.relativize(file).toString().replace('\\', '/');
    }
}
