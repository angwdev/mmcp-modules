package net.angw.mmcp.modules.denizen;

import net.angw.mmcp.api.AddonConfig;
import net.angw.mmcp.modules.denizen.check.ScriptChecker;

/**
 * The module's {@code config.yml} (plugins/MMCP-Denizen/config.yml). Every value is read when it is used, so
 * {@code /mmcp reload} applies without a restart; the defaults here are the module's behaviour before the file existed
 * and match the bundled config.yml.
 */
final class Settings {
    private final AddonConfig c;

    Settings(AddonConfig c) {
        this.c = c;
    }

    // ---- script files ----------------------------------------------------------------------------------------------

    /** Largest script text the tools read, write or check, in bytes (UTF-8). */
    int scriptMaxBytes() {
        return c.getInt("scripts.max-bytes", ScriptFiles.DEFAULT_MAX_BYTES, 1024, 16 * 1024 * 1024);
    }

    /** How long a write, remove or restore waits for another one to finish, in seconds. */
    int scriptLockWaitSeconds() {
        return c.getInt("scripts.lock-wait-seconds", 30, 1, 600);
    }

    /** Checker warnings listed in a write result. */
    int scriptWarningsListed() {
        return c.getInt("scripts.warnings-listed", 20, 0, 10_000);
    }

    // ---- checker ---------------------------------------------------------------------------------------------------

    ScriptChecker.Limits checkerLimits() {
        ScriptChecker.Limits d = ScriptChecker.Limits.DEFAULTS;
        return new ScriptChecker.Limits(
                c.getInt("checker.max-findings", d.maxFindings(), 1, 100_000),
                c.getInt("checker.max-tag-depth", d.maxTagDepth(), 1, 256));
    }

    // ---- captured debug output -------------------------------------------------------------------------------------

    /** A sink for one reload or run, with the configured caps. */
    DebugText.Sink debugSink() {
        return new DebugText.Sink(
                c.getInt("debug.max-lines", DebugText.DEFAULT_MAX_LINES, 1, 100_000),
                c.getInt("debug.max-line-length", DebugText.DEFAULT_MAX_LINE, 80, 100_000));
    }

    /** Reload warnings listed in a result. */
    int reloadWarningsListed() {
        return c.getInt("debug.reload-warnings-listed", 20, 0, 10_000);
    }

    /** Load errors in other files listed in a result. */
    int reloadOtherErrorsListed() {
        return c.getInt("debug.reload-other-errors-listed", 10, 0, 10_000);
    }

    // ---- denizen_run -----------------------------------------------------------------------------------------------

    int runMaxWaitSeconds() {
        return c.getInt("run.max-wait-seconds", 30, 0, 600);
    }

    /** Never above {@link #runMaxWaitSeconds()}, so a call without wait_seconds always passes. */
    int runDefaultWaitSeconds() {
        return Math.min(c.getInt("run.default-wait-seconds", 5, 0, 600), runMaxWaitSeconds());
    }

    int runMaxDefinitions() {
        return c.getInt("run.max-definitions", 32, 1, 10_000);
    }

    int runMaxLineLength() {
        return c.getInt("run.max-line-length", 2000, 16, 100_000);
    }

    // ---- denizen_meta ----------------------------------------------------------------------------------------------

    int metaSearchMaxLimit() {
        return c.getInt("meta.search-max-limit", 50, 1, 1000);
    }

    int metaSearchDefaultLimit() {
        return Math.min(c.getInt("meta.search-default-limit", 10, 1, 1000), metaSearchMaxLimit());
    }

    int metaEventMatches() {
        return c.getInt("meta.event-matches", 5, 1, 1000);
    }

    int metaMechanisms() {
        return c.getInt("meta.mechanisms", 10, 1, 1000);
    }

    int metaTagsNamed() {
        return c.getInt("meta.tags-named", 25, 1, 1000);
    }

    // ---- flags -----------------------------------------------------------------------------------------------------

    int flagMaxValueLength() {
        return c.getInt("flags.max-value-length", 4000, 1, 1_000_000);
    }

    int flagMaxExpireSeconds() {
        return c.getInt("flags.max-expire-seconds", 315_360_000, 1, Integer.MAX_VALUE);
    }
}
