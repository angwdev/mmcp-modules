package net.angw.mmcp.modules.worldguard;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Says which regions decided a flag's value at a spot, by walking the applicable regions the way WorldGuard's
 * FlagValueCalculator does (priority order, parents of a considered region ignored, membership for build-like flags
 * left unset). The value itself always comes from WorldGuard's own query; this only attributes it. No WorldGuard types,
 * so it is unit-tested.
 */
final class Explain {
    private Explain() {
    }

    /**
     * One applicable region, in WorldGuard's order: highest priority first, {@code __global__} last (with
     * {@link Integer#MIN_VALUE} as its priority).
     *
     * @param ancestors   the region's parent chain (ids), nearest first
     * @param value       the flag's effective value for the subject (own or inherited, region group applied); null if none
     * @param setIn       the region of the chain the value comes from (this one or an ancestor); null with no value
     * @param passthrough whether the region's effective passthrough is allow (it then takes no part in membership)
     * @param member      whether the subject is a member or owner of the region
     */
    record Entry(String id, int priority, List<String> ancestors, String value, String setIn, boolean passthrough,
                 boolean member) {
    }

    /**
     * @param via     {@code flag} (set in {@code regions}), {@code not_member} (a build-like flag left unset, and the
     *                subject is not a member of {@code regions}), {@code member} (unset, the subject is a member of all
     *                the regions that count), or {@code default} (no region decides: the flag's default)
     * @param regions region ids; a value inherited from a parent reads {@code child (from parent p)}
     */
    record Decision(String via, List<String> regions) {
    }

    /**
     * @param result             the value WorldGuard returned (as {@link Entry#value} renders it), or null
     * @param membershipDefault  the flag falls back to membership when no region sets it (build and its kin)
     * @param implicitMembership a region without passthrough hides lower priorities even without a value (build)
     * @param firstOnly          the flag has no conflict strategy: the first value found wins
     */
    static Decision decide(List<Entry> entries, String result, boolean membershipDefault, boolean implicitMembership,
                           boolean firstOnly) {
        int minPriority = Integer.MIN_VALUE;
        Set<String> ignored = new HashSet<>();
        List<Entry> considered = new ArrayList<>();
        for (Entry e : entries) {
            if (e.priority() < minPriority) break;
            if (ignored.contains(e.id())) continue;
            if (e.value() != null) {
                minPriority = e.priority();
                if (firstOnly) return new Decision("flag", List.of(name(e)));
                considered.add(e);
            }
            ignored.addAll(e.ancestors());
            if (e.priority() != minPriority && implicitMembership && !e.passthrough()) minPriority = e.priority();
        }
        if (!considered.isEmpty()) {
            List<String> matching = new ArrayList<>();
            for (Entry e : considered) {
                if (e.value().equals(result)) matching.add(name(e));
            }
            if (matching.isEmpty()) {
                for (Entry e : considered) matching.add(name(e));
            }
            return new Decision("flag", matching);
        }
        if (membershipDefault) {
            Decision d = membership(entries);
            if (d != null) return d;
        }
        return new Decision("default", List.of());
    }

    /** WorldGuard's getMembership: the highest-priority regions without passthrough; null when there are none. */
    static Decision membership(List<Entry> entries) {
        int minPriority = Integer.MIN_VALUE;
        Set<String> ignored = new HashSet<>();
        List<String> memberOf = new ArrayList<>();
        for (Entry e : entries) {
            if (e.priority() < minPriority) break;
            if (e.passthrough() || ignored.contains(e.id())) continue;
            minPriority = e.priority();
            if (!e.member()) return new Decision("not_member", List.of(e.id()));
            memberOf.add(e.id());
            ignored.addAll(e.ancestors());
        }
        return memberOf.isEmpty() ? null : new Decision("member", memberOf);
    }

    private static String name(Entry e) {
        return e.setIn() == null || e.setIn().equals(e.id()) ? e.id() : e.id() + " (from parent " + e.setIn() + ")";
    }
}
