package net.angw.mmcp.modules.mypet;

import de.Keyle.MyPet.MyPetApi;
import de.Keyle.MyPet.api.MyPetGlobal;
import de.Keyle.MyPet.api.WorldGroup;
import de.Keyle.MyPet.api.entity.Pet;
import de.Keyle.MyPet.api.entity.PetType;
import de.Keyle.MyPet.api.entity.StoredPet;
import de.Keyle.MyPet.api.event.PetSelectSkilltreeEvent;
import de.Keyle.MyPet.api.event.PetSendAwayEvent;
import de.Keyle.MyPet.api.event.PetSitEvent;
import de.Keyle.MyPet.api.player.MyPetPlayer;
import de.Keyle.MyPet.api.player.Permissions;
import de.Keyle.MyPet.api.skill.skills.Behavior;
import de.Keyle.MyPet.api.skill.skilltree.Skilltree;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Backups;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** {@code mypet_query} (READ), {@code mypet_command} (WRITE, what an owner can do), {@code mypet_edit} (WRITE, operator). */
final class PetTools {
    private final Pets pets;

    PetTools(Pets pets) {
        this.pets = pets;
    }

    private static Schema petArg() {
        return Schema.string("Pet UUID or name (default: the selected pet)").maxLength(64);
    }

    // ------------------------------------------------------------------ mypet_query

    ToolDef query() {
        return ToolDef.builder("mypet_query")
                .title("MyPet: pets, skilltrees, types")
                .description("""
                        pets {player} (default): an online player's pets, active first, then stored ones: uuid, name \
                        (untrusted), type, level, XP, health, saturation, status (Here, Despawned, Dead), skilltree, \
                        behaviour mode and the modes it can use, sitting, active skills, and when it is out its entity \
                        (uuid and position: agent_follow takes the uuid, agent_goto the x, y, z). skilltrees {type?}: the skilltrees \
                        in order with required level (a summary; type or skilltree gives descriptions). types: what can be a pet here. \
                        backups: snapshots taken by mypet_remove and mypet_restore.""")
                .schema(Schema.object()
                        .prop("action", Schema.enumOf("What to read (default pets)", "pets", "skilltrees", "types", "backups"))
                        .prop("player", Schema.string("Online player (pets)"))
                        .prop("type", Schema.string("Pet type, e.g. Wolf (skilltrees: only those for it, in full)"))
                        .prop("skilltree", Schema.string("skilltrees: one tree by name, in full").maxLength(64)))
                .effect(Effect.READ)
                .handler(this::doQuery);
    }

    private ToolResult doQuery(Args a, CallContext ctx) throws Exception {
        String action = a.has("action") ? a.action("action", List.of("pets", "skilltrees", "types", "backups")) : "pets";
        return switch (action) {
            case "skilltrees" -> {
                int typeNames = pets.settings().summaryTypeNames();
                yield ToolResult.of(pets.s.sync(() -> skilltrees(a.has("type") ? petType(a.string("type")) : null,
                        a.has("skilltree") ? a.string("skilltree") : null, typeNames)));
            }
            case "types" -> ToolResult.of(pets.s.sync(PetTools::types));
            case "backups" -> ToolResult.of(backups(pets.s.backups(), pets.settings().backupsListed()));
            default -> ToolResult.of(petsOf(a.nonBlank("player")));
        };
    }

    private Map<String, Object> petsOf(String who) throws Exception {
        Player p = pets.owner(who);
        record Live(MyPetPlayer record, List<Map<String, Object>> active, Set<UUID> ids, String group, Object selected) {}
        Live live = pets.s.sync(() -> {
            MyPetPlayer r = Pets.record(p);
            List<Map<String, Object>> act = new ArrayList<>();
            Set<UUID> ids = new HashSet<>();
            for (Pet x : Pets.active(p)) {
                act.add(Pets.describe(x));
                ids.add(x.getUUID());
            }
            Pet sel = r == null ? null : MyPetApi.getPetManager().getSelectedPet(r);
            return new Live(r, act, ids, WorldGroup.getGroupByWorld(p.getWorld()).getName(),
                    sel == null ? null : sel.getUUID().toString());
        });
        List<Map<String, Object>> list = new ArrayList<>(live.active());
        String storedError = null;
        try {
            for (StoredPet sp : pets.stored(live.record())) {
                if (!live.ids().contains(sp.getUUID())) list.add(Pets.describeStored(sp));
            }
        } catch (ToolError e) {
            storedError = e.getMessage();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("player", p.getName());
        m.put("world_group", live.group());
        m.put("selected", live.selected());
        m.put("pets", list);
        if (storedError != null) m.put("stored_pets_error", storedError);
        if (list.isEmpty()) m.put("note", p.getName() + " has no MyPet pets. Players get one by leashing a tamed or captured mob, or from an admin.");
        return m;
    }

    /**
     * Without a filter only a summary per tree (124 trees with their type lists and descriptions are ~70 KB); with
     * {@code type} or {@code name} the full entries, without the type list when filtered by type. A summary names the
     * pet types of a tree that has at most {@code typeNames} of them, else counts them.
     */
    private static Map<String, Object> skilltrees(PetType type, String name, int typeNames) {
        boolean detail = type != null || name != null;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Skilltree t : MyPetApi.getSkilltreeManager().getOrderedSkilltrees()) {
            if (type != null && !t.appliesTo(type)) continue;
            if (name != null && !t.getName().equalsIgnoreCase(name.trim())) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", t.getName());
            if (t.hasDisplayName() && !Checks.visibleName(t.getDisplayName()).equals(t.getName())) {
                m.put("display_name", Checks.visibleName(t.getDisplayName()));
            }
            m.put("required_level", t.getRequiredLevel());
            if (t.getMaxLevel() > 0) m.put("max_level", t.getMaxLevel());
            List<String> types = new ArrayList<>();
            for (PetType pt : PetType.all()) if (t.appliesTo(pt)) types.add(pt.name());
            if (!detail) {
                m.put("pet_types", types.size() <= typeNames ? types : types.size() + " types");
                out.add(m);
                continue;
            }
            if (type == null) m.put("pet_types", types);
            String parent = t.getInheritedSkilltreeName();
            if (parent != null && !parent.isEmpty()) m.put("inherits", parent);
            List<String> desc = new ArrayList<>();
            for (String d : t.getDescription()) desc.add(Checks.visibleName(d));
            if (!desc.isEmpty()) m.put("description", desc);
            if (!t.getRequirementSettings().isEmpty()) m.put("has_requirements", true);
            out.add(m);
        }
        if (name != null && out.isEmpty()) throw ToolError.notFound("No skilltree '" + name + "'", "mypet_query {action: \"skilltrees\"} lists them");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("skilltrees", out);
        if (!detail) m.put("note", "Summary. Give type (a pet type) or skilltree (a name) for descriptions.");
        m.put("automatic_assignment", MyPetGlobal.Skilltree.AUTOMATIC_SKILLTREE_ASSIGNMENT.get());
        return m;
    }

    private static Map<String, Object> types() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (PetType t : PetType.all()) {
            if (!t.checkMinecraftVersion()) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", t.name());
            m.put("entity", t.getBukkitName());
            if (t.isFlyingPet()) m.put("flies", true);
            if (t.isSwimmingPet()) m.put("swims", true);
            out.add(m);
        }
        return Map.of("types", out);
    }

    static PetType petType(String name) {
        PetType t = PetType.byNameOrNull(name.trim());
        if (t == null) t = PetType.byEntityTypeNameOrNull(name.trim());
        if (t == null) throw ToolError.invalid("Unknown pet type '" + name + "'; mypet_query types lists them");
        return t;
    }

    private static Map<String, Object> backups(Backups b, int max) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Backups.Backup x : b.list()) {
            if (out.size() >= max) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", x.id());
            m.put("label", x.label());
            m.put("time", x.time().toString());
            out.add(m);
        }
        return Map.of("backups", out);
    }

    // ------------------------------------------------------------------ mypet_command

    static final List<String> COMMANDS = List.of("call", "send_away", "stay", "follow", "behavior", "select", "rename");

    ToolDef command() {
        return ToolDef.builder("mypet_command")
                .title("MyPet: owner commands")
                .description("""
                        What an owner can do with /pet… commands, for an online player's pet. call: bring it to the owner \
                        (the outcome says why not, e.g. NoSpace, Flying, Dead). send_away: put it away. stay / follow: \
                        sit or stop sitting. behavior {mode}: Normal, Friendly, Aggressive, Raid, Farm or Duel, if the \
                        pet's skilltree gives that mode. select {pet}: make a stored pet the active one (the previous one \
                        is stored). rename {name}: MiniMessage colours allowed. In an /agent task only the asking player's \
                        own pets.""")
                .schema(Schema.object()
                        .req("action", Schema.enumOf("Command", COMMANDS))
                        .req("player", Schema.string("The pet's owner (online)"))
                        .prop("pet", petArg())
                        .prop("mode", Schema.enumOf("behavior: the mode", Checks.MODES))
                        .prop("name", Schema.string("rename: the new name (up to names.max-length characters with tags, default 256)")))
                .effect(Effect.WRITE)
                .handler(this::doCommand);
    }

    private ToolResult doCommand(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", COMMANDS);
        Player owner = pets.owner(a.nonBlank("player"));
        Checks.requireOwner(ctx, owner.getUniqueId());
        String ref = a.has("pet") ? a.string("pet") : null;
        if (action.equals("select")) return ToolResult.of(select(owner, ref));
        String mode = action.equals("behavior") ? a.nonBlank("mode") : null;
        String name = action.equals("rename")
                ? Checks.petName(a.string("name"), MyPetGlobal.Name.MAX_LENGTH.get(), pets.settings().maxNameLength()) : null;
        return ToolResult.of(pets.s.sync(() -> {
            Pet p = Pets.activePet(owner, ref);
            Map<String, Object> r = new LinkedHashMap<>();
            switch (action) {
                case "call" -> {
                    if (p.getStatus() == Pet.PetState.Here) {
                        r.putAll(Checks.spawnOutcome("AlreadyHere"));
                    } else {
                        r.putAll(Checks.spawnOutcome(p.callToOwner().name()));
                    }
                }
                case "send_away" -> {
                    switch (p.getStatus()) {
                        case Here -> {
                            PetSendAwayEvent ev = new PetSendAwayEvent(p);
                            Bukkit.getPluginManager().callEvent(ev);
                            if (ev.isCancelled()) throw new ToolError(ErrorCode.FORBIDDEN, "Another plugin stopped sending the pet away.");
                            p.removePet(false);
                            r.put("result", "sent away");
                        }
                        case Despawned -> {
                            p.setWantsToRespawn(false);
                            r.put("result", "it was already away");
                        }
                        case Dead -> r.put("result", "it is dead; it respawns in " + p.getRespawnTime() + " s");
                        default -> r.put("result", "nothing to do (" + p.getStatus() + ")");
                    }
                }
                case "stay", "follow" -> {
                    boolean sit = action.equals("stay");
                    if (p.isSitting() == sit) {
                        r.put("result", sit ? "it was already staying" : "it was already following");
                    } else {
                        PetSitEvent ev = new PetSitEvent(p, sit ? PetSitEvent.Action.STAY : PetSitEvent.Action.FOLLOW);
                        Bukkit.getPluginManager().callEvent(ev);
                        if (ev.isCancelled()) throw new ToolError(ErrorCode.FORBIDDEN, "Another plugin stopped the pet from changing.");
                        p.setSitting(sit);
                        r.put("result", sit ? "staying" : "following");
                    }
                    if (p.getStatus() != Pet.PetState.Here) r.put("note", "the pet is not out; it takes this up when called");
                }
                case "behavior" -> {
                    Behavior b = p.getSkills().get(Behavior.class);
                    if (b == null || !b.isActive()) {
                        throw new ToolError(ErrorCode.FORBIDDEN, "This pet has no behaviour skill (its skilltree does not give one yet).",
                                "mypet_query skilltrees shows what each tree gives.");
                    }
                    String m = Checks.behaviorMode(mode, Pets.usableModes(b));
                    if (ctx.actor() != null && !m.equals("Normal")
                            && !Permissions.hasExtended(owner, "MyPet.extended.behavior." + m.toLowerCase(Locale.ROOT))) {
                        throw new ToolError(ErrorCode.FORBIDDEN, owner.getName() + " lacks MyPet's permission for " + m + " mode.");
                    }
                    b.setBehavior(Behavior.BehaviorMode.valueOf(m));
                    r.put("result", "behaviour is now " + m);
                }
                case "rename" -> rename(p, name, r);
                default -> throw ToolError.invalid("Unknown action " + action);
            }
            r.put("pet", Pets.describe(p));
            return r;
        }));
    }

    private static void rename(Pet p, String name, Map<String, Object> r) {
        String before = p.getPetName();
        p.setPetName(name);
        if (p.getPetName().equals(name)) r.put("result", "renamed");
        else if (p.getPetName().equals(before)) throw new ToolError(ErrorCode.FORBIDDEN, "Another plugin stopped the rename.");
        else r.put("result", "MyPet's name filter refused the name and gave the pet its default name");
    }

    /** Activates a stored pet (MyPet stores the previous active one when the owner is at the limit). */
    private Map<String, Object> select(Player owner, String ref) throws Exception {
        if (ref == null || ref.isBlank()) throw ToolError.invalid("select needs 'pet' (UUID or name of a stored pet)");
        MyPetPlayer rec = pets.s.sync(() -> Pets.record(owner));
        if (rec == null) throw ToolError.notFound(owner.getName() + " has no pets");
        List<StoredPet> all = pets.stored(rec);
        Map<String, String> names = new LinkedHashMap<>();
        for (StoredPet sp : all) names.put(sp.getUUID().toString(), Checks.visibleName(sp.getPetName()));
        String uuid = Checks.pick(ref, names, false, owner.getName());
        StoredPet chosen = all.stream().filter(sp -> sp.getUUID().toString().equals(uuid)).findFirst().orElseThrow();
        return pets.s.sync(() -> {
            for (Pet x : Pets.active(owner)) {
                if (x.getUUID().equals(chosen.getUUID())) {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("result", "it is already active");
                    r.put("pet", Pets.describe(x));
                    return r;
                }
            }
            WorldGroup wg = WorldGroup.getGroupByWorld(owner.getWorld());
            if (!chosen.getWorldGroup().isEmpty() && !chosen.getWorldGroup().equals(wg.getName())) {
                throw new ToolError(ErrorCode.FORBIDDEN, "That pet belongs to world group '" + chosen.getWorldGroup() + "', and "
                        + owner.getName() + " is in '" + wg.getName() + "'.", "Select it from a world of its group.");
            }
            Optional<Pet> act = MyPetApi.getPetManager().activatePet(chosen);
            if (act.isEmpty()) throw new ToolError(ErrorCode.FORBIDDEN, "MyPet did not activate the pet (another plugin, or the owner went offline).");
            Pet p = act.get();
            rec.bindPetToWorldGroup(wg, p.getUUID());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("result", "selected");
            r.put("spawn", Checks.spawnOutcome(p.createEntity().name()));
            r.put("pet", Pets.describe(p));
            return r;
        });
    }

    // ------------------------------------------------------------------ mypet_edit

    static final List<String> EDITS = List.of("rename", "add_xp", "set_level", "heal", "feed", "skilltree");

    ToolDef edit() {
        return ToolDef.builder("mypet_edit")
                .title("MyPet: operator edits")
                .description("""
                        What an operator can do to an online player's active pet. rename {name}; add_xp {xp}; set_level \
                        {level} (1 to MyPet's level cap); heal (full health); feed (full saturation); skilltree {skilltree} \
                        (one that applies to the pet's type; mypet_query skilltrees). pet = UUID or name (default the \
                        selected pet). In an /agent task below ADMIN only the actions in agent-tasks.edit-actions of the \
                        module's config.yml (default: rename), and only on the asking player's own pets. xp and level \
                        are capped by edit.max-add-xp (default 1000000000) and edit.max-level (default 10000).""")
                .schema(Schema.object()
                        .req("action", Schema.enumOf("Action", EDITS))
                        .req("player", Schema.string("The pet's owner (online)"))
                        .prop("pet", petArg())
                        .prop("name", Schema.string("rename: the new name (up to names.max-length characters with tags, default 256)"))
                        .prop("xp", Schema.number("add_xp: XP to add (up to edit.max-add-xp, default 1000000000)").min(0.01))
                        .prop("level", Schema.integer("set_level: the level (up to edit.max-level, default 10000)").min(1))
                        .prop("skilltree", Schema.string("skilltree: its name").maxLength(64)))
                .effect(Effect.WRITE)
                .handler(this::doEdit);
    }

    private ToolResult doEdit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", EDITS);
        Player owner = pets.owner(a.nonBlank("player"));
        Checks.requireOwner(ctx, owner.getUniqueId());
        Settings settings = pets.settings();
        Checks.requireOperator(ctx, action, settings.agentEditActions());
        String ref = a.has("pet") ? a.string("pet") : null;
        String name = action.equals("rename")
                ? Checks.petName(a.string("name"), MyPetGlobal.Name.MAX_LENGTH.get(), settings.maxNameLength()) : null;
        double xp = action.equals("add_xp") ? Checks.xp(a.number("xp"), settings.maxAddXp()) : 0;
        int level = action.equals("set_level") ? Checks.level(a.integer("level"), settings.maxLevel()) : 0;
        String tree = action.equals("skilltree") ? a.nonBlank("skilltree") : null;
        return ToolResult.of(pets.s.sync(() -> {
            Pet p = Pets.activePet(owner, ref);
            Map<String, Object> r = new LinkedHashMap<>();
            switch (action) {
                case "rename" -> rename(p, name, r);
                case "add_xp" -> r.put("added", Pets.round(p.getExperience().addExp(xp)));
                case "set_level" -> {
                    int cap = MyPetGlobal.LevelSystem.Experience.LEVEL_CAP.get();
                    if (cap > 0 && level > cap) throw ToolError.invalid("MyPet's level cap is " + cap);
                    p.getExperience().setExp(level <= 1 ? 0 : p.getExperience().getExpByLevel(level));
                    r.put("result", "level " + p.getExperience().getLevel());
                }
                case "heal" -> {
                    if (p.getStatus() == Pet.PetState.Dead) {
                        throw new ToolError(ErrorCode.FORBIDDEN, "The pet is dead; it respawns in " + p.getRespawnTime() + " s.",
                                "MyPet's /petadmin respawn brings it back at once.");
                    }
                    p.setHealth(p.getMaxHealth());
                    r.put("result", "healed");
                }
                case "feed" -> {
                    p.setSaturation(100);
                    r.put("result", "fed");
                }
                case "skilltree" -> {
                    Skilltree t = skilltree(tree);
                    if (!t.appliesTo(p.getPetType())) {
                        List<String> fits = new ArrayList<>();
                        for (Skilltree x : MyPetApi.getSkilltreeManager().getOrderedSkilltrees()) {
                            if (x.appliesTo(p.getPetType())) fits.add(x.getName());
                        }
                        throw new ToolError(ErrorCode.INVALID_ARGUMENT, "Skilltree " + t.getName() + " does not apply to a "
                                + p.getPetType().name() + "; these do: " + fits, null, Map.of("applicable", fits));
                    }
                    if (!p.setSkilltree(t, PetSelectSkilltreeEvent.Source.ADMIN_COMMAND)) {
                        throw new ToolError(ErrorCode.FORBIDDEN, "MyPet or another plugin refused the skilltree change.");
                    }
                    r.put("result", "skilltree " + t.getName());
                }
                default -> throw ToolError.invalid("Unknown action " + action);
            }
            r.put("pet", Pets.describe(p));
            return r;
        }));
    }

    private static Skilltree skilltree(String name) {
        Skilltree t = MyPetApi.getSkilltreeManager().getSkilltree(name.trim());
        if (t != null) return t;
        for (Skilltree x : MyPetApi.getSkilltreeManager().getSkilltrees()) {
            if (x.getName().equalsIgnoreCase(name.trim())) return x;
        }
        throw ToolError.notFound("No skilltree '" + name + "'", "mypet_query skilltrees lists them");
    }
}
