package net.angw.mmcp.modules.mypet;

import de.Keyle.MyPet.MyPetApi;
import de.Keyle.MyPet.MyPetPlugin;
import de.Keyle.MyPet.api.entity.PersistedPet;
import de.Keyle.MyPet.api.entity.Pet;
import de.Keyle.MyPet.api.entity.PetType;
import de.Keyle.MyPet.api.entity.StoredPet;
import de.Keyle.MyPet.api.event.PetRemoveEvent;
import de.Keyle.MyPet.api.player.MyPetPlayer;
import de.Keyle.MyPet.api.skill.skilltree.Skilltree;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;
import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * {@code mypet_remove} and {@code mypet_restore} (DESTRUCTIVE, two-step). Remove writes the pet's full record (MyPet's
 * own snapshot: XP, skilltree, skill states such as the backpack, equipment and other data) to a small NBT file, keeps
 * it as a backup, then deletes the pet from MyPet's database. Nothing is dropped: the backpack and gear stay in the
 * snapshot, so a restore gives them back without duplicating them. Restore adds the pet back to its owner's stored
 * pets under the same UUID.
 */
final class RemoveRestore {
    static final int FORMAT = 1;
    private final Pets pets;
    private final Path staging;
    private final Path serverDir;

    /** @param dataDir the module's data folder, plugins/MMCP/modules/mypet (snapshots are staged there, then copied into a backup) */
    RemoveRestore(Pets pets, Path dataDir) {
        this.pets = pets;
        this.staging = dataDir.toAbsolutePath().normalize().resolve("snapshots");
        this.serverDir = Bukkit.getPluginsFolder().getAbsoluteFile().toPath().normalize().getParent();
    }

    private static Schema.ObjectSchema target() {
        return Schema.object()
                .req("player", Schema.string("The pet's owner (online)"))
                .req("pet", Schema.string("Pet UUID or name (active or stored)").maxLength(64));
    }

    // ------------------------------------------------------------------ remove

    ToolDef remove() {
        return ToolDef.builder("mypet_remove")
                .title("MyPet: remove pet")
                .description("""
                        Deletes a pet for good (active or stored), like /petadmin remove, without dropping its backpack \
                        or gear. Its full record is backed up first; mypet_restore {backup} brings it back with the same \
                        UUID, level, skills and items. Two-step: preview, then confirm_token.""")
                .schema(pets.s.withConfirm(target()))
                .effect(Effect.DESTRUCTIVE)
                .handler(pets.s.twoStep("mypet_remove", (a, ctx) -> {
                    Found f = find(a, ctx);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("will_remove", f.description());
                    m.put("kept_in_backup", "XP and level, skilltree, skill states (backpack contents), equipment");
                    return m;
                }, this::doRemove));
    }

    /** The pet a call names: its live object when active, else the stored record. */
    private record Found(Player owner, MyPetPlayer record, Pet active, StoredPet stored, Map<String, Object> description) {
        UUID uuid() {
            return active != null ? active.getUUID() : stored.getUUID();
        }
    }

    private Found find(Args a, CallContext ctx) throws Exception {
        Player owner = pets.owner(a.nonBlank("player"));
        Checks.requireOwner(ctx, owner.getUniqueId());
        String ref = a.nonBlank("pet");
        MyPetPlayer rec = pets.s.sync(() -> Pets.record(owner));
        if (rec == null) throw ToolError.notFound(owner.getName() + " has no pets");
        List<StoredPet> all = Pets.stored(rec);
        Found live = pets.s.sync(() -> {
            Map<String, String> names = new LinkedHashMap<>();
            for (Pet x : Pets.active(owner)) names.put(x.getUUID().toString(), Checks.visibleName(x.getPetName()));
            for (StoredPet x : all) names.putIfAbsent(x.getUUID().toString(), Checks.visibleName(x.getPetName()));
            String uuid = Checks.pick(ref, names, false, owner.getName());
            for (Pet x : Pets.active(owner)) {
                if (x.getUUID().toString().equals(uuid)) return new Found(owner, rec, x, null, Pets.describe(x));
            }
            return null;
        });
        if (live != null) return live;
        Map<String, String> names = new LinkedHashMap<>();
        for (StoredPet x : all) names.put(x.getUUID().toString(), Checks.visibleName(x.getPetName()));
        String uuid = Checks.pick(ref, names, false, owner.getName());
        StoredPet sp = all.stream().filter(x -> x.getUUID().toString().equals(uuid)).findFirst().orElseThrow();
        return new Found(owner, rec, null, sp, Pets.describeStored(sp));
    }

    private ToolResult doRemove(Args a, CallContext ctx) throws Exception {
        Found f = find(a, ctx);
        // The snapshot is taken on the server thread (a live pet's state lives there), written and backed up off it.
        CompoundBinaryTag snap = pets.s.sync(() -> {
            StoredPet src = f.active() != null ? MyPetApi.getPetManager().snapshot(f.active()) : f.stored();
            return encode(src, f.owner().getName());
        });
        Backups.Backup b = backup("mypet_remove " + f.uuid() + " (" + f.owner().getName() + ")", f.uuid(), snap);
        pets.s.sync(() -> {
            StoredPet gone = f.active() != null ? f.active() : f.stored();
            Bukkit.getPluginManager().callEvent(new PetRemoveEvent(gone, PetRemoveEvent.Source.ADMIN_COMMAND));
            f.record().unbindPetFromWorldGroup(gone.getWorldGroup(), gone.getUUID());
            if (f.active() != null) MyPetApi.getPetManager().deactivatePet(f.record(), f.active(), false);
            return null;
        });
        boolean removed = await(MyPetPlugin.getInstance().getRepository().removePet(f.uuid()), "remove the pet");
        MyPetPlugin.getInstance().getRepository().updateMyPetPlayer(f.record());
        MyPetApi.getPetManager().refreshOwnership(f.record());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("removed", f.description());
        out.put("database_row_deleted", removed);
        out.put("backup", b.id());
        out.put("undo", "mypet_restore {backup: \"" + b.id() + "\"}");
        return ToolResult.of(out);
    }

    // ------------------------------------------------------------------ restore

    ToolDef restore() {
        return ToolDef.builder("mypet_restore")
                .title("MyPet: restore pet from backup")
                .description("""
                        Gives a removed pet back to its owner from a mypet_remove backup (mypet_query backups lists them): \
                        same UUID, name, level, skilltree, backpack and gear. The owner must be online; the pet comes back \
                        stored (mypet_command select brings it out). Refused while a pet with that UUID still exists. \
                        Two-step: preview, then confirm_token.""")
                .schema(pets.s.withConfirm(Schema.object().req("backup", Schema.string("Backup id").maxLength(64))))
                .effect(Effect.DESTRUCTIVE)
                .handler(pets.s.twoStep("mypet_restore", (a, ctx) -> {
                    Snapshot sn = read(a, ctx);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("will_restore", sn.summary());
                    m.put("to", sn.owner().getName());
                    return m;
                }, this::doRestore));
    }

    private record Snapshot(Backups.Backup backup, CompoundBinaryTag tag, UUID uuid, Player owner, Map<String, Object> summary) {}

    private Snapshot read(Args a, CallContext ctx) throws Exception {
        String id = a.nonBlank("backup");
        Backups.Backup b = pets.s.backups().get(id).orElseThrow(() -> ToolError.notFound("No backup " + id, "mypet_query {action: \"backups\"}"));
        Path file = null;
        for (String f : b.files()) {
            if (f.endsWith(".nbt")) file = pets.s.backups().file(b, f);
        }
        if (file == null || !Files.isRegularFile(file)) throw ToolError.notFound("Backup " + id + " holds no pet snapshot");
        CompoundBinaryTag tag = BinaryTagIO.reader(1 << 20).read(file, BinaryTagIO.Compression.GZIP);
        if (tag.getInt("format", 0) != FORMAT) throw ToolError.invalid("Backup " + id + " has an unknown snapshot format");
        UUID uuid = UUID.fromString(tag.getString("uuid"));
        UUID ownerId = UUID.fromString(tag.getString("owner"));
        Player owner = Bukkit.getPlayer(ownerId);
        if (owner == null) {
            throw new ToolError(ErrorCode.NOT_FOUND, "The pet's owner " + tag.getString("owner_name") + " is not online.",
                    "MyPet only loads an online player's pets; restore when they are on.");
        }
        Checks.requireOwner(ctx, ownerId);
        if (PetType.byNameOrNull(tag.getString("type")) == null) {
            throw new ToolError(ErrorCode.UNSUPPORTED, "Pet type " + tag.getString("type") + " is not available on this server");
        }
        StoredPet existing = await(MyPetPlugin.getInstance().getRepository().getPet(uuid), "look the pet up");
        if (existing != null) {
            throw new ToolError(ErrorCode.INVALID_ARGUMENT, "Pet " + uuid + " still exists (" + Checks.visibleName(existing.getPetName())
                    + "); nothing to restore.", "Remove it first if the backup's version should replace it.");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uuid", uuid.toString());
        m.put("name", Untrusted.wrap("pet_name", Checks.visibleName(tag.getString("name"))));
        m.put("type", tag.getString("type"));
        m.put("xp", Pets.round(tag.getDouble("exp")));
        m.put("skilltree", tag.keySet().contains("skilltree") ? tag.getString("skilltree") : null);
        m.put("owner", tag.getString("owner_name"));
        return new Snapshot(b, tag, uuid, owner, m);
    }

    private ToolResult doRestore(Args a, CallContext ctx) throws Exception {
        Snapshot sn = read(a, ctx);
        PersistedPet pet = pets.s.sync(() -> {
            if (sn.owner().hasMetadata("NPC")) throw ToolError.invalid("NPCs cannot own pets");
            MyPetPlayer rec = Pets.record(sn.owner());
            if (rec == null) rec = MyPetApi.getPlayerManager().registerMyPetPlayer(sn.owner());
            return decode(sn.tag(), rec);
        });
        boolean added = await(MyPetPlugin.getInstance().getRepository().addPet(pet), "store the pet");
        if (!added) throw new ToolError(ErrorCode.INTERNAL, "MyPet's database did not take the pet back");
        MyPetApi.getPetManager().refreshOwnership(pet.owner());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("restored", sn.summary());
        out.put("from_backup", sn.backup().id());
        out.put("next", "mypet_command {action: \"select\", player: \"" + sn.owner().getName() + "\", pet: \"" + sn.uuid() + "\"} brings it out");
        return ToolResult.of(out);
    }

    // ------------------------------------------------------------------ snapshot file

    static CompoundBinaryTag encode(StoredPet p, String ownerName) {
        PersistedPet pp = p instanceof PersistedPet x ? x : MyPetApi.getPetManager().snapshot((Pet) p);
        CompoundBinaryTag.Builder t = CompoundBinaryTag.builder()
                .putInt("format", FORMAT)
                .putString("uuid", pp.uuid().toString())
                .putString("owner", pp.owner().getUniqueId().toString())
                .putString("owner_name", ownerName == null ? "" : ownerName)
                .putString("type", pp.petType().name())
                .putString("name", pp.petName())
                .putString("world_group", pp.worldGroup())
                .putDouble("exp", pp.exp())
                .putDouble("health", pp.health())
                .putDouble("saturation", pp.saturation())
                .putInt("respawn_time", pp.respawnTime())
                .putBoolean("wants_to_respawn", pp.wantsToRespawn())
                .putLong("last_used", pp.lastUsed())
                .put("skill_info", pp.skillInfo())
                .put("info", pp.info())
                .putInt("min_distance_step", pp.minDistanceStep())
                .putInt("max_distance_step", pp.maxDistanceStep());
        if (pp.skilltree() != null) t.putString("skilltree", pp.skilltree().getName());
        if (pp.volume().isPresent()) t.putDouble("volume", pp.volume().getAsDouble());
        return t.build();
    }

    static PersistedPet decode(CompoundBinaryTag t, MyPetPlayer owner) {
        Skilltree tree = t.keySet().contains("skilltree") ? MyPetApi.getSkilltreeManager().getSkilltree(t.getString("skilltree")) : null;
        return new PersistedPet(
                UUID.fromString(t.getString("uuid")), owner, PetType.byNameOrNull(t.getString("type")), t.getString("name"),
                t.getString("world_group"), t.getDouble("exp"), t.getDouble("health"), t.getDouble("saturation"),
                t.getInt("respawn_time"), t.getBoolean("wants_to_respawn"), t.getLong("last_used"), tree,
                t.getCompound("skill_info"), t.getCompound("info"),
                t.keySet().contains("volume") ? OptionalDouble.of(t.getDouble("volume")) : OptionalDouble.empty(),
                t.getInt("min_distance_step"), t.getInt("max_distance_step"));
    }

    /** Writes the snapshot under the addon's folder, copies it into a backup, and deletes the staging copy. */
    private Backups.Backup backup(String label, UUID pet, CompoundBinaryTag snap) throws IOException {
        Files.createDirectories(staging);
        Path file = staging.resolve("pet-" + pet + ".nbt");
        BinaryTagIO.writer().write(snap, file, BinaryTagIO.Compression.GZIP);
        try {
            return pets.s.backups().save(label, List.of(serverDir.relativize(file).toString().replace('\\', '/')));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static <T> T await(CompletableFuture<T> f, String what) {
        try {
            return f.get(Pets.STORE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, "MyPet's database did not " + what + " within "
                    + Pets.STORE_TIMEOUT_MS / 1000 + " s; it may still happen", "Check with mypet_query before retrying.");
        } catch (ExecutionException e) {
            throw new ToolError(ErrorCode.INTERNAL, "MyPet could not " + what + ": " + e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, "Interrupted while waiting for MyPet to " + what);
        }
    }
}
