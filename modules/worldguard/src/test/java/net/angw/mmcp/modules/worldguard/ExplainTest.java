package net.angw.mmcp.modules.worldguard;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class ExplainTest {
    private static final int GLOBAL = Integer.MIN_VALUE;

    private static Explain.Entry e(String id, int priority, String value, boolean member) {
        return new Explain.Entry(id, priority, List.of(), value, value == null ? null : id, false, member);
    }

    @Test
    void highestPriorityValueDecides() {
        List<Explain.Entry> es = List.of(e("shop", 10, "allow", false), e("spawn", 0, "deny", false));
        Explain.Decision d = Explain.decide(es, "allow", false, false, false);
        assertEquals("flag", d.via());
        assertEquals(List.of("shop"), d.regions());
    }

    @Test
    void denyWinsAmongEqualPriorities() {
        List<Explain.Entry> es = List.of(e("a", 5, "allow", false), e("b", 5, "deny", false));
        Explain.Decision d = Explain.decide(es, "deny", false, false, false);
        assertEquals(List.of("b"), d.regions());
    }

    @Test
    void parentOfConsideredRegionIsIgnored() {
        Explain.Entry child = new Explain.Entry("plot", 0, List.of("town"), "allow", "plot", false, false);
        Explain.Entry parent = e("town", 0, "deny", false);
        Explain.Decision d = Explain.decide(List.of(child, parent), "allow", false, false, false);
        assertEquals(List.of("plot"), d.regions());
    }

    @Test
    void inheritedValueNamesTheParent() {
        Explain.Entry child = new Explain.Entry("plot", 0, List.of("town"), "deny", "town", false, false);
        Explain.Decision d = Explain.decide(List.of(child), "deny", false, false, false);
        assertEquals(List.of("plot (from parent town)"), d.regions());
    }

    @Test
    void unsetBuildFallsBackToMembership() {
        List<Explain.Entry> es = List.of(e("spawn", 10, null, false), e("__global__", GLOBAL, null, false));
        Explain.Decision d = Explain.decide(es, null, true, true, false);
        assertEquals("not_member", d.via());
        assertEquals(List.of("spawn"), d.regions());
    }

    @Test
    void memberOfTheTopRegionMayBuild() {
        List<Explain.Entry> es = List.of(e("home", 10, null, true), e("town", 0, null, false));
        Explain.Decision d = Explain.decide(es, "allow", true, true, false);
        assertEquals("member", d.via());
        assertEquals(List.of("home"), d.regions());
    }

    @Test
    void passthroughRegionTakesNoPartInMembership() {
        Explain.Entry pass = new Explain.Entry("deco", 10, List.of(), null, null, true, false);
        List<Explain.Entry> es = List.of(pass, e("town", 0, null, false));
        Explain.Decision d = Explain.decide(es, null, true, true, false);
        assertEquals("not_member", d.via());
        assertEquals(List.of("town"), d.regions());
    }

    @Test
    void noRegionMeansDefault() {
        Explain.Decision d = Explain.decide(List.of(), null, true, true, false);
        assertEquals("default", d.via());
        assertEquals(List.of(), d.regions());
    }

    @Test
    void firstValueWinsWithoutConflictStrategy() {
        List<Explain.Entry> es = List.of(e("a", 5, "Hi", false), e("b", 5, "Yo", false));
        Explain.Decision d = Explain.decide(es, "Hi", false, false, true);
        assertEquals(List.of("a"), d.regions());
    }

    @Test
    void implicitMembershipHidesLowerPriorityValues() {
        // A higher region without passthrough and without the flag hides a lower region's build allow.
        List<Explain.Entry> es = List.of(e("spawn", 10, null, false), e("town", 0, "allow", false));
        Explain.Decision d = Explain.decide(es, null, true, true, false);
        assertEquals("not_member", d.via());
        assertEquals(List.of("spawn"), d.regions());
    }
}
