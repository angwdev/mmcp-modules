# Vault module

Lets an agent check a player's balance or whether they can afford something, format an amount in the server's
currency, and deposit or withdraw money, for online and offline players.

[Vault](https://github.com/MilkBowl/Vault) is a bridge: economy plugins register with it, and other plugins read
and change balances through it without knowing which economy is installed. Install `mmcp-vault.jar` (module id
`vault`) when Vault runs with an economy plugin registered. The module is built against a Vault 2 fork that exposes
one currency and no transaction log. The settings are in `plugins/MMCP-Vault/config.yml`.

## Tools

| Tool | Tier | What it does |
|---|---|---|
| `vault_query` | READ | Balances and the currency |
| `vault_edit` | WRITE | `deposit` or `withdraw {player, amount}` on a player's account (online or offline); returns the new balance |

| `vault_query` action | Arguments | Returns |
|---|---|---|
| `balance` | `player` | Balance, also formatted |
| `has` | `player`, `amount` | Whether the player can afford it |
| `format` | `amount` | The amount formatted in the server's currency |
| `provider` | | The economy plugin's name and currency names |

## Example

```json
{"action": "deposit", "player": "Steve", "amount": 250}
```

## Settings

| Key | Default | Range | Meaning |
|---|---|---|---|
| `limits.max-amount` | 1000000000000 | 0.01 to 1000000000000000 | Largest amount one deposit or withdrawal may move |

## Notes

A withdrawal fails if the player can't afford it.

The Vault fork the module targets has one currency and no transaction history, so there is no multi-currency
support and no payment log. `mmcp_catalog` reports this gap.

In an in-game `/agent` task below ADMIN, `vault_edit` only acts on the asking player's own balance.
