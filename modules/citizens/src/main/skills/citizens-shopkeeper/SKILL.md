---
name: citizens-shopkeeper
description: Use when asked to make an NPC that sells items to players, buys items from them, or trades (a shop, shopkeeper, merchant or trader NPC).
arguments:
  - name: npc_id
    description: An existing NPC to turn into a shop (leave out to create one)
    required: false
  - name: wares
    description: What to sell or buy, with prices, in plain words
    required: false
---

# Set up a shopkeeper NPC

1. **Find the place.** If no NPC was named, ask where the shop goes, or use the asking player's or the
   agent body's position (`player_get`, `agent_observe`). The chunk must be loaded.
2. **Check money.** Call `npc_shop {action: "get", id}` on any existing shop, or `mmcp_catalog` (the
   citizens module's `status.economy`). Without an economy, price in items or XP levels only.
3. **Create or reuse the NPC.**
   - New: `npc_create {name, location, template: "shopkeeper"}`. A `villager` with a `profession`
     looks like a merchant; a `player` NPC can wear a `skin`.
   - Existing: just add items. The first `set_item` makes right-click open the shop.
4. **Pick the shop type** if it matters: `npc_shop {action: "set", id, type, title}`. Use `trader` only
   when every price is one or two item stacks (villager trade screen). Otherwise keep `default`.
5. **Add each offer** with `npc_shop {action: "set_item", id, slot, display, amount, cost, result?}`:
   - Selling to players: `cost: [{money: N}]` (or items, or `{levels: N}`); leave `result` out so the
     player gets the display item.
   - Buying from players: `cost: [{item, amount}]`, `result: [{money: N}]`, and a `name` such as
     "Sell 32 wheat" so players understand the slot.
   - Use slots 0, 1, 2, ... in order. In a `default` shop, slots 39 to 41 hold page buttons.
6. **Read it back** with `npc_shop {action: "get", id}` and tell the user what each slot sells and for
   how much. Mention the `backup` id: `npc_restore` undoes the change.
7. **Optional:** a sign above it with `npc_edit {action: "holograms", lines: ["<gold>Shop"]}`, and a
   greeting with `npc_edit {action: "text", lines: [...], talk_close: true}`.

Prices: ask if none were given. Never invent an exchange rate the server owner did not ask for. Shops
cannot run commands or grant permissions from MMCP; if that was asked for, explain it needs an admin
in game (`/npc shop edit`).

Reference: `mmcp://docs/citizens/shops`.
