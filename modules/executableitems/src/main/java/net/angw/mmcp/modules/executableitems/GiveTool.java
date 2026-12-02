package net.angw.mmcp.modules.executableitems;

import com.ssomar.executableitems.executableitems.ExecutableItem;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** {@code ei_give} (WRITE): an ExecutableItem into an online player's or an agent body's inventory; leftovers are reported, never dropped. */
final class GiveTool {
    private final Ei ei;

    GiveTool(Ei ei) {
        this.ei = ei;
    }

    ToolDef tool() {
        return ToolDef.builder("ei_give")
                .title("ExecutableItems: give an item")
                .description("Gives an ExecutableItem to an online player or an MMCP agent body {id, to, amount?=1}. What does not "
                        + "fit is reported, not dropped. amount is at most give.max-amount in the module's config.yml (default 256).")
                .schema(Schema.object()
                        .req("id", Schema.string("Item id (ei_query list)"))
                        .req("to", Schema.string("Online player name or UUID, or an agent body's name"))
                        .prop("amount", Schema.integer(null).min(1)))
                .effect(Effect.WRITE)
                .handler((a, ctx) -> ToolResult.of(give(a, "to")));
    }

    Map<String, Object> give(Args a, String toArg) throws Exception {
        String id = Checks.existingId(a.nonBlank("id"));
        String to = a.nonBlank(toArg);
        Settings settings = ei.settings();
        int amount = a.intIn("amount", 1, 1, settings.giveMaxAmount());
        return ei.s.sync(() -> {
            ExecutableItem item = Ei.item(id);
            Player p;
            boolean body = false;
            try {
                p = ei.s.onlinePlayer(to);
            } catch (ToolError notOnline) {
                if (notOnline.code() != ErrorCode.NOT_FOUND) throw notOnline;
                p = Bodies.find(to, settings.agentRegistry());
                if (p == null) throw ToolError.notFound("No online player or agent body named '" + to + "'");
                body = true;
            }
            int notFit = 0;
            int left = amount;
            while (left > 0) {
                ItemStack stack = item.buildItem(Math.min(left, 64), body ? Optional.empty() : Optional.of(p));
                int n = stack.getAmount();
                for (ItemStack rest : p.getInventory().addItem(stack).values()) notFit += rest.getAmount();
                left -= Math.min(left, 64);
                if (n <= 0) break;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("to", p.getName());
            m.put("kind", body ? "agent_body" : "player");
            m.put("id", id);
            m.put("given", amount - notFit);
            if (notFit > 0) m.put("did_not_fit", notFit);
            return m;
        });
    }
}
