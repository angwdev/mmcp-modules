# Items: appearance and stats

`ei_item` works through a model of the item file, never raw YAML. The fields it understands are listed by
`ei_query action=schema section=fields`:

- **name** and **lore**: text players see (by default a name of up to 256 characters and up to 32 lore lines;
  `items.*` in the module's config.yml). `&` colour codes and MiniMessage colours work. Click and insertion tags
  are refused: they would turn a tooltip or chat line into a button that runs a command. A name may not contain
  `+++` or `<+` either: SCore puts the item's name into command lines (`%item%`, `%name%`), where those separate
  commands.
- **material**: any item material of the server (`DIAMOND_SWORD`, `PLAYER_HEAD`...).
- **glow**, **unbreakable**, **disable_stack** (every copy its own stack), **keep_on_death**.
- **usage**: how many uses the item has; `-1` is unlimited. Activators spend uses (`uses_per_activation`), and the
  item disappears when none are left. Good for consumables and charges.
- **enchantments**: `{"sharpness": 3, "unbreaking": 2}`, levels 1-255 (`items.max-enchantment-level` in the
  module's config.yml), up to 32 of them by default. Replaces the item's enchantments.
- **attributes**: a list of `{attribute, amount, operation?, slot?}`, e.g.
  `{"attribute": "GENERIC_ATTACK_DAMAGE", "amount": 4, "slot": "HAND"}`. Operations: `ADD_NUMBER` (default),
  `ADD_SCALAR`, `MULTIPLY_SCALAR_1`. Slots: `HAND`, `OFF_HAND`, `HEAD`, `CHEST`, `LEGS`, `FEET`, `ANY`.
  New items keep their material's vanilla damage and armour as well.
- **custom_model_data**, **item_model**: resource-pack models.
- **hide**: tooltip parts to hide (`enchantments`, `attributes`, `unbreakable`...).

Everything else in the file (variables, conditions, restrictions, recipes, premium features) is kept as it is and
listed as `other_keys` by `ei_query get`. ExecutableItems' in-game editor (`/ei edit <id>`) can change those.

## Checks before writing

Each change is first loaded by ExecutableItems itself without registering it. If that reports a problem the item did
not already have, the change is refused with the messages in the error's details (`force: true` writes anyway).
Items with a LOOP activator skip this check, because a trial load could start the loop.

## Clone

`clone {from, id}` makes a new item with another item's appearance and stats, without its activators and without
its first-join gift setting. Conditions kept in the file (for example `displayConditions`) are copied, but not the
console commands a condition runs when it fails (keys ending in `Cmds`): the result lists them as `not_cloned`. Add
abilities afterwards with `ei_activator`.

Official pages: [ExecutableItems wiki](https://ssomar-developement.github.io/Wiki/docs/executableitems).
