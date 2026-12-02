package net.angw.mmcp.modules.chatcontrol;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AgentChannel;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.mineacademy.chatcontrol.api.ChannelPostChatEvent;
import org.mineacademy.chatcontrol.api.ChatControlAPI;
import org.mineacademy.chatcontrol.model.Checker;

/**
 * ChatControl static API; every per-player call is guarded with isPlayerCached (they throw otherwise).
 * Also the agent chat channel ({@code agent.chat}): lines written there go to the agent as /agent would,
 * and (private: true) reach no one but the writer.
 */
public final class ChatControlModule implements Addon {
    private AddonServices s;


    @Override
    public String id() {
        return "chatcontrol";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("ChatControl");
    }

    @Override
    public void probe() {
        ChatControlAPI.isChatMuted();
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
        AgentChannel chat = s.agentChannel();
        if (chat.enabled() && !ChatControlAPI.isChannelInstalled(chat.channel())) {
            s.logger().info("Agent chat: ChatControl has no channel '" + chat.channel() + "' yet. Add it under Channels.List "
                    + "in ChatControl's settings.yml (docs/AGENT.md has one ready), then /chc reload.");
        }
        // After ChatControl's rules (anti-spam, filters) ran and before it delivers: HIGHEST, not MONITOR,
        // because the recipients are narrowed here.
        s.on(ChannelPostChatEvent.class, EventPriority.HIGHEST, true, this::onChannelChat);
        s.on(org.bukkit.event.player.PlayerJoinEvent.class, ev -> remindLater(ev.getPlayer(), 0));
    }

    /**
     * ChatControl puts a player back into the channels they were in, in the same mode: someone who last wrote in the
     * agent channel sends every chat line to the agent after logging in again (each one a paid task). They are told.
     * ChatControl loads its player data after the join, so this waits for it (up to 15 s).
     */
    private void remindLater(Player p, int tries) {
        AgentChannel chat = s.agentChannel();
        if (!chat.enabled() || !s.config().getBoolean("agent-chat.remind-on-join", true) || tries > 30) return;
        Bukkit.getScheduler().runTaskLater(s.plugin(), () -> {
            if (!p.isOnline()) return;
            if (!ChatControlAPI.isPlayerCached(p)) {
                remindLater(p, tries + 1);
                return;
            }
            try {
                org.mineacademy.chatcontrol.model.Channel ch = org.mineacademy.chatcontrol.model.Channel.findChannel(chat.channel());
                if (ch != null && ch.isInChannel(p) && ch.getChannelMode(p) == org.mineacademy.chatcontrol.model.ChannelMode.WRITE) {
                    p.sendMessage(net.kyori.adventure.text.Component.text("You are writing in the '" + chat.channel()
                            + "' channel: everything you type goes to the agent. Type /channel leave " + chat.channel()
                            + " (or join another channel) to chat normally.", net.kyori.adventure.text.format.NamedTextColor.GOLD));
                }
            } catch (RuntimeException | LinkageError e) {
                s.logger().fine("agent channel reminder skipped: " + e);
            }
        }, 10);
    }

    @Override
    public Map<String, Object> status() {
        AgentChannel chat = s.agentChannel();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("agent_chat", chat.enabled() ? chat.channel() : "off");
        if (chat.enabled()) {
            try {
                m.put("agent_channel_installed", ChatControlAPI.isChannelInstalled(chat.channel()));
            } catch (RuntimeException e) {
                m.put("agent_channel_installed", "unknown");
            }
        }
        return m;
    }

    /** Any thread (ChatControl posts player chat asynchronously). */
    private void onChannelChat(ChannelPostChatEvent ev) {
        AgentChannel chat = s.agentChannel();
        if (!chat.enabled() || !ev.getChannel().getName().equalsIgnoreCase(chat.channel())) return;
        if (!(ev.getSender() instanceof Player player)) return;
        if (ev.isCancelledSilently()) return; // a rule hid it: ChatControl shows it to the writer only, the agent ignores it
        if (chat.hideOthers()) ev.getRecipients().removeIf(p -> !p.getUniqueId().equals(player.getUniqueId()));
        String text = MiniMessage.miniMessage().stripTags(ev.getMessage()).strip();
        if (text.isEmpty()) return;
        Bukkit.getScheduler().runTask(s.plugin(), () -> {
            if (player.isOnline()) chat.submit(player, text);
        });
    }

    private Player cached(String name) {
        Player p = s.onlinePlayer(name);
        if (!ChatControlAPI.isPlayerCached(p)) throw new ToolError(ErrorCode.BUSY, "ChatControl has not loaded " + p.getName() + " yet; retry shortly.");
        return p;
    }

    /** The message argument, within the configured length (read per call, so /mmcp reload applies). */
    private String message(Args a) {
        String msg = a.string("message");
        int max = s.config().getInt("messages.max-length", 500, 1, 10_000);
        if (msg.length() > max) throw ToolError.invalid("'message' is longer than " + max + " characters");
        return msg;
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("chatcontrol_query")
                        .title("ChatControl: state and rule check")
                        .description("Reads ChatControl state: chat mute, channels, newcomers, message checks. Actions: status (global chat mute), channel {channel} (is it installed?), newcomer {player}, check {player, message}: would ChatControl's rules block or rewrite this message from that player (nothing is sent).")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "status", "channel", "newcomer", "check"))
                                .prop("player", Schema.string(null)).prop("channel", Schema.string(null))
                                .prop("message", Schema.string("The server sets the max length, 500 by default")))
                        .effect(Effect.READ)
                        .handler((a, ctx) -> ToolResult.of(s.sync(() -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            switch (a.action("action", List.of("status", "channel", "newcomer", "check"))) {
                                case "status" -> m.put("chat_muted", ChatControlAPI.isChatMuted());
                                case "channel" -> m.put("installed", ChatControlAPI.isChannelInstalled(a.nonBlank("channel")));
                                case "newcomer" -> m.put("newcomer", ChatControlAPI.isNewcomer(cached(a.string("player"))));
                                default -> {
                                    Checker c = ChatControlAPI.checkMessage(cached(a.string("player")), message(a));
                                    m.put("blocked_silently", c.isCancelledSilently());
                                    m.put("rewritten", c.isMessageChanged());
                                    m.put("result", Untrusted.wrap("chatcontrol", c.getMessage()));
                                }
                            }
                            return m;
                        }))),
                ToolDef.builder("chatcontrol_edit")
                        .title("ChatControl: send to channel")
                        .description("Sends a message into a ChatControl channel as the console (send {channel, message}). Use chat_send for plain broadcasts.")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "send"))
                                .req("channel", Schema.string(null)).req("message", Schema.string("The server sets the max length, 500 by default")))
                        .effect(Effect.WRITE)
                        .handler((a, ctx) -> ToolResult.of(s.sync(() -> {
                            String msg = message(a).trim();
                            if (msg.isEmpty()) throw ToolError.invalid("'message' must not be blank");
                            String low = msg.toLowerCase(Locale.ROOT);
                            if (low.contains("run_command") || low.contains("<click")) {
                                throw new ToolError(ErrorCode.TIER_DENIED, "Messages with click actions need ADMIN.");
                            }
                            String ch = a.nonBlank("channel");
                            if (!ChatControlAPI.isChannelInstalled(ch)) throw ToolError.notFound("No ChatControl channel '" + ch + "'");
                            ChatControlAPI.sendMessage(Bukkit.getConsoleSender(), ch, msg);
                            return Map.of("sent", true, "channel", ch);
                        }))));
    }
}
