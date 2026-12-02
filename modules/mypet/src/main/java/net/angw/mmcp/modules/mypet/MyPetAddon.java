package net.angw.mmcp.modules.mypet;

import de.Keyle.MyPet.MyPetApi;
import de.Keyle.MyPet.MyPetPlugin;
import de.Keyle.MyPet.api.entity.Pet;
import de.Keyle.MyPet.api.entity.StoredPet;
import de.Keyle.MyPet.api.event.PetCallEvent;
import de.Keyle.MyPet.api.event.PetCreateEvent;
import de.Keyle.MyPet.api.event.PetLevelUpEvent;
import de.Keyle.MyPet.api.event.PetRemoveEvent;
import de.Keyle.MyPet.api.event.PetSendAwayEvent;
import de.Keyle.MyPet.api.event.PetStatusEvent;
import de.Keyle.MyPet.api.player.MyPetPlayer;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.EntityHook;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.Untrusted;
import org.bukkit.entity.Entity;

/**
 * MyPet for MCP clients and the agent body: read pets, owner commands (call, send away, stay, behaviour, select,
 * rename), operator edits (XP, level, heal, feed, skilltree), remove/restore with a full snapshot. Keeps the tool names of
 * MMCP's first MyPet module ({@code mypet_query}, {@code mypet_edit}) with compatible arguments. The entity hook lets the body recognise pets and keeps it (and the entity tools) from harming them.
 */
public final class MyPetAddon implements Addon {
    private Path dataDir;
    private Pets pets;

    @Override
    public String id() {
        return "mypet";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("MyPet");
    }


    @Override
    public void probe() {
        if (!MyPetApi.isReady()) throw new IllegalStateException("MyPet is not ready");
        MyPetApi.getPetManager();
        MyPetApi.getSkilltreeManager().getOrderedSkilltrees();
        if (MyPetPlugin.getInstance().getRepository() == null) throw new IllegalStateException("MyPet has no database");
    }

    @Override
    public void enable(AddonServices s) {
        this.dataDir = s.dataDir();
        this.pets = new Pets(s);
        s.entityHook(new EntityHook() {
            @Override
            public Map<String, Object> describe(Entity e) {
                Pet p = MyPetApi.getPetManager().getPetFromEntity(e);
                return p == null ? null : Pets.entityFacts(p);
            }

            @Override
            public String refuse(Entity e, Action action, CallContext ctx) {
                Pet p = MyPetApi.getPetManager().getPetFromEntity(e);
                return p == null ? null : Checks.hookRefusal(action, Pets.ownerId(p), ctx);
            }
        });
        s.on(PetCallEvent.class, e -> s.publish("mypet.called", data(e.getPet(), e.isCancelled())));
        s.on(PetSendAwayEvent.class, e -> s.publish("mypet.sent_away", data(e.getPet(), e.isCancelled())));
        s.on(PetLevelUpEvent.class, e -> {
            Map<String, Object> d = data(e.getPet(), false);
            d.put("level", e.getLevel());
            d.put("from_level", e.fromLevel());
            s.publish("mypet.level_up", d);
        });
        s.on(PetStatusEvent.class, e -> {
            Map<String, Object> d = data(e.getPet(), false);
            d.put("status", String.valueOf(e.getState()));
            s.publish("mypet.status", d);
        });
        s.on(PetCreateEvent.class, e -> {
            Map<String, Object> d = data(e.getPet(), false);
            d.put("source", String.valueOf(e.getSource()));
            s.publish("mypet.created", d);
        });
        s.on(PetRemoveEvent.class, e -> {
            Map<String, Object> d = data(e.getPet(), false);
            d.put("source", String.valueOf(e.getSource()));
            s.publish("mypet.removed", d);
        });
    }

    /** The common part of every mypet.* event: owner, pet and its name (untrusted). */
    private static Map<String, Object> data(StoredPet p, boolean cancelled) {
        Map<String, Object> d = new LinkedHashMap<>();
        MyPetPlayer o = p.getOwner();
        d.put("player", o == null ? null : o.getName());
        UUID ou = o == null ? null : o.getUniqueId();
        d.put("player_uuid", ou == null ? null : ou.toString());
        d.put("pet", p.getUUID().toString());
        d.put("name", Untrusted.wrap("pet_name", Checks.visibleName(p.getPetName())));
        d.put("type", p.getPetType().name());
        if (cancelled) d.put("cancelled", true);
        return d;
    }

    @Override
    public List<ToolDef> tools() {
        PetTools t = new PetTools(pets);
        RemoveRestore rr = new RemoveRestore(pets, dataDir);
        return List.of(t.query(), t.command(), t.edit(), rr.remove(), rr.restore());
    }

    @Override
    public void disable() {
        pets = null;
    }

    @Override
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("active_pets", MyPetApi.getPetManager().countActivePets());
        m.put("skilltrees", MyPetApi.getSkilltreeManager().getOrderedSkilltrees().size());
        return m;
    }
}
