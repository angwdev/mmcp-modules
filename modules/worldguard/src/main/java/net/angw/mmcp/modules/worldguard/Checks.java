package net.angw.mmcp.modules.worldguard;

import com.sk89q.worldedit.util.Location;
import com.sk89q.worldguard.protection.association.RegionAssociable;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import java.util.ArrayList;
import java.util.List;

/**
 * The actions worldguard_query action=can answers and MMCP's protection check enforces for the agent body, each tested
 * the way WorldGuard's own listeners test it (RegionProtectionListener, the entry/exit session handlers).
 */
final class Checks {
    private Checks() {
    }

    enum Mode {
        /** testBuild: build (deny counts as unset) combined with the flags; an explicit allow on a flag wins. */
        BUILD,
        /** PvP: testBuild with pvp at the target, and pvp not denied where the attacker and the target stand. */
        PVP,
        /** Allowed unless a flag is explicitly deny (entry, exit). */
        NOT_DENY
    }

    record Check(String name, Mode mode, List<StateFlag> flags) {
        /** The flags whose values decide the check (build first for build-like checks). */
        List<StateFlag> deciding() {
            if (mode == Mode.NOT_DENY) return flags;
            List<StateFlag> out = new ArrayList<>();
            out.add(Flags.BUILD);
            for (StateFlag f : flags) {
                if (f != Flags.BUILD) out.add(f);
            }
            return out;
        }
    }

    static final List<Check> ALL = List.of(
            new Check("build", Mode.BUILD, List.of()),
            new Check("break", Mode.BUILD, List.of(Flags.BLOCK_BREAK)),
            new Check("place", Mode.BUILD, List.of(Flags.BLOCK_PLACE)),
            new Check("use", Mode.BUILD, List.of(Flags.USE, Flags.INTERACT)),
            new Check("container", Mode.BUILD, List.of(Flags.CHEST_ACCESS)),
            new Check("pvp", Mode.PVP, List.of(Flags.PVP)),
            new Check("animals", Mode.BUILD, List.of(Flags.DAMAGE_ANIMALS)),
            new Check("entity", Mode.BUILD, List.of(Flags.INTERACT)),
            new Check("vehicle", Mode.BUILD, List.of(Flags.DESTROY_VEHICLE)),
            new Check("entry", Mode.NOT_DENY, List.of(Flags.ENTRY)),
            new Check("exit", Mode.NOT_DENY, List.of(Flags.EXIT)));

    static Check named(String name) {
        for (Check c : ALL) {
            if (c.name().equals(name)) return c;
        }
        throw new IllegalArgumentException(name);
    }

    /**
     * @param at       where the action lands (the block, or where the victim stands)
     * @param attacker where the subject stands (PvP only)
     */
    static boolean test(RegionQuery q, Location at, Location attacker, RegionAssociable subject, Check c) {
        StateFlag[] flags = c.flags().toArray(new StateFlag[0]);
        return switch (c.mode()) {
            case BUILD -> q.testBuild(at, subject, flags);
            case PVP -> q.testBuild(at, subject, flags)
                    && q.queryState(attacker, subject, flags) != StateFlag.State.DENY
                    && q.queryState(at, subject, flags) != StateFlag.State.DENY;
            case NOT_DENY -> q.queryState(at, subject, flags) != StateFlag.State.DENY;
        };
    }
}
