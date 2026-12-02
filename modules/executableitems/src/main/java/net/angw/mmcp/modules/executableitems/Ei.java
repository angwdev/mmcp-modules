package net.angw.mmcp.modules.executableitems;

import com.ssomar.executableitems.ExecutableItems;
import com.ssomar.executableitems.executableitems.ExecutableItem;
import com.ssomar.executableitems.executableitems.ExecutableItemLoader;
import com.ssomar.executableitems.executableitems.activators.Option;
import com.ssomar.executableitems.executableitems.manager.ExecutableItemsManager;
import com.ssomar.score.commands.runnable.CommandManager;
import com.ssomar.score.commands.runnable.SCommand;
import com.ssomar.score.commands.runnable.block.BlockCommandManager;
import com.ssomar.score.commands.runnable.entity.EntityCommandManager;
import com.ssomar.score.commands.runnable.item.ItemCommandManager;
import com.ssomar.score.commands.runnable.player.PlayerCommandManager;
import com.ssomar.score.sobject.sactivator.SOption;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.angw.mmcp.modules.executableitems.MiniCommands.Cmd;
import net.angw.mmcp.modules.executableitems.MiniCommands.ListKind;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;

/**
 * Shared ExecutableItems plumbing: finding items and their files, the live catalogs (mini-commands, triggers), and the
 * one write path every mutating tool uses: check with ExecutableItems' own loader, back up, write the file atomically,
 * reload that item, and read back what ExecutableItems made of it (every load rewrites the file).
 *
 * <p>Calls go straight to ExecutableItems' and SCore's classes from compiled code. Never look their methods up by
 * reflection: {@code ExecutableItemsManager.class.getMethod(...)} throws NoClassDefFoundError when ExecutableBlocks is
 * not installed.
 */
final class Ei {
    final AddonServices s;
    /** One mutating call at a time: each is a read, a check, a backup and a write spread over several server ticks. */
    final Object writeLock = new Object();
    private volatile MiniCommands.Registry registry;
    private volatile ActivatorModel.Triggers triggers;

    Ei(AddonServices s) {
        this.s = s;
    }

    static ExecutableItemsManager manager() {
        return ExecutableItemsManager.getInstance();
    }

    static ExecutableItemLoader loader() {
        return ExecutableItemLoader.getInstance();
    }

    static boolean premium() {
        return !ExecutableItems.plugin.isLotOfWork();
    }

    static Path itemsDir() {
        return ExecutableItems.getPluginSt().getDataFolder().getAbsoluteFile().toPath().resolve("items");
    }

    /** The folder new items go to: items/&lt;items.folder&gt; (default items/mmcp). */
    Path newItemsDir() {
        return itemsDir().resolve(settings().itemsFolder());
    }

    /** The settings in the module's config.yml, read now (so {@code /mmcp reload} applies them). */
    Settings settings() {
        return Settings.read(s.config());
    }

    private static Path serverDir() {
        return ExecutableItems.getPluginSt().getDataFolder().getAbsoluteFile().toPath().getParent().getParent();
    }

    /** A server-relative path (from a backup) as an absolute path; null unless it is an item file under items/. */
    static Path itemFileFromRel(String rel) {
        Path p = serverDir().resolve(rel).toAbsolutePath().normalize();
        return p.startsWith(itemsDir()) && p.getFileName().toString().endsWith(".yml") ? p : null;
    }

    static String idOf(Path itemFile) {
        String n = itemFile.getFileName().toString();
        return n.substring(0, n.length() - ".yml".length());
    }

    /** Server-relative path (what backups record). */
    static String rel(Path p) {
        return serverDir().relativize(p.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    /** Main thread: the loaded item, or NOT_FOUND. */
    static ExecutableItem item(String id) {
        Optional<ExecutableItem> o = manager().getLoadedObjectWithID(id);
        if (o.isEmpty()) throw ToolError.notFound("No ExecutableItem '" + id + "'", "ei_query action=list");
        return o.get();
    }

    /** Main thread: the item's file (loaded or not), or null. Only files under items/ count. */
    static Path fileOf(String id) {
        Optional<ExecutableItem> o = manager().getLoadedObjectWithID(id);
        if (o.isPresent() && o.get().getPath() != null && !o.get().getPath().isEmpty()) {
            Path p = Path.of(o.get().getPath()).toAbsolutePath().normalize();
            if (p.startsWith(itemsDir()) && Files.isRegularFile(p)) return p;
        }
        if (!Files.isDirectory(itemsDir())) return null;
        File f = loader().searchFileOfObject(id);
        if (f == null) return null;
        Path p = f.toPath().toAbsolutePath().normalize();
        return p.startsWith(itemsDir()) ? p : null;
    }

    /** Main thread: the item's file, or NOT_FOUND (an item from a premium pack or a default has no file to edit). */
    static Path requireFile(String id) {
        Path p = fileOf(id);
        if (p == null) {
            if (manager().getLoadedObjectWithID(id).isPresent()) {
                throw new ToolError(ErrorCode.UNSUPPORTED, "ExecutableItem '" + id + "' has no file under items/ (a built-in or pack item)",
                        "Clone it into a new item with ei_item action=clone");
            }
            throw ToolError.notFound("No ExecutableItem '" + id + "'", "ei_query action=list");
        }
        return p;
    }

    static Map<String, Object> readTree(Path file) throws IOException {
        return EiYaml.parse(Files.readString(file, StandardCharsets.UTF_8), file.getFileName().toString());
    }

    static String folderOf(Path file) {
        Path parent = itemsDir().relativize(file).getParent();
        return parent == null ? "" : parent.toString().replace('\\', '/');
    }

    // ---- live catalogs -------------------------------------------------------------------------------------------

    /** SCore's mini-commands (read once) with the WRITE policy config.yml sets now. */
    MiniCommands.Registry registry() {
        return registry(settings().lines());
    }

    MiniCommands.Registry registry(MiniCommands.Policy policy) {
        MiniCommands.Registry r = registry;
        if (r == null) {
            Map<String, List<Cmd>> m = new LinkedHashMap<>();
            m.put("player", cmds(PlayerCommandManager.getInstance()));
            m.put("entity", cmds(EntityCommandManager.getInstance()));
            m.put("block", cmds(BlockCommandManager.getInstance()));
            m.put("target_item", cmds(ItemCommandManager.getInstance()));
            registry = r = MiniCommands.Registry.of(m);
        }
        return r.withPolicy(policy);
    }

    private static List<Cmd> cmds(CommandManager<? extends SCommand> manager) {
        List<Cmd> out = new ArrayList<>();
        for (SCommand c : manager.getCommands()) {
            if (c.getNames() != null && !c.getNames().isEmpty()) out.add(new Cmd(List.copyOf(c.getNames()), c.isCanExecuteCommands()));
        }
        return out;
    }

    /** Commands per list with SCore's templates, for ei_query schema. */
    static Map<ListKind, List<SCommand>> commandObjects() {
        Map<ListKind, List<SCommand>> m = new EnumMap<>(ListKind.class);
        m.put(ListKind.PLAYER, new ArrayList<>(PlayerCommandManager.getInstance().getCommands()));
        m.put(ListKind.ENTITY, new ArrayList<>(EntityCommandManager.getInstance().getCommands()));
        m.put(ListKind.BLOCK, new ArrayList<>(BlockCommandManager.getInstance().getCommands()));
        m.put(ListKind.TARGET_ITEM, new ArrayList<>(ItemCommandManager.getInstance().getCommands()));
        return m;
    }

    ActivatorModel.Triggers triggers() {
        ActivatorModel.Triggers t = triggers;
        if (t == null) {
            Set<String> all = new HashSet<>();
            Set<String> loop = new HashSet<>();
            for (Option o : Option.values()) {
                all.add(o.name());
                if (o.isLoopOption()) loop.add(o.name());
            }
            Set<String> premium = names(Option.getPremiumOptionSt());
            premium.addAll(loop);
            Map<ListKind, Set<String>> supports = new EnumMap<>(ListKind.class);
            supports.put(ListKind.TARGET, names(Option.getOptionWithTargetPlayerSt()));
            supports.put(ListKind.ENTITY, names(Option.getOptionWithTargetEntitySt()));
            Set<String> blocks = names(Option.getOptionWithTargetBlockSt());
            for (Option o : Option.getOptionWithOnlyTypeClick()) blocks.remove(o.name()); // those need typeTarget ONLY_BLOCK
            supports.put(ListKind.BLOCK, blocks);
            supports.put(ListKind.TARGET_ITEM, names(Option.getOptionWithTargetItemSt()));
            triggers = t = new ActivatorModel.Triggers(Set.copyOf(all), Set.copyOf(premium), Set.copyOf(loop), supports);
        }
        return t;
    }

    private static Set<String> names(List<? extends SOption> options) {
        Set<String> out = new HashSet<>();
        for (SOption o : options) out.add(o instanceof Enum<?> e ? e.name() : o.getName());
        return out;
    }

    /** Material and enchantment names from the server's registries; attributes are left to ExecutableItems' own check. */
    static ItemModel.Names names() {
        return new ItemModel.Names(
                m -> {
                    Material mat = Material.matchMaterial(m);
                    return mat != null && mat.isItem() && !mat.isAir();
                },
                e -> {
                    NamespacedKey k = NamespacedKey.fromString(e.toLowerCase(Locale.ROOT));
                    return k != null && RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(k) != null;
                },
                a -> true);
    }

    // ---- the write path ------------------------------------------------------------------------------------------

    static boolean hasLoop(Map<String, Object> tree, Set<String> loopTriggers) {
        for (Object a : ItemModel.map(tree.get("activators")).values()) {
            Object opt = ItemModel.map(a).get("option");
            if (opt != null && loopTriggers.contains(String.valueOf(opt).toUpperCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /**
     * Main thread: ExecutableItems' own load errors for a tree, without registering anything. Skipped (null) for items with
     * a LOOP activator, whose load could start a stray loop.
     */
    List<String> loadErrors(String id, Path file, Map<String, Object> tree) {
        if (hasLoop(tree, triggers().loop())) return null;
        List<String> errors = new ExecutableItem(id, file.toString()).load(ExecutableItems.plugin, EiYaml.config(tree), premium());
        List<String> out = new ArrayList<>();
        for (String e : errors) out.add(plain(e));
        return out;
    }

    /** ExecutableItems' load messages are plugin output: returned as untrusted text. */
    static List<Object> wrapErrors(List<String> errors) {
        List<Object> out = new ArrayList<>();
        for (String e : errors) out.add(net.angw.mmcp.api.Untrusted.wrap("executableitems_load", e));
        return out;
    }

    static String plain(String s) {
        return s == null ? "" : s.replaceAll("(?i)[&§][0-9a-fk-orx]", "").strip();
    }

    record Written(String id, String file, String backup, Map<String, Object> tree, boolean loaded, List<String> loadErrors) {}

    /**
     * Checks {@code tree} with ExecutableItems' loader (new errors refuse unless {@code force}), backs the file up, writes
     * it atomically, reloads the item and reads back the file ExecutableItems rewrote. Call under {@link #writeLock}.
     *
     * @param before the tree as it was (null for a new item): errors it already had do not block the write
     */
    Written write(String label, String id, Path file, Map<String, Object> before, Map<String, Object> tree, boolean force) throws Exception {
        List<String> newErrors = s.sync(() -> {
            List<String> after = loadErrors(id, file, tree);
            if (after == null) return List.<String>of();
            List<String> old = before == null ? List.of() : Optional.ofNullable(loadErrors(id, file, before)).orElse(List.of());
            List<String> fresh = new ArrayList<>(after);
            fresh.removeAll(old);
            return fresh;
        });
        if (!newErrors.isEmpty() && !force) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("load_errors", wrapErrors(newErrors));
            throw new ToolError(ErrorCode.INVALID_ARGUMENT, "ExecutableItems would not load this cleanly (" + newErrors.size()
                    + " new load error" + (newErrors.size() == 1 ? "" : "s") + ", in details.load_errors)",
                    "Fix the values, or pass force: true to write it anyway", details);
        }
        Backups.Backup b = s.backups().save(label, List.of(rel(file)));
        String text = EiYaml.dump(tree);
        return s.sync(() -> {
            Files.createDirectories(file.getParent());
            // No ".yml" in the temporary name: ExecutableItems would take such a file for an item.
            Path tmp = file.resolveSibling(".mmcp-write.tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            manager().reloadObject(id);
            boolean loaded = manager().getLoadedObjectWithID(id).isPresent();
            Map<String, Object> after = readTree(file);
            return new Written(id, rel(file), b.id(), after, loaded, newErrors);
        });
    }
}
