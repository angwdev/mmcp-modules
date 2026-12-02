package net.angw.mmcp.modules.worldedit;

import com.fastasyncworldedit.core.internal.exception.FaweException;
import com.fastasyncworldedit.core.limit.FaweLimit;
import com.sk89q.worldedit.EditSessionBuilder;

/**
 * FastAsyncWorldEdit-only calls. Only touched when FAWE is the running implementation, so stock WorldEdit never loads
 * this class (its EditSessionBuilder has neither fastMode(Boolean) nor limit(FaweLimit)).
 */
final class Fawe {
    private Fawe() {}

    /**
     * FAWE ignores the builder's maxBlocks: an edit without a player gets FaweLimit.MAX. This gives the session its own
     * copy of that limit with MMCP's change cap, keeps history on (fast mode off, so undo works) and lets FAWE stop an
     * edit when the server runs low on memory.
     */
    static EditSessionBuilder tune(EditSessionBuilder b, int maxBlocks) {
        b.fastMode(false).checkMemory(true);
        if (maxBlocks < 0) return b;   // no cap: FAWE's default for an edit without a player
        try {
            FaweLimit limit = FaweLimit.MAX.copy();
            limit.MAX_CHANGES.set(maxBlocks);
            b.limit(limit);
        } catch (LinkageError e) {
            // A FAWE release with another FaweLimit layout: the pre-checked volume is the only cap then.
        }
        return b;
    }

    /** FAWE's reason when {@code t} (or a cause) is one of its cancellations (limits, low memory), else null. */
    static String failure(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof FaweException fe) return fe.getType() == null ? "FAWE" : fe.getType().name();
        }
        return null;
    }
}
