# The agent body and pets

## What the body knows

`agent_observe` lists nearby entities. A MyPet pet carries
`pet: {owner, owner_uuid, pet_uuid, name, type, level, sitting}`, and so does the entity in an
`agent_use` result. The body can follow a pet with `agent_follow {entity: <entity uuid>}` (from
`mypet_query`), and it teleports to catch up if the pet is called far away. Pets follow their owner,
not the body.

## Rules

- **An `/agent` task acts only on the asking player's own pets.** `mypet_command`, `mypet_edit`,
  `mypet_remove` and `mypet_restore` refuse another player's pet with FORBIDDEN, whatever the model
  was asked. MCP clients and tasks whose roles reach ADMIN are not limited.
- **`mypet_edit` from an `/agent` task allows only `rename`** by default (`agent-tasks.edit-actions` in
  `plugins/MMCP-MyPet/config.yml`). XP, levels, healing, feeding and skilltree changes are operator
  actions; a player cannot get them by asking the agent unless the server owner adds them to that list.
- **The body does not hit pets.** `agent_attack` on a pet is refused unless the task came from the
  pet's owner, or the caller is ADMIN. `agent_use` on another player's pet is refused for `/agent`
  tasks.
- **`entity_modify` (health, teleport, AI, name) and `entity_remove` leave pets alone below ADMIN**:
  MyPet owns the entity. Use the `mypet_*` tools.
- **A body never owns a pet.** MyPet would accept an NPC as an owner, so the tools refuse NPC players.

## Enabling the tools for /agent

The default `llm.tools` list does not include them. To let players ask the agent about their pets,
add to `llm.tools` in MMCP's `config.yml`:

```yaml
llm:
  tools: [..., mypet_query, mypet_command]
  skills: [..., mypet-care, mypet-walk, mypet-troubleshooting]
```

Add `mypet_edit` only if players should be able to rename through the agent (the other edits are
refused for them unless `agent-tasks.edit-actions` lists them). Then `/mmcp reload`.
