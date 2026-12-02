# Shops

Official page: <https://wiki.citizensnpcs.co/Shops>.

Every Citizens NPC can have its own shop. A player right-clicks the NPC, a chest-like screen opens, and
clicking an item there makes the trade: Citizens takes the cost from the player and gives the result.
If the player cannot pay, nothing happens.

## Shop settings (`npc_shop set`)

- `type`:
  - `default`: 5 rows. The bottom row's middle slots hold page buttons.
  - `chest_1x9` to `chest_4x9`: 1 to 4 rows.
  - `trader`: the villager trade screen. It shows only items paid for with items, at most two stacks.
  - A change of type is refused while items already in the shop do not fit the new one (a slot beyond
    the smaller screen or on its page buttons; for `trader`, a cost in money or XP). Move or remove those
    items first.
- `title`: the screen's title. Colour tags work.
- `view_permission`: only players with this permission can open it. An empty string removes it.
- `open_on_right_click`: whether right-clicking the NPC opens the shop. The first `set_item` turns it on.

## Items (`npc_shop set_item`)

Each slot holds one offer:

- `display`: the item shown in the slot, in Minecraft item syntax. `amount` sets the stack size shown.
  `name` and `lore` replace its name and description.
- `cost`: what the player pays.
- `result`: what the player gets. Leave it out and the player gets the display item, `amount` of it.
- `limit_per_player` and `limit_total`: how often the offer can be bought (0 means no limit).

`cost` and `result` are lists. Each entry is one of:

| Entry | Meaning |
|---|---|
| `{item, amount}` | Items. The player must hold that many matching items to pay. |
| `{money}` | Vault money. Needs Vault and an economy plugin; `npc_shop get` shows `economy: true` when one is there. |
| `{levels}` | XP levels (not points). |

Examples:

- Sell 16 bread for 5 coins: `display: "minecraft:bread", amount: 16, cost: [{money: 5}]`.
- Buy wheat from players: `display: "minecraft:wheat", name: "Sell 32 wheat", cost: [{item: "minecraft:wheat", amount: 32}], result: [{money: 10}]`.
- Trade emeralds for a sword (trader): `display: "minecraft:iron_sword", cost: [{item: "minecraft:emerald", amount: 5}]`.

Slots count from 0, left to right and then row by row. Pages count from 0; add page 1 once page 0 is full.

## What MMCP will not do here

Citizens shops can also run commands, grant permissions, check conditions or open other shops. Those
actions run code or hand out rights, so `npc_shop` cannot create them. Existing ones show up in
`npc_shop get` and are kept. While a shop holds any of them, `npc_shop` will not change its view
permission or make right-click open it (turning right-click off is allowed). Change such shops in game
with `/npc shop edit`, or overwrite or remove the items that hold those actions.

## Shop money

By default a Citizens shop has unlimited stock and money: it never runs out of items to give or money
to pay. Citizens keeps the shops in `plugins/Citizens/shops.yml`.

When a purchase happens, MMCP puts a `citizens.shop_purchase` event on its event bus (`events_poll`).
