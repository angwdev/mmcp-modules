package net.angw.mmcp.modules.realisticseasons;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.casperge.realisticseasons.api.SeasonsAPI;
import me.casperge.realisticseasons.calendar.Date;
import me.casperge.realisticseasons.season.Season;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Values;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * RealisticSeasons via SeasonsAPI. Setters were reported broken in 12.0.0, so edits re-read the
 * value and say so if it did not change.
 */
public final class SeasonsModule implements Addon {
    private static final List<String> SEASONS = List.of("winter", "spring", "summer", "fall");
    private AddonServices s;


    @Override
    public String id() {
        return "realisticseasons";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("RealisticSeasons");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        SeasonsAPI.getInstance();
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("realisticseasons_query")
                        .title("Seasons: calendar and temperature")
                        .description("RealisticSeasons for a world: season, date (day/month/year), month and weekday names, in-world clock, active events; with player: their temperature and the air temperature where they stand; with x/y/z: air temperature there.")
                        .schema(Schema.object()
                                .prop("world", Values.worldArg()).prop("player", Schema.string(null))
                                .prop("x", Schema.integer(null)).prop("y", Schema.integer(null)).prop("z", Schema.integer(null)))
                        .effect(Effect.READ)
                        .handler((a, ctx) -> ToolResult.of(s.sync(() -> {
                            SeasonsAPI api = SeasonsAPI.getInstance();
                            World w = s.world(a.optString("world", null));
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("world", w.getName());
                            m.put("season", String.valueOf(api.getSeason(w)).toLowerCase(Locale.ROOT));
                            Date d = api.getDate(w);
                            if (d != null) m.put("date", Map.of("day", d.getDay(), "month", d.getMonth(), "year", d.getYear()));
                            m.put("month_name", api.getCurrentMonthName(w));
                            m.put("weekday", api.getDayOfWeek(w));
                            m.put("clock", String.format(Locale.ROOT, "%02d:%02d:%02d", api.getHours(w), api.getMinutes(w), api.getSeconds(w)));
                            m.put("active_events", api.getActiveEvents(w));
                            if (a.has("player")) {
                                Player p = s.onlinePlayer(a.string("player"));
                                m.put("player_temperature", api.getTemperature(p));
                                m.put("air_temperature_at_player", api.getAirTemperature(p.getLocation()));
                            }
                            if (a.has("x")) m.put("air_temperature", api.getAirTemperature(new Location(w, a.integer("x"), a.integer("y"), a.integer("z"))));
                            return m;
                        }))),
                ToolDef.builder("realisticseasons_edit")
                        .title("Seasons: change")
                        .description("Sets the RealisticSeasons season, date or a player's temperature. set_season {world?, season: winter|spring|summer|fall}; set_date {world?, day, month, year?}; temperature_effect {player, degrees, seconds} (temporary). If the plugin ignores a change, the result says so — fall back to its commands (command_search plugin=RealisticSeasons).")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "set_season", "set_date", "temperature_effect"))
                                .prop("world", Values.worldArg())
                                .prop("season", Schema.enumOf("Season", SEASONS))
                                .prop("day", Schema.integer(null).range(1, 400)).prop("month", Schema.integer(null).range(1, 12))
                                .prop("year", Schema.integer(null).range(0, 100000))
                                .prop("player", Schema.string(null))
                                .prop("degrees", Schema.integer("Change either way (the server sets the max, 100 by default)"))
                                .prop("seconds", Schema.integer("Duration (the server sets the max, 86400 by default)").min(1)))
                        .effect(Effect.WRITE)
                        .handler((a, ctx) -> ToolResult.of(s.sync(() -> {
                            SeasonsAPI api = SeasonsAPI.getInstance();
                            Map<String, Object> m = new LinkedHashMap<>();
                            String action = a.action("action", List.of("set_season", "set_date", "temperature_effect"));
                            m.put("action", action);
                            switch (action) {
                                case "set_season" -> {
                                    World w = s.world(a.optString("world", null));
                                    Season want = Season.valueOf(a.action("season", SEASONS).toUpperCase(Locale.ROOT));
                                    api.setSeason(w, want);
                                    Season now = api.getSeason(w);
                                    m.put("season", String.valueOf(now).toLowerCase(Locale.ROOT));
                                    if (now != want) m.put("warning", "The plugin did not apply the change via its API; use its command instead.");
                                }
                                case "set_date" -> {
                                    World w = s.world(a.optString("world", null));
                                    Date cur = api.getDate(w);
                                    int year = a.has("year") ? a.integer("year") : cur == null ? 1 : cur.getYear();
                                    api.setDate(w, new Date(a.integer("day"), a.integer("month"), year));
                                    Date now = api.getDate(w);
                                    m.put("date", now == null ? null : Map.of("day", now.getDay(), "month", now.getMonth(), "year", now.getYear()));
                                    if (now == null || now.getDay() != a.integer("day") || now.getMonth() != a.integer("month")) {
                                        m.put("warning", "The plugin did not apply the change via its API; use its command instead.");
                                    }
                                }
                                case "temperature_effect" -> {
                                    Player p = s.onlinePlayer(a.string("player"));
                                    ctx.requireOwner(p.getUniqueId(), "temperature");
                                    // Limits read per call, so /mmcp reload applies them.
                                    int maxDegrees = s.config().getInt("temperature-effect.max-degrees", 100, 1, 1000);
                                    int maxSeconds = s.config().getInt("temperature-effect.max-seconds", 86400, 1, 604_800);
                                    int degrees = a.integer("degrees");
                                    int seconds = a.integer("seconds");
                                    if (degrees < -maxDegrees || degrees > maxDegrees) {
                                        throw ToolError.invalid("'degrees' must be between " + -maxDegrees + " and " + maxDegrees + " (got " + degrees + ")");
                                    }
                                    if (seconds < 1 || seconds > maxSeconds) {
                                        throw ToolError.invalid("'seconds' must be between 1 and " + maxSeconds + " (got " + seconds + ")");
                                    }
                                    api.applyTimedTemperatureEffect(p, degrees, seconds);
                                    m.put("player", p.getName());
                                }
                                default -> throw new ToolError(ErrorCode.INVALID_ARGUMENT, action);
                            }
                            return m;
                        }))));
    }
}
