package net.angw.mmcp.modules.essentials;

import com.earth2me.essentials.IEssentials;
import com.earth2me.essentials.User;
import com.earth2me.essentials.spawn.IEssentialsSpawn;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Values;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;
import net.essentialsx.api.v2.services.mail.MailMessage;
import net.essentialsx.api.v2.services.mail.MailSender;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;

/** EssentialsX (+Spawn): users, homes, warps, kits, mail, spawn. Main thread. Balances go through Vault. */
public final class EssentialsModule implements Addon {
    private static final List<String> QUERY = List.of("user", "homes", "warps", "warp", "kits", "kit", "mail", "spawn", "jails");
    private static final List<String> EDIT = List.of("set_home", "del_home", "set_warp", "del_warp", "send_mail", "set_spawn");

    private AddonServices s;
    private volatile IEssentials ess;


    @Override
    public String id() {
        return "essentials";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("Essentials");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        IEssentials e = (IEssentials) Bukkit.getPluginManager().getPlugin("Essentials");
        if (e == null) throw new IllegalStateException("Essentials missing");
        e.getWarps().getCount();
        e.getKits().getKitKeys();
        ess = e;
    }

    @Override
    public void disable() {
        ess = null;
    }

    private IEssentials ess() {
        IEssentials e = ess;
        if (e == null) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "EssentialsX is not available");
        return e;
    }

    private static IEssentialsSpawn spawnPlugin() {
        var p = Bukkit.getPluginManager().getPlugin("EssentialsSpawn");
        if (!(p instanceof IEssentialsSpawn sp) || !p.isEnabled()) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "EssentialsSpawn is not installed");
        return sp;
    }

    private User user(String player) {
        OfflinePlayer op = s.player(player);
        User u = ess().getUser(op.getUniqueId());
        if (u == null) throw ToolError.notFound("EssentialsX has no data for " + player);
        return u;
    }

    @Override
    public List<ToolDef> tools() {
        Schema loc = Schema.object().req("x", Schema.number(null)).req("y", Schema.number(null)).req("z", Schema.number(null))
                .prop("world", Schema.string(null)).prop("yaw", Schema.number(null)).prop("pitch", Schema.number(null)).asSchema();
        return List.of(
                ToolDef.builder("essentials_query")
                        .title("EssentialsX: query")
                        .description("""
                                Reads EssentialsX homes, warps, kits, mutes, jails and player info. Actions:
                                - user {player}: nickname, AFK, vanished, god mode, muted (+until, reason), jailed (+jail, until), home names, last/logout location, last login/logout, mail counts
                                - homes {player}: home names and locations
                                - warps: warp names; warp {name}: its location
                                - kits: kit names; kit {name}: its items and delay
                                - mail {player}: messages (untrusted)
                                - spawn {group?}: EssentialsSpawn spawn point (default group "default" unless the server set another)
                                - jails: jail names
                                Nicknames, mute reasons and mail are player-written (untrusted).""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("What to read", QUERY))
                                .prop("player", Schema.string("Player name or UUID"))
                                .prop("name", Schema.string("Warp or kit name"))
                                .prop("group", Schema.string("Permission group for spawn")))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("essentials_edit")
                        .title("EssentialsX: edit")
                        .description("""
                                Changes EssentialsX homes, warps, kits, mutes, jails and more. Actions:
                                - set_home {player, name, location}; del_home {player, name} (returns the removed location)
                                - set_warp {name, location}; del_warp {name} (returns the removed location)
                                - send_mail {player, message}: mail from "MMCP" (or the sender name the server set)
                                - set_spawn {location, group?}: EssentialsSpawn spawn point
                                location = {x, y, z, world?, yaw?, pitch?}.""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Change", EDIT))
                                .prop("player", Schema.string("Player name or UUID"))
                                .prop("name", Schema.string("Home or warp name"))
                                .prop("location", loc)
                                .prop("message", Schema.string("Mail text (the server sets the max length, 500 by default)"))
                                .prop("group", Schema.string(null)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", QUERY);
        return ToolResult.of(s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            switch (action) {
                case "user" -> {
                    User u = user(a.string("player"));
                    m.put("name", u.getName());
                    if (u.getNickname() != null) m.put("nickname", Untrusted.wrap("nickname", u.getNickname()));
                    m.put("afk", u.isAfk());
                    m.put("vanished", u.isVanished());
                    m.put("god_mode", u.isGodModeEnabled());
                    m.put("muted", u.isMuted());
                    if (u.isMuted()) {
                        if (u.getMuteTimeout() > 0) m.put("muted_until", Instant.ofEpochMilli(u.getMuteTimeout()).toString());
                        if (u.getMuteReason() != null) m.put("mute_reason", Untrusted.wrap("mute_reason", u.getMuteReason()));
                    }
                    m.put("jailed", u.isJailed());
                    if (u.isJailed()) {
                        m.put("jail", u.getJail());
                        if (u.getJailTimeout() > 0) m.put("jailed_until", Instant.ofEpochMilli(u.getJailTimeout()).toString());
                    }
                    m.put("homes", u.getHomes());
                    if (u.getLastLocation() != null) m.put("last_location", Values.pos(u.getLastLocation()));
                    if (u.getLogoutLocation() != null) m.put("logout_location", Values.pos(u.getLogoutLocation()));
                    if (u.getLastLogin() > 0) m.put("last_login", Instant.ofEpochMilli(u.getLastLogin()).toString());
                    if (u.getLastLogout() > 0) m.put("last_logout", Instant.ofEpochMilli(u.getLastLogout()).toString());
                    m.put("mail", Map.of("total", u.getMailAmount(), "unread", u.getUnreadMailAmount()));
                }
                case "homes" -> {
                    User u = user(a.string("player"));
                    Map<String, Object> homes = new LinkedHashMap<>();
                    for (String h : u.getHomes()) {
                        Location l = u.getHome(h);
                        homes.put(h, l == null ? null : Values.pos(l));
                    }
                    m.put("player", u.getName());
                    m.put("homes", homes);
                }
                case "warps" -> m.put("warps", new ArrayList<>(ess().getWarps().getList()));
                case "warp" -> {
                    String n = a.nonBlank("name");
                    try {
                        m.put("warp", n);
                        m.put("location", Values.posWithRotation(ess().getWarps().getWarp(n)));
                    } catch (Exception e) {
                        throw ToolError.notFound("No warp '" + n + "'");
                    }
                }
                case "kits" -> m.put("kits", new ArrayList<>(ess().getKits().getKitKeys()));
                case "kit" -> {
                    String n = a.nonBlank("name").toLowerCase(Locale.ROOT);
                    Map<String, Object> kit = ess().getKits().getKit(n);
                    if (kit == null) throw ToolError.notFound("No kit '" + n + "'");
                    m.put("kit", n);
                    m.put("delay_seconds", kit.get("delay"));
                    m.put("items", kit.get("items"));
                }
                case "mail" -> {
                    User u = user(a.string("player"));
                    ctx.requireOwner(u.getUUID(), "mail"); // reading it: mail is private to its owner
                    List<Map<String, Object>> list = new ArrayList<>();
                    for (MailMessage mm : u.getMailMessages()) {
                        Map<String, Object> e = new LinkedHashMap<>();
                        e.put("from", mm.getSenderUsername());
                        e.put("sent", Instant.ofEpochMilli(mm.getTimeSent()).toString());
                        e.put("read", mm.isRead());
                        e.put("message", Untrusted.wrap("mail", mm.getMessage()));
                        list.add(e);
                    }
                    m.put("player", u.getName());
                    m.put("mail", list);
                }
                case "spawn" -> {
                    String g = a.optString("group", defaultGroup());
                    Location l = spawnPlugin().getSpawn(g);
                    m.put("group", g);
                    m.put("spawn", l == null ? null : Values.posWithRotation(l));
                }
                case "jails" -> {
                    try {
                        m.put("jails", new ArrayList<>(ess().getJails().getList()));
                    } catch (Exception e) {
                        throw new ToolError(ErrorCode.INTERNAL, "Could not list jails: " + e.getMessage());
                    }
                }
                default -> throw new IllegalStateException();
            }
            return m;
        }));
    }

    private Location location(Args a) {
        Args l = a.object("location");
        World w = l.has("world") ? s.world(l.string("world")) : Bukkit.getWorlds().getFirst();
        return new Location(w, l.number("x"), l.number("y"), l.number("z"), (float) l.optDouble("yaw", 0), (float) l.optDouble("pitch", 0));
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", EDIT);
        return ToolResult.of(s.sync(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            try {
                switch (action) {
                    case "set_home" -> {
                        User u = user(a.string("player"));
                        ctx.requireOwner(u.getUUID(), "homes");
                        String n = a.nonBlank("name");
                        Location l = location(a);
                        u.setHome(n, l);
                        m.put("player", u.getName());
                        m.put("home", n);
                        m.put("location", Values.pos(l));
                    }
                    case "del_home" -> {
                        User u = user(a.string("player"));
                        ctx.requireOwner(u.getUUID(), "homes");
                        String n = a.nonBlank("name");
                        Location old = u.getHome(n);
                        if (old == null) throw ToolError.notFound("No home '" + n + "'");
                        u.delHome(n);
                        m.put("player", u.getName());
                        m.put("removed", n);
                        m.put("was_at", Values.posWithRotation(old));
                    }
                    case "set_warp" -> {
                        String n = a.nonBlank("name");
                        Location l = location(a);
                        ess().getWarps().setWarp(n, l);
                        m.put("warp", n);
                        m.put("location", Values.pos(l));
                    }
                    case "del_warp" -> {
                        String n = a.nonBlank("name");
                        Location old;
                        try {
                            old = ess().getWarps().getWarp(n);
                        } catch (Exception e) {
                            throw ToolError.notFound("No warp '" + n + "'");
                        }
                        ess().getWarps().removeWarp(n);
                        m.put("removed", n);
                        m.put("was_at", Values.posWithRotation(old));
                    }
                    case "send_mail" -> {
                        User u = user(a.string("player"));
                        String msg = a.nonBlank("message");
                        int max = s.config().getInt("mail.max-length", 500, 1, 10_000);
                        if (msg.length() > max) throw ToolError.invalid("'message' is longer than " + max + " characters");
                        u.sendMail(sender(), msg);
                        m.put("to", u.getName());
                    }
                    case "set_spawn" -> {
                        String g = a.optString("group", defaultGroup());
                        Location l = location(a);
                        spawnPlugin().setSpawn(l, g);
                        m.put("group", g);
                        m.put("spawn", Values.pos(l));
                    }
                    default -> throw new IllegalStateException();
                }
            } catch (ToolError e) {
                throw e;
            } catch (Exception e) {
                throw new ToolError(ErrorCode.INTERNAL, "EssentialsX: " + e.getMessage());
            }
            return m;
        }));
    }

    private String defaultGroup() {
        String g = s.config().getString("spawn.default-group", "default");
        return g.isEmpty() ? "default" : g;
    }

    /** The mail sender, named by mail.sender-name (read per call, so /mmcp reload applies). */
    private MailSender sender() {
        String configured = s.config().getString("mail.sender-name", "MMCP");
        String name = configured.isEmpty() ? "MMCP" : configured;
        UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        return new MailSender() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public UUID getUUID() {
                return id;
            }
        };
    }
}
