package net.angw.mmcp.modules.vault;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

/**
 * Economy through Vault's legacy Economy service (the installed "Vault 2.0" fork ships only that
 * interface — no per-currency SimpleEconomy or transaction log, verified in the jar). Always by
 * OfflinePlayer, on the main thread.
 */
public final class VaultModule implements Addon {
    private AddonServices s;

    @Override
    public String id() {
        return "vault";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("Vault");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        economy();
    }

    private static Economy economy() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        if (rsp == null || rsp.getProvider() == null) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "No Vault economy provider is registered.");
        return rsp.getProvider();
    }

    @Override
    public Map<String, Object> status() {
        try {
            Economy e = economy();
            return Map.of("provider", e.getName(), "enabled", e.isEnabled(), "transaction_log", "not available in the installed Vault");
        } catch (ToolError e) {
            return Map.of("provider", "none");
        }
    }

    @Override
    public List<ToolDef> tools() {
        return List.of(
                ToolDef.builder("vault_query")
                        .title("Economy: query")
                        .description("""
                                Player money: balances, top balances and the currency (Vault economy). Actions: balance {player} (formatted too), has {player, amount}, \
                                format {amount}, provider (economy plugin name, currency names). The installed Vault \
                                fork exposes one currency and no transaction history.""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("What to read", "balance", "has", "format", "provider"))
                                .prop("player", Schema.string("Player name or UUID"))
                                .prop("amount", Schema.number(null).min(0)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("vault_edit")
                        .title("Economy: deposit / withdraw")
                        .description("Deposits money to or withdraws money from a player's account (online or offline). Withdraw fails if they cannot afford it. Returns the new balance.")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Change", "deposit", "withdraw"))
                                .req("player", Schema.string("Player name or UUID"))
                                .req("amount", Schema.number("Positive amount (the server sets the largest allowed; 1e12 by default)").min(0.01)))
                        .effect(Effect.WRITE)
                        .handler(this::edit));
    }

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("balance", "has", "format", "provider"));
        return ToolResult.of(s.sync(() -> {
            Economy e = economy();
            Map<String, Object> m = new LinkedHashMap<>();
            switch (action) {
                case "provider" -> {
                    m.put("provider", e.getName());
                    m.put("currency", e.currencyNameSingular() + " / " + e.currencyNamePlural());
                    m.put("fractional_digits", e.fractionalDigits());
                }
                case "format" -> m.put("formatted", e.format(a.number("amount")));
                case "balance" -> {
                    OfflinePlayer p = s.player(a.string("player"));
                    double bal = e.getBalance(p);
                    m.put("player", p.getName());
                    m.put("balance", bal);
                    m.put("formatted", e.format(bal));
                    m.put("has_account", e.hasAccount(p));
                }
                case "has" -> {
                    OfflinePlayer p = s.player(a.string("player"));
                    m.put("player", p.getName());
                    m.put("has", e.has(p, a.number("amount")));
                }
                default -> throw new IllegalStateException();
            }
            return m;
        }));
    }

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", List.of("deposit", "withdraw"));
        double amount = a.number("amount");
        double max = s.config().getDouble("limits.max-amount", 1e12, 0.01, 1e15);
        if (!(amount > 0) || amount > max) throw ToolError.invalid("amount must be > 0 and ≤ " + max);
        return ToolResult.of(s.sync(() -> {
            Economy e = economy();
            OfflinePlayer p = s.player(a.string("player"));
            ctx.requireOwner(p.getUniqueId(), "balance");
            if (!e.hasAccount(p)) e.createPlayerAccount(p);
            EconomyResponse r = action.equals("deposit") ? e.depositPlayer(p, amount) : e.withdrawPlayer(p, amount);
            if (!r.transactionSuccess()) {
                throw new ToolError(ErrorCode.FORBIDDEN, "Economy refused the " + action + ": " + r.errorMessage,
                        action.equals("withdraw") ? "Check the balance with vault_query." : null);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("player", p.getName());
            m.put("action", action);
            m.put("amount", amount);
            m.put("balance", r.balance);
            m.put("formatted", e.format(r.balance));
            return m;
        }));
    }
}
