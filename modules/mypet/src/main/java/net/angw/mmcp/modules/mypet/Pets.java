package net.angw.mmcp.modules.mypet;

import de.Keyle.MyPet.MyPetApi;
import de.Keyle.MyPet.api.entity.Pet;
import de.Keyle.MyPet.api.entity.StoredPet;
import de.Keyle.MyPet.api.player.MyPetPlayer;
import de.Keyle.MyPet.api.skill.Skills;
import de.Keyle.MyPet.api.skill.skills.Behavior;
import de.Keyle.MyPet.api.skill.skilltree.Skill;
import de.Keyle.MyPet.api.skill.skilltree.Skilltree;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.Untrusted;
import org.bukkit.Location;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;

/**
 * Finding and describing pets. Methods marked "main thread" touch MyPet's live state; {@link #stored} waits for
 * MyPet's database and must run off the server thread.
 */
final class Pets {
    final AddonServices s;

    Pets(AddonServices s) {
        this.s = s;
    }

    /** The settings in the module's config.yml, read now (so {@code /mmcp reload} applies them). */
    Settings settings() {
        return Settings.read(s.config());
    }

    /**
     * MyPet's database runs on its own single thread and queues behind its periodic flush: wait, but not forever
     * ({@code database.timeout-seconds}). Off the server thread.
     */
    <T> T await(CompletableFuture<T> f, String what) {
        int seconds = settings().timeoutSeconds();
        try {
            return f.get(seconds, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, "MyPet's database did not " + what + " within " + seconds
                    + " s; it may still happen", "Check with mypet_query before retrying.");
        } catch (ExecutionException e) {
            throw new ToolError(ErrorCode.INTERNAL, "MyPet could not " + what + ": " + e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, "Interrupted while waiting for MyPet to " + what);
        }
    }

    /** An online, real player (agent bodies and other NPCs are refused: MyPet must never register them). Any thread. */
    Player owner(String nameOrUuid) {
        Player p = s.onlinePlayer(nameOrUuid);
        if (p.hasMetadata("NPC")) {
            throw new ToolError(ErrorCode.INVALID_ARGUMENT, p.getName() + " is an NPC (an agent body?), and NPCs cannot own pets.",
                    "Name the real player who owns the pet.");
        }
        return p;
    }

    /** The player's MyPet record, or null when they never had a pet. Main thread. */
    static MyPetPlayer record(Player p) {
        return MyPetApi.getPlayerManager().isMyPetPlayer(p) ? MyPetApi.getPlayerManager().getMyPetPlayer(p) : null;
    }

    /** Active pets (the ones MyPet has loaded for the online owner, out or not). Main thread. */
    static List<Pet> active(Player p) {
        MyPetPlayer r = record(p);
        return r == null ? List.of() : MyPetApi.getPetManager().getPets(r);
    }

    /** One active pet by UUID or visible name; null {@code ref} = the selected (primary) pet. Main thread. */
    static Pet activePet(Player p, String ref) {
        List<Pet> pets = active(p);
        if (pets.isEmpty()) {
            throw ToolError.notFound(p.getName() + " has no active pet",
                    "mypet_query {player} lists stored pets; mypet_command select activates one.");
        }
        Map<String, String> names = new LinkedHashMap<>();
        for (Pet x : pets) names.put(x.getUUID().toString(), Checks.visibleName(x.getPetName()));
        String uuid = Checks.pick(ref, names, true, p.getName());
        for (Pet x : pets) if (x.getUUID().toString().equals(uuid)) return x;
        throw ToolError.notFound("No active pet " + ref + " for " + p.getName());
    }

    /**
     * Every pet MyPet stores for {@code record} (active ones too, with their last saved values). Off the server thread:
     * waits up to {@code database.timeout-seconds}.
     */
    List<StoredPet> stored(MyPetPlayer record) {
        if (record == null) return List.of();
        int seconds = settings().timeoutSeconds();
        try {
            List<StoredPet> l = MyPetApi.getPetManager().getStoredPets(record).get(seconds, TimeUnit.SECONDS);
            return l == null ? List.of() : l;
        } catch (TimeoutException e) {
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, "MyPet's database did not answer within " + seconds + " s",
                    "It may be saving; try again in a moment.");
        } catch (ExecutionException e) {
            throw new ToolError(ErrorCode.INTERNAL, "MyPet could not read its pets: " + e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, "Interrupted while waiting for MyPet's database");
        }
    }

    // ------------------------------------------------------------------ descriptions

    /** An active pet as the tools return it. Main thread. */
    static Map<String, Object> describe(Pet p) {
        Map<String, Object> m = base(p);
        m.put("active", true);
        m.put("status", String.valueOf(p.getStatus()));
        m.put("level", p.getExperience().getLevel());
        m.put("xp", round(p.getExperience().getExp()));
        m.put("xp_this_level", round(p.getExperience().getCurrentExp()));
        m.put("xp_for_next_level", round(p.getExperience().getRequiredExp()));
        m.put("health", round(p.getHealth()));
        m.put("max_health", round(p.getMaxHealth()));
        m.put("saturation", round(p.getSaturation()));
        if (p.getStatus() == Pet.PetState.Dead) m.put("respawn_seconds", p.getRespawnTime());
        m.put("sitting", p.isSitting());
        Skills skills = p.getSkills();
        Behavior b = skills.get(Behavior.class);
        if (b != null && b.isActive()) {
            m.put("behavior", String.valueOf(b.getBehavior()));
            m.put("behavior_modes", usableModes(b));
        }
        TreeSet<String> active = new TreeSet<>();
        for (Skill sk : skills.all()) if (sk.isActive() && sk.getName() != null) active.add(sk.getName());
        m.put("skills", List.copyOf(active));
        Mob e = p.getBukkitEntity();
        if (e != null && p.getStatus() == Pet.PetState.Here) {
            Location l = e.getLocation();
            Map<String, Object> ent = new LinkedHashMap<>();
            ent.put("uuid", e.getUniqueId().toString());
            ent.put("world", l.getWorld().getName());
            ent.put("x", round(l.getX()));
            ent.put("y", round(l.getY()));
            ent.put("z", round(l.getZ()));
            m.put("entity", ent);
        }
        return m;
    }

    /** A stored (inactive) pet from MyPet's database. Any thread. */
    static Map<String, Object> describeStored(StoredPet p) {
        Map<String, Object> m = base(p);
        m.put("active", false);
        m.put("level", p.getLevel());
        m.put("xp", round(p.getExp()));
        m.put("health", round(p.getHealth()));
        m.put("saturation", round(p.getSaturation()));
        return m;
    }

    private static Map<String, Object> base(StoredPet p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uuid", p.getUUID().toString());
        m.put("name", Untrusted.wrap("pet_name", Checks.visibleName(p.getPetName())));
        m.put("type", p.getPetType().name());
        Skilltree t = p.getSkilltree();
        m.put("skilltree", t == null ? null : t.getName());
        m.put("world_group", p.getWorldGroup());
        return m;
    }

    /** The modes the pet's skilltree and level give it ({@code Normal} always). */
    static List<String> usableModes(Behavior b) {
        List<String> out = new ArrayList<>();
        out.add("Normal");
        if (Boolean.TRUE.equals(b.getFriendlyBehavior().getValue())) out.add("Friendly");
        if (Boolean.TRUE.equals(b.getAggressiveBehavior().getValue())) out.add("Aggressive");
        if (Boolean.TRUE.equals(b.getRaidBehavior().getValue())) out.add("Raid");
        if (Boolean.TRUE.equals(b.getFarmBehavior().getValue())) out.add("Farm");
        if (Boolean.TRUE.equals(b.getDuelBehavior().getValue())) out.add("Duel");
        return out;
    }

    /** {@code pet: {...}} for the agent body's view of a pet entity. Main thread. */
    static Map<String, Object> entityFacts(Pet p) {
        Map<String, Object> pet = new LinkedHashMap<>();
        MyPetPlayer o = p.getOwner();
        pet.put("owner", o == null ? null : o.getName());
        pet.put("owner_uuid", o == null ? null : o.getUniqueId().toString());
        pet.put("pet_uuid", p.getUUID().toString());
        pet.put("name", Untrusted.wrap("pet_name", Checks.visibleName(p.getPetName())));
        pet.put("type", p.getPetType().name());
        pet.put("level", p.getExperience().getLevel());
        pet.put("sitting", p.isSitting());
        return Map.of("pet", pet);
    }

    /** Owner UUID of a pet, or null. */
    static UUID ownerId(Pet p) {
        MyPetPlayer o = p.getOwner();
        return o == null ? null : o.getUniqueId();
    }

    static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    static String lower(Object o) {
        return String.valueOf(o).toLowerCase(Locale.ROOT);
    }
}
