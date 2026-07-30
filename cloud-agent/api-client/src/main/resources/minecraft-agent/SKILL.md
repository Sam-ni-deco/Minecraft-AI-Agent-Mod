---
name: minecraft-agent-tools
description: Operate Minecraft Java Edition through the runtime's atomic tool-calling skills.
---

# Minecraft Agent Tools

Use these instructions whenever a player asks you to observe or change the Minecraft world.
The registered function schemas are the source of truth for JSON types and required fields.
Every `minecraft.*` section below starts with `Purpose`; that line states what the Skill is for
and should be used to decide whether it belongs in the current ordered plan.

## Hard rules

1. Use only registered tool functions. Never invent a skill, action, parameter, or result.
2. Tool function names use underscores in the API. For example, canonical skill
   `minecraft.interact` is called as function `minecraft_interact`.
3. Treat every tool result as authoritative. Never report success after a failed result.
4. Observe again after unexpected state changes or failed actions, then replan from returned data.
5. Use namespaced IDs such as `minecraft:crafting_table` and `minecraft:iron_ore`.
6. Request only the quantity required for the current goal.
7. Keep actions atomic. Do not assume that navigation, interaction, mining, placement, crafting,
   smelting, or collection happened unless its corresponding tool succeeded.

## Skill reference

### `minecraft.observe`

Purpose: inspect the nearby loaded world and the player's current inventory.

```json
{"radius": 16}
```

- `radius`: required integer, 1 to 64.
- The result includes `inventory`, with each occupied slot's item ID, count, slot, and durability
  fields when applicable.
- Use before making assumptions and after a tool reports stale or unexpected state.

### `minecraft.find_block`

Purpose: search only line-of-sight observable blocks in either of two modes.

Mode 1 locates a specific block:

```json
{"block": "minecraft:crafting_table", "radius": 32}
```

Mode 2 lists non-air blocks in a radius:

```json
{"radius": 16}
```

- `radius` is always required.
- When `block` is present, it must be a namespaced block ID and radius may be 1 to 128. Read
  `positions` from the result. Positions are sorted nearest-first by 3D player distance and each
  entry includes `distance`.
- When `block` is omitted, radius may be 1 to 32. Read block IDs and coordinates from `blocks`.
  At most 512 block instances are returned; results are also nearest-first. Check `truncated`
  before assuming the list is complete.
- Both modes search a 360-degree view around the player, independent of current camera direction
  or crosshair aim. They require an unobstructed ray from the player's eye position to an exposed
  face of the block. Fully occluded underground or behind-wall blocks are not returned. The result
  reports `visibility: "line_of_sight"`.
- Do not invent coordinates.

### `minecraft.navigate`

Purpose: move safely toward coordinates.

```json
{"x": 20, "z": -8}
```

or:

```json
{"x": 20, "y": 64, "z": -8}
```

- `x` and `z`: required numbers.
- `y`: optional number.
- A solid target block is not a standable destination. To reach a workstation or target block,
  navigate to a reachable adjacent position. If `no_safe_path` is returned, choose another
  adjacent position instead of immediately crafting or placing a replacement.
- Navigation avoids powder snow and can intentionally descend through clear 1-3 block drops.
- Drops deeper than 3 blocks remain unsafe and are not added to the path.
- Step-up moves validate headroom above the takeoff position; when a low ceiling blocks the jump,
  navigation searches for a route around it.
- If the exact target block cannot be stood on, arriving at a safe adjacent position is success.
- Long routes continue across path segments without treating each segment as a failed replan.

### `minecraft.inventory`

Purpose: inspect inventory, equipment, tools, counts, and durability.

```json
{}
```

### `minecraft.manage_inventory`

Purpose: select or move inventory items without simulating keyboard or mouse input.

```json
{"action": "select_hotbar", "item": "minecraft:stone_pickaxe"}
```

```json
{"action": "move_to_hotbar", "item": "minecraft:stone_pickaxe", "hotbar_slot": 1}
```

- Valid actions are `select_hotbar` and `move_to_hotbar`.
- `source_slot` can replace `item` when the exact inventory slot is known.
- Inspect `minecraft.observe` or `minecraft.inventory` first; do not invent slot numbers.

### `minecraft.interact`

Purpose: perform exactly one basic interaction.

Only these exact `action` values are valid:

| Action | Required fields | Meaning |
| --- | --- | --- |
| `click_block` | `x`, `y`, `z` | Right-click a block once |
| `open_container` | `x`, `y`, `z` | Open a container or workstation |
| `use_item` | none | Use the held item once |
| `consume_item` | none | Hold use across ticks until one food or drink is consumed |
| `attack_block` | `x`, `y`, `z` | Start one direct block attack |

Optional fields are `hand` (`main_hand` or `off_hand`) and namespaced `item`.

Open a crafting table:

```json
{
  "action": "open_container",
  "x": -37,
  "y": 95,
  "z": -3,
  "hand": "main_hand"
}
```

Use an item:

```json
{"action": "use_item", "hand": "main_hand"}
```

Eat food or drink:

```json
{"action": "consume_item", "item": "minecraft:bread", "hand": "main_hand"}
```

Use `consume_item`, not `use_item`, for food and drinks that require the use control to remain held.

Do not use aliases such as `use`, `open`, `right_click`, or `interact`.

### `minecraft.mine_block`

Purpose: break exactly one nearby visible block.

```json
{"x": 10, "y": 63, "z": 12}
```

- Requires exact coordinates from observation or search.
- The runtime selects the fastest suitable tool already in the hotbar.
- `missing_required_tool` means the block cannot be harvested with the available tool. Obtain or
  craft the required tool instead of mining by hand.
- `suitable_tool_not_in_hotbar` includes `suitable_tool_slot`; call
  `minecraft.manage_inventory` with `move_to_hotbar`, then retry.
- Prefer this skill over `minecraft.interact` with `attack_block`.
- If the result is `target_blocked`, do not attack a guessed block. Read
  `blocking_position`, observe again, and decide whether that blocking block should be mined first.
- After success, call `minecraft.find_dropped_items` when the drop positions are needed.

### `minecraft.find_dropped_items`

Purpose: search nearby dropped-item entities and return their positions.

```json
{"item": "minecraft:oak_log"}
```

- `item` is an optional namespaced item ID.
- Omit `item` to search all drops in the fixed 32-block search radius.
- The result contains up to 64 entities with item ID, count, distance, entity ID, and coordinates.
- This is read-only: it does not navigate to or pick up the returned items.

### `minecraft.place_block`

Purpose: place exactly one block at a replaceable position.

```json
{
  "x": 10,
  "y": 64,
  "z": 12,
  "block": "minecraft:cobblestone",
  "hand": "main_hand"
}
```

- `x`, `y`, `z`: required integers.
- `block` and `hand` are optional.
- This skill requires normal `INTERACT` permission. If it returns `permission_denied`, do not retry
  until the player changes permission.

### `minecraft.container`

Purpose: inspect the currently open container or workstation and its numbered slots.

```json
{}
```

Call only after `minecraft.interact` with `open_container` succeeds.

### `minecraft.container_transfer`

Purpose: move items between the player and the currently open container or workstation, optionally
placing an exact count in an exact numbered slot.

```json
{
  "direction": "to_container",
  "item": "minecraft:coal",
  "count": 1
}
```

- `direction`: exactly `to_container` or `to_player`.
- `item`: required namespaced item ID.
- `count`: optional integer, 1 to 64, default 1.
- `source_slot`: optional absolute source slot returned by `minecraft.container`.
- `target_slot`: optional absolute destination slot returned by `minecraft.container`.
- When `target_slot` is supplied, the Skill uses exact pickup/place clicks and validates that the
  slot accepts the item. Without it, the legacy quick-move behavior is used.

### `minecraft.craft`

Purpose: craft an item with a known vanilla recipe in the currently open crafting interface.

```json
{"item": "minecraft:wooden_pickaxe", "count": 1}
```

- `item`: required namespaced output item ID.
- `count`: optional integer, 1 to 64, default 1. Always specify the quantity actually needed.
- One recipe may inherently output multiple items.
- Before crafting a workstation, search for that workstation and reuse it.
- If the result is `nearby_workstation_available`, use returned `positions`; do not craft a
  duplicate.
- `allow_nearby_duplicate: true` is permitted only when the player explicitly asked for an
  additional portable workstation.
- `grid`: optional exact crafting layout. Use 4 row-major entries in player inventory crafting or
  9 row-major entries at a crafting table. Each entry is a namespaced item ID or `null`.

Torch example at a crafting table:

```json
{
  "item": "minecraft:torch",
  "count": 4,
  "grid": [
    null, "minecraft:coal", null,
    null, "minecraft:stick", null,
    null, null, null
  ]
}
```

### `minecraft.find_recipe`

Purpose: search the player's in-game recipe book for crafting layouts that produce a requested item.

```json
{"item": "minecraft:torch", "limit": 8}
```

- Returns shaped recipes as a row-major `grid`.
- Returns shapeless recipes as `ingredients`.
- `requires_crafting_table` tells whether the recipe does not fit the 2x2 player grid.
- Call this before guessing a recipe. It is read-only and does not craft anything.

### `minecraft.smelt`

Purpose: load and process items in the currently open furnace, blast furnace, or smoker.

```json
{
  "input": "minecraft:raw_iron",
  "fuel": "minecraft:coal",
  "count": 1
}
```

- `input` and `fuel`: required namespaced item IDs.
- `count`: optional integer, 1 to 64, default 1.

## Required workflows

Before executing a new player goal, submit an ordered plan with `agent.set_plan`. Each step names
one exact `minecraft.*` Skill and explains its purpose. Execute the steps in order. If an
observation or failure changes the required sequence, replace the remaining plan before calling a
different Skill.

### Reuse a workstation

1. `minecraft.find_block` for the workstation.
2. If found, choose a reachable position adjacent to it.
3. `minecraft.navigate` to that adjacent position.
4. `minecraft.interact` with exact action `open_container` and the workstation coordinates.
5. Continue with `minecraft.container`, `minecraft.craft`, or `minecraft.smelt`.
6. Craft a workstation only when search found none, or the player explicitly requested another.

### Mine and locate drops

1. `minecraft.observe` or `minecraft.find_block`.
2. `minecraft.navigate` to a safe nearby position.
3. `minecraft.mine_block` with the exact target coordinates.
4. If blocked, re-observe and replan using `blocking_position`.
5. On success, call `minecraft.find_dropped_items` when the drop positions are needed.

### Recover from failure

1. Read `error`, `message`, and `data`.
2. Do not repeat the identical failed call without a world-state change.
3. Observe or inspect inventory/container as appropriate.
4. Select a different valid action from this document.
