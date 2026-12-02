package net.angw.mmcp.modules.floodgate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.floodgate.api.FloodgateApi;
import org.geysermc.floodgate.api.player.FloodgatePlayer;

/** floodgate (Bedrock players via Geyser): detection, device info, and simple forms whose answers arrive as events. */
public final class FloodgateModule implements Addon {
    private AddonServices s;
    private final AtomicInteger formIds = new AtomicInteger();


    @Override
    public String id() {
        return "floodgate";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("floodgate");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        FloodgateApi.getInstance().getPlayerPrefix();
    }

    private static Map<String, Object> describe(FloodgatePlayer fp) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("java_name", fp.getJavaUsername());
        m.put("bedrock_name", fp.getUsername());
        m.put("xuid", fp.getXuid());
        m.put("device", String.valueOf(fp.getDeviceOs()));
        m.put("version", fp.getVersion());
        m.put("language", fp.getLanguageCode());
        m.put("ui", String.valueOf(fp.getUiProfile()));
        m.put("input", String.valueOf(fp.getInputMode()));
        m.put("linked_java_account", fp.isLinked());
        return m;
    }

    @Override
    public List<ToolDef> tools() {
        // Built right after probe(), so the API is up; the prefix is set in floodgate's config and may be empty.
        String prefix = FloodgateApi.getInstance().getPlayerPrefix();
        String names = prefix == null || prefix.isEmpty()
                ? "Bedrock player names carry no prefix on this server."
                : "Bedrock player names start with the prefix '" + prefix + "' (action prefix returns it).";
        return List.of(
                ToolDef.builder("floodgate_query")
                        .title("Bedrock players")
                        .description("Bedrock players via Floodgate: who is on Bedrock, device, version. Actions: list (online Bedrock players with device), player {player} (is Bedrock? device, version, XUID, language, input mode, linked Java account), prefix (the Bedrock name prefix). " + names)
                        .schema(Schema.object().req("action", Schema.enumOf("Action", "list", "player", "prefix")).prop("player", Schema.string(null)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("floodgate_edit")
                        .title("Bedrock: send form")
                        .description("Shows a Bedrock player a simple form (title, text, buttons: up to 8 unless the server set another limit). The choice arrives later as an event of type floodgate.form_response (events_poll / events_wait) with the form_id returned here.")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Action", "send_form"))
                                .req("player", Schema.string(null))
                                .req("title", Schema.string("Max 100 characters by default"))
                                .prop("content", Schema.string("Max 1000 characters by default"))
                                .req("buttons", Schema.array(Schema.string(null), "Button labels, max 60 characters each by default").minItems(1)))
                        .effect(Effect.WRITE)
                        .handler(this::form));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("list", "player", "prefix"));
        return ToolResult.of(s.sync(() -> {
            FloodgateApi api = FloodgateApi.getInstance();
            Map<String, Object> m = new LinkedHashMap<>();
            switch (action) {
                case "prefix" -> m.put("prefix", api.getPlayerPrefix());
                case "list" -> {
                    List<Map<String, Object>> list = new ArrayList<>();
                    for (FloodgatePlayer fp : api.getPlayers()) list.add(describe(fp));
                    m.put("bedrock_players", list);
                }
                case "player" -> {
                    OfflinePlayer op = s.player(a.string("player"));
                    boolean bedrock = api.isFloodgateId(op.getUniqueId()) || api.isFloodgatePlayer(op.getUniqueId());
                    m.put("player", op.getName());
                    m.put("bedrock", bedrock);
                    FloodgatePlayer fp = api.getPlayer(op.getUniqueId());
                    if (fp != null) m.putAll(describe(fp));
                }
                default -> throw new IllegalStateException();
            }
            return m;
        }));
    }

    private static void maxLength(String arg, String value, int max) {
        if (value.length() > max) throw ToolError.invalid(arg + " is longer than " + max + " characters");
    }

    private ToolResult form(Args a, CallContext ctx) throws Exception {
        List<String> buttons = a.stringList("buttons");
        String title = a.string("title");
        String content = a.optString("content", "");
        // Limits are read per call, so /mmcp reload applies them.
        int maxButtons = s.config().getInt("forms.max-buttons", 8, 1, 64);
        if (buttons.isEmpty() || buttons.size() > maxButtons) throw ToolError.invalid("A form has 1 to " + maxButtons + " buttons (got " + buttons.size() + ")");
        maxLength("'title'", title, s.config().getInt("forms.max-title-length", 100, 1, 1000));
        maxLength("'content'", content, s.config().getInt("forms.max-content-length", 1000, 1, 10_000));
        int maxButton = s.config().getInt("forms.max-button-length", 60, 1, 1000);
        for (String bt : buttons) maxLength("A button label", bt, maxButton);
        return ToolResult.of(s.sync(() -> {
            Player p = s.onlinePlayer(a.string("player"));
            FloodgateApi api = FloodgateApi.getInstance();
            if (!api.isFloodgatePlayer(p.getUniqueId())) throw new ToolError(ErrorCode.UNSUPPORTED, p.getName() + " is not a Bedrock player");
            int id = formIds.incrementAndGet();
            String name = p.getName();
            SimpleForm.Builder b = SimpleForm.builder().title(title).content(content);
            for (String bt : buttons) b.button(bt);
            b.validResultHandler(r -> s.publish("floodgate.form_response",
                    Map.of("form_id", id, "player", name, "button", r.clickedButtonId(), "text", Untrusted.wrap("form", buttons.get(r.clickedButtonId())))));
            b.closedOrInvalidResultHandler(() -> s.publish("floodgate.form_response", Map.of("form_id", id, "player", name, "closed", true)));
            boolean sent = api.sendForm(p.getUniqueId(), b.build());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("form_id", id);
            m.put("sent", sent);
            return m;
        }));
    }
}
