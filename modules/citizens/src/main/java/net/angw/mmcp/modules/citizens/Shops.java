package net.angw.mmcp.modules.citizens;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.angw.mmcp.api.Untrusted;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.trait.ShopTrait;
import net.citizensnpcs.trait.shop.CommandAction;
import net.citizensnpcs.trait.shop.ConditionAction;
import net.citizensnpcs.trait.shop.ExperienceAction;
import net.citizensnpcs.trait.shop.ItemAction;
import net.citizensnpcs.trait.shop.MoneyAction;
import net.citizensnpcs.trait.shop.NPCShopAction;
import net.citizensnpcs.trait.shop.OpenShopAction;
import net.citizensnpcs.trait.shop.PermissionAction;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;

/**
 * {@code npc_shop}: an NPC's own shop through Citizens' ShopTrait. Prices are items, Vault money or XP levels only.
 * Command, permission, condition and open-shop actions cannot be created here (they run code or grant rights); ones
 * that already exist are shown and kept, and while a shop has any, npc_shop will not change its view permission or
 * make right-click open it (it may still turn right-click off).
 */
final class Shops {
    static final List<String> ACTIONS = List.of("get", "set", "set_item", "remove_item", "remove_page", "clear");
    static final List<String> TYPES = List.of("default", "chest_1x9", "chest_2x9", "chest_3x9", "chest_4x9", "trader");

    private final Npcs npcs;

    Shops(Npcs npcs) {
        this.npcs = npcs;
    }

    ToolDef tool() {
        Schema.ObjectSchema price = Schema.object()
                .prop("item", Schema.string("Item, e.g. minecraft:bread or minecraft:diamond_sword[enchantments={sharpness:2}]").maxLength(512))
                .prop("amount", Schema.integer("Item count (default 1, at most " + Checks.PriceLimits.DEFAULTS.maxItemAmount() + " by default)"))
                .prop("money", Schema.number("Vault money (needs an economy plugin)"))
                .prop("levels", Schema.integer("XP levels"));
        return ToolDef.builder("npc_shop")
                .title("Citizens: NPC shop")
                .description("""
                        An NPC's own shop (Citizens ShopTrait), opened by right-clicking the NPC. Prices: items, Vault money \
                        or XP levels; each cost/result entry has exactly one of item (+amount), money, levels.
                        Actions:
                        - get {id}: type, title, permission, pages and items with cost and result.
                        - set {id, type?, title?, view_permission?, open_on_right_click?}: type default (5 rows), \
                        chest_1x9..chest_4x9, or trader (villager trade screen: item costs only, at most two).
                        - set_item {id, slot, display, page?=0, amount?, name?, lore?, cost[], result?, \
                        limit_per_player?, limit_total?}: display is the item shown; result defaults to the display item \
                        x amount. To SELL bread for 5 money: display minecraft:bread, amount 16, cost [{money: 5}]. To BUY \
                        wheat from players: display minecraft:wheat, cost [{item: minecraft:wheat, amount: 32}], result \
                        [{money: 10}].
                        - remove_item {id, page, slot}; remove_page {id, page}; clear {id} (all pages).
                        Every change is backed up first (npc_restore undoes it) and saved at once. Command and permission \
                        rewards cannot be made here. Limits (pages, price entries, amounts, text lengths) are set in the \
                        module's config.yml; the error names the current one.""")
                .schema(Schema.object()
                        .req("action", Schema.enumOf("Action", ACTIONS))
                        .req("id", Schema.integer("NPC id"))
                        .prop("type", Schema.enumOf("Shop type", TYPES))
                        .prop("title", Schema.string("Inventory title"))
                        .prop("view_permission", Schema.string("Permission needed to open the shop; empty string removes it").maxLength(128))
                        .prop("open_on_right_click", Schema.bool("Open this shop when a player right-clicks the NPC (the first set_item turns it on)"))
                        .prop("page", Schema.integer("Page, from 0 (10 pages by default)").min(0))
                        .prop("slot", Schema.integer("Slot in the page, from 0 (row by row)").range(0, 44))
                        .prop("display", Schema.string("Item shown in the slot").maxLength(512))
                        .prop("amount", Schema.integer("Display stack size, and the result count when result is omitted").range(1, 64))
                        .prop("name", Schema.string("Display name for the shown item"))
                        .prop("lore", Schema.array(Schema.string(null), "Lore lines for the shown item"))
                        .prop("cost", Schema.array(price.asSchema(), "What the player pays"))
                        .prop("result", Schema.array(price.asSchema(), "What the player gets"))
                        .prop("limit_per_player", Schema.integer("Times each player may buy it (0 = no limit)").min(0))
                        .prop("limit_total", Schema.integer("Times it can be bought in total (0 = no limit)").min(0)))
                .effect(Effect.WRITE)
                .handler(this::handle);
    }

    private ToolResult handle(Args a, CallContext ctx) throws Exception {
        String action = a.action("action", ACTIONS);
        int id = a.integer("id");
        if (action.equals("get")) {
            return ToolResult.of(npcs.s.sync(() -> {
                NPC n = Npcs.npc(id);
                ShopTrait t = n.getTraitNullable(ShopTrait.class);
                if (t == null) throw ToolError.notFound("NPC " + id + " has no shop", "npc_shop action=set or set_item creates one");
                return full(t, n);
            }));
        }
        // Validate everything that needs no server state before the backup.
        Settings cfg = npcs.cfg;
        Checks.PriceLimits limits = cfg.priceLimits();
        List<Checks.Price> cost = Checks.prices("cost", a.objectList("cost"), limits);
        List<Checks.Price> result = Checks.prices("result", a.objectList("result"), limits);
        int maxPages = cfg.shopMaxPages();
        if (action.equals("set_item")) {
            if (cost.isEmpty()) throw ToolError.invalid("set_item needs a cost (what the player pays)");
            if (a.has("name")) Checks.shownText("name", a.string("name"), cfg.shopItemNameMaxLength());
            Checks.shownLines("lore", a.stringList("lore"), cfg.shopMaxLoreLines(), cfg.shopLoreLineMaxLength());
            needsMoney(cost, result);
            a.intIn("page", 0, 0, maxPages - 1);
            int maxBuys = cfg.shopMaxPurchaseLimit();
            a.intIn("limit_per_player", 0, 0, maxBuys);
            a.intIn("limit_total", 0, 0, maxBuys);
        }
        if (a.has("title")) Checks.shownText("title", a.string("title"), cfg.shopTitleMaxLength());
        Npcs.Changed<Map<String, Object>> done = npcs.change("npc_shop " + action + " " + id, () -> {
            NPC n = Npcs.npc(id);
            ShopTrait t = n.getOrAddTrait(ShopTrait.class);
            ShopTrait.NPCShop shop = t.getDefaultShop();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", action);
            switch (action) {
                case "set" -> set(a, n, t, shop, m);
                case "set_item" -> setItem(a, n, t, shop, cost, result, m);
                case "remove_item" -> {
                    int page = a.integer("page");
                    if (page >= shop.getPages().size() || shop.getPages().get(page).getItem(a.integer("slot")) == null) {
                        throw ToolError.notFound("No item in page " + page + " slot " + a.integer("slot"));
                    }
                    shop.getPages().get(page).removeItem(a.integer("slot"));
                }
                case "remove_page" -> {
                    int page = a.integer("page");
                    if (page >= shop.getPages().size()) throw ToolError.notFound("The shop has " + shop.getPages().size() + " page(s)");
                    shop.removePage(page);
                }
                case "clear" -> {
                    while (!shop.getPages().isEmpty()) shop.removePage(0);
                }
                default -> throw new IllegalStateException(action);
            }
            m.put("shop", full(t, n));
            return m;
        });
        Map<String, Object> out = done.value();
        out.put("backup", done.backup());
        return ToolResult.of(out);
    }

    /** Every check runs before the first change, so a refusal leaves the shop as it was. */
    private void set(Args a, NPC n, ShopTrait t, ShopTrait.NPCShop shop, Map<String, Object> m) {
        boolean guarded = hasUnvetted(shop);
        ShopTrait.ShopType type = a.has("type") ? type(a.string("type")) : null;
        boolean open = a.has("open_on_right_click") ? a.bool("open_on_right_click", true) : opensOnRightClick(t, n);
        boolean openChanges = open != opensOnRightClick(t, n);
        if (guarded && a.has("view_permission")) throw guardedError("change who can open it");
        if (guarded && openChanges && open) throw guardedError("make right-click open it");
        if (type != null) fits(shop, type, -1, -1);
        if (type != null) shop.setShopType(type);
        if (a.has("title")) shop.setTitle(a.string("title"));
        if (a.has("view_permission")) shop.setPermission(a.string("view_permission").trim());
        if (openChanges) setOpenOnRightClick(t, n, open);
    }

    /** Every check runs before the first change, so a refusal leaves the shop as it was. */
    private void setItem(Args a, NPC n, ShopTrait t, ShopTrait.NPCShop shop, List<Checks.Price> cost, List<Checks.Price> result,
                         Map<String, Object> m) {
        ShopTrait.ShopType type = a.has("type") ? type(a.string("type")) : shop.getShopType();
        String typeName = typeName(type);
        int page = a.optInt("page", 0);
        int slot = a.integer("slot");
        Checks.shopSlot(typeName, slot);
        if (typeName.equals("trader")) Checks.traderCost(cost);
        if (page > shop.getPages().size()) throw ToolError.invalid("page " + page + " would leave a gap; the shop has " + shop.getPages().size() + " page(s)");
        boolean opens = opensOnRightClick(t, n);
        boolean wantOpen;
        if (a.has("open_on_right_click")) {
            wantOpen = a.bool("open_on_right_click", true);
            if (wantOpen && !opens && hasUnvetted(shop)) throw guardedError("make right-click open it");
        } else {
            wantOpen = opens || isEmpty(shop); // the first item of a new shop also makes it open on right-click
        }
        int amount = a.optInt("amount", 1);
        ItemStack display = npcs.s.parseItem(a.nonBlank("display"), amount);
        if (a.has("name") || a.has("lore")) {
            ItemMeta meta = display.getItemMeta();
            if (a.has("name")) meta.displayName(Component.text(a.string("name")));
            if (a.has("lore")) {
                List<Component> lore = new ArrayList<>();
                for (String l : a.stringList("lore")) lore.add(Component.text(l));
                meta.lore(lore);
            }
            display.setItemMeta(meta);
        }
        ShopTrait.NPCShopItem item = new ShopTrait.NPCShopItem();
        item.setDisplayItem(display);
        for (Checks.Price c : cost) item.getCost().add(action(c));
        if (result.isEmpty()) {
            item.getResult().add(new ItemAction(display.clone()));
        } else {
            for (Checks.Price r : result) item.getResult().add(action(r));
        }
        if (a.has("limit_per_player")) Npcs.setField(item, "timesPurchasable", a.integer("limit_per_player"));
        if (a.has("limit_total")) Npcs.setField(item, "globalTimesPurchasable", a.integer("limit_total"));
        fits(shop, type, page, slot);

        // Checks done: change the shop.
        shop.setShopType(type);
        ShopTrait.NPCShopPage p = shop.getOrCreatePage(page);
        ShopTrait.NPCShopItem old = p.getItem(slot);
        if (old != null) {
            List<String> dropped = new ArrayList<>();
            for (NPCShopAction act : old.getCost()) if (unvetted(act)) dropped.add(kind(act));
            for (NPCShopAction act : old.getResult()) if (unvetted(act)) dropped.add(kind(act));
            if (!dropped.isEmpty()) m.put("replaced_actions", dropped);
        }
        p.setItem(slot, item);
        if (wantOpen != opens) setOpenOnRightClick(t, n, wantOpen);
    }

    /**
     * Refuses a change of shop type that the items already in the shop do not fit: a slot outside the new size or on its
     * page buttons, or, for a trader, a cost that is not one or two item entries (the rules set_item applies to a new
     * item). The item at {@code page}/{@code slot} is about to be replaced and is not looked at (-1: none).
     */
    private static void fits(ShopTrait.NPCShop shop, ShopTrait.ShopType type, int page, int slot) {
        if (type == shop.getShopType()) return;
        String typeName = typeName(type);
        int size = Checks.shopSize(typeName);
        List<Integer> reserved = typeName.equals("trader") ? List.of() : Checks.reservedSlots(typeName);
        List<String> bad = new ArrayList<>();
        for (int i = 0; i < shop.getPages().size(); i++) {
            @SuppressWarnings("unchecked")
            Map<Integer, ShopTrait.NPCShopItem> items = (Map<Integer, ShopTrait.NPCShopItem>) Npcs.getField(shop.getPages().get(i), "items");
            for (Map.Entry<Integer, ShopTrait.NPCShopItem> e : new TreeMap<>(items).entrySet()) {
                int at = e.getKey();
                if (i == page && at == slot) continue;
                String where = "page " + i + " slot " + at;
                if (at < 0 || at >= size) bad.add(where + " (a " + typeName + " shop has slots 0 to " + (size - 1) + ")");
                else if (reserved.contains(at)) bad.add(where + " (holds the page buttons in a " + typeName + " shop)");
                else if (typeName.equals("trader") && !traderCost(e.getValue().getCost())) {
                    bad.add(where + " (a trader takes one or two item costs, no money or XP)");
                }
            }
        }
        if (bad.isEmpty()) return;
        int more = bad.size() - 10;
        throw new ToolError(ErrorCode.INVALID_ARGUMENT, "Shop type " + typeName + " does not fit " + bad.size() + " item(s) already in the shop: "
                + String.join("; ", more > 0 ? bad.subList(0, 10) : bad) + (more > 0 ? "; and " + more + " more" : ""),
                "Move or remove them first (npc_shop remove_item), or keep the shop's type");
    }

    private static boolean traderCost(List<NPCShopAction> cost) {
        if (cost.isEmpty() || cost.size() > 2) return false;
        for (NPCShopAction act : cost) if (!(act instanceof ItemAction)) return false;
        return true;
    }

    private static boolean isEmpty(ShopTrait.NPCShop shop) {
        for (ShopTrait.NPCShopPage p : shop.getPages()) if (!p.getItems().isEmpty()) return false;
        return true;
    }

    private NPCShopAction action(Checks.Price p) {
        return switch (p) {
            case Checks.ItemPrice ip -> {
                ItemStack proto = npcs.s.parseItem(ip.item(), 1);
                int max = Math.max(1, proto.getMaxStackSize());
                List<ItemStack> stacks = new ArrayList<>();
                for (int left = ip.amount(); left > 0; left -= max) {
                    ItemStack st = proto.clone();
                    st.setAmount(Math.min(max, left));
                    stacks.add(st);
                }
                yield new ItemAction(stacks);
            }
            case Checks.MoneyPrice mp -> new MoneyAction(mp.amount());
            case Checks.LevelsPrice lp -> new ExperienceAction(lp.levels());
        };
    }

    private static void needsMoney(List<Checks.Price> cost, List<Checks.Price> result) {
        boolean money = false;
        for (Checks.Price p : cost) money |= p instanceof Checks.MoneyPrice;
        for (Checks.Price p : result) money |= p instanceof Checks.MoneyPrice;
        if (money && !hasEconomy()) {
            throw new ToolError(ErrorCode.INVALID_ARGUMENT, "Money prices need Vault and an economy plugin, and none is registered",
                    "Use item or levels prices, or install an economy (EssentialsX, CMI) with Vault");
        }
    }

    /** True when some plugin registered a Vault economy (looked up by name: Vault is optional at compile time). */
    static boolean hasEconomy() {
        for (Class<?> c : Bukkit.getServicesManager().getKnownServices()) {
            if (c.getName().equals("net.milkbowl.vault.economy.Economy")) {
                RegisteredServiceProvider<?> r = Bukkit.getServicesManager().getRegistration(c);
                return r != null && r.getProvider() != null;
            }
        }
        return false;
    }

    static ShopTrait.ShopType type(String s) {
        if (!TYPES.contains(s)) throw ToolError.invalid("type must be one of " + TYPES);
        return ShopTrait.ShopType.valueOf(s.toUpperCase(Locale.ROOT));
    }

    static String typeName(ShopTrait.ShopType t) {
        return t.name().toLowerCase(Locale.ROOT);
    }

    /** Citizens opens the shop named in the private {@code rightClickShop}; the NPC's own shop is named by its UUID. */
    static boolean opensOnRightClick(ShopTrait t, NPC n) {
        Object v = Npcs.getField(t, "rightClickShop");
        return v != null && !String.valueOf(v).isEmpty();
    }

    static void setOpenOnRightClick(ShopTrait t, NPC n, boolean open) {
        Npcs.setField(t, "rightClickShop", open ? t.getDefaultShop().getName() : null);
    }

    static boolean unvetted(NPCShopAction a) {
        return a instanceof CommandAction || a instanceof PermissionAction || a instanceof ConditionAction || a instanceof OpenShopAction
                || !(a instanceof ItemAction || a instanceof MoneyAction || a instanceof ExperienceAction);
    }

    static boolean hasUnvetted(ShopTrait.NPCShop shop) {
        for (ShopTrait.NPCShopPage p : shop.getPages()) {
            for (ShopTrait.NPCShopItem it : p.getItems()) {
                for (NPCShopAction a : it.getCost()) if (unvetted(a)) return true;
                for (NPCShopAction a : it.getResult()) if (unvetted(a)) return true;
            }
        }
        return false;
    }

    private static ToolError guardedError(String what) {
        return new ToolError(ErrorCode.FORBIDDEN, "This shop has command, permission or condition actions, so npc_shop may not " + what,
                "Those actions run code or grant rights; change them in game with /npc shop edit, or remove the items that hold them first");
    }

    static String kind(NPCShopAction a) {
        if (a instanceof ItemAction) return "item";
        if (a instanceof MoneyAction) return "money";
        if (a instanceof ExperienceAction) return "levels";
        if (a instanceof CommandAction) return "command";
        if (a instanceof PermissionAction) return "permission";
        if (a instanceof ConditionAction) return "condition";
        if (a instanceof OpenShopAction) return "open_shop";
        return a.getClass().getSimpleName();
    }

    private Map<String, Object> describeAction(NPCShopAction a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind(a));
        switch (a) {
            case ItemAction ia -> {
                List<Object> items = new ArrayList<>();
                for (ItemStack st : ia.items) items.add(npcs.s.describeItem(st));
                m.put("items", items);
            }
            case MoneyAction ma -> m.put("money", ma.money);
            case ExperienceAction ea -> m.put("levels", ea.exp);
            default -> m.put("description", Untrusted.wrap("shop_action", safeDescribe(a)));
        }
        return m;
    }

    private static String safeDescribe(NPCShopAction a) {
        try {
            return a.describe();
        } catch (RuntimeException e) {
            return a.getClass().getSimpleName();
        }
    }

    /** Short form for npc_query get. */
    static Map<String, Object> summary(ShopTrait t, NPC n) {
        ShopTrait.NPCShop shop = t.getDefaultShop();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", typeName(shop.getShopType()));
        if (!shop.getTitle().isEmpty()) m.put("title", Untrusted.wrap("shop_title", shop.getTitle()));
        if (shop.getRequiredPermission() != null) m.put("view_permission", shop.getRequiredPermission());
        m.put("open_on_right_click", opensOnRightClick(t, n));
        int items = 0;
        for (ShopTrait.NPCShopPage p : shop.getPages()) items += p.getItems().size();
        m.put("pages", shop.getPages().size());
        m.put("items", items);
        if (hasUnvetted(shop)) m.put("has_command_or_permission_actions", true);
        return m;
    }

    private Map<String, Object> full(ShopTrait t, NPC n) {
        ShopTrait.NPCShop shop = t.getDefaultShop();
        Map<String, Object> m = summary(t, n);
        m.put("economy", hasEconomy());
        List<Object> pages = new ArrayList<>();
        for (int i = 0; i < shop.getPages().size(); i++) {
            ShopTrait.NPCShopPage p = shop.getPages().get(i);
            @SuppressWarnings("unchecked")
            Map<Integer, ShopTrait.NPCShopItem> items = (Map<Integer, ShopTrait.NPCShopItem>) Npcs.getField(p, "items");
            List<Object> slots = new ArrayList<>();
            for (Map.Entry<Integer, ShopTrait.NPCShopItem> e : new TreeMap<>(items).entrySet()) {
                ShopTrait.NPCShopItem it = e.getValue();
                Map<String, Object> im = new LinkedHashMap<>();
                im.put("slot", e.getKey());
                ItemStack d = (ItemStack) Npcs.getField(it, "display");
                if (d != null) im.put("display", npcs.s.describeItem(d));
                List<Object> c = new ArrayList<>();
                for (NPCShopAction act : it.getCost()) c.add(describeAction(act));
                List<Object> r = new ArrayList<>();
                for (NPCShopAction act : it.getResult()) r.add(describeAction(act));
                im.put("cost", c);
                im.put("result", r);
                int perPlayer = (Integer) Npcs.getField(it, "timesPurchasable");
                int total = (Integer) Npcs.getField(it, "globalTimesPurchasable");
                if (perPlayer > 0) im.put("limit_per_player", perPlayer);
                if (total > 0) {
                    im.put("limit_total", total);
                    im.put("bought_total", Npcs.getField(it, "npurchases"));
                }
                slots.add(im);
            }
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("page", i);
            pm.put("items", slots);
            pages.add(pm);
        }
        m.put("pages", pages);
        return m;
    }
}
