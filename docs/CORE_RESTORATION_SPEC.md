# Bodyguard Companion Core Restoration Specification

Status: implementation requirements for `fix/restore-bodyguard-core-20261221`
Target: Minecraft Forge 1.20.1, Java 17

This specification restores the player-facing companion role. It is not permission to redesign unrelated systems.

## 1. Product role and retained features

The companion is a bodyguard and practical survival helper whose default behavior is to stay with its owner.

Keep:
- Follow the owner as the default behavior; allow an explicit follow-player target where the existing permission model permits it.
- Stay/guard when explicitly ordered.
- Existing farm, harvest/replant, woodcutting, mining, ore gathering, item pickup, inventory, equipment, name/skin, persistence, and multiplayer permission features that pass regression checks.
- Existing GUI as the normal control surface.

Remove from the player-facing behavior:
- Autonomous biome/structure/item exploration and wandering away from the player.
- Explore screens, explore-only commands, and background exploration jobs.
- Do not remove shared inventory/work infrastructure merely because exploration used it.

## 2. Combat contract

The companion protects its owner and itself:
- It must acquire and attack hostile entities that threaten the owner or companion, rather than requiring every valid target to already have the owner as its target.
- It must respond when attacked and must not remain idle while the owner is under attack.
- It must use normal Minecraft combat behavior and equipment where possible.
- Neutral/passive animals must not be indiscriminately attacked. Only retaliate against a creature that has actually become hostile to the owner/companion, or that is explicitly hostile by vanilla/modded entity classification.
- Support modded hostile mobs through conservative entity classification and target checks. Unknown entities must not be treated as hostile by default.
- Preserve server-authoritative target selection and owner/party permissions.
- Do not let PASSIVE mode attack; do not let combat goals interrupt an active work order unless a threat is present. A threat should pre-empt work, then work can resume safely.

Regression cases:
1. Zombie targets owner -> companion intercepts and attacks.
2. Skeleton targets owner -> companion intercepts and attacks.
3. Hostile mob targets companion -> companion retaliates.
4. Hostile modded mob targets owner -> companion intercepts if classified hostile.
5. Cow/sheep/chicken/passive animal -> no attack.
6. Neutral mob not provoked -> no attack.
7. PASSIVE mode -> no attack.
8. Companion following owner is not left behind by a combat goal after threat ends.

## 3. Death body and recovery

Design principle: recovery should be forgiving by default. Do not impose a short or arbitrary hard deadline merely because it is easy to implement. Players may be travelling, offline, in another dimension, or playing a large modpack.

### Player-facing behavior
- Death creates a persistent in-world body at the companion's death position. Do not replace it with a bone item, generic remains pickup, or automatic item pile.
- Right-click opens recovery and releases all recoverable contents into normal world item entities for the owner to collect.
- The body must remain discoverable: notify the owner with dimension and coordinates; expose the death record through the existing GUI where practical.
- The visual age of a body and whether its contents can still be recovered are separate concepts. A body may visually decay or become skeletal without losing access to its contents.

### Expiry policy (player-first defaults)
- Default hard despawn/irreversible loss: DISABLED. This follows established patterns in Player Corpses (no timer by default) and Corpse: Refined (optional hard despawn disabled by default). Corpse also demonstrates that turning skeletal after one hour can be cosmetic while recovery remains functional.
- Provide server configuration for an optional hard-expiry policy. At minimum support: disabled/never, and a configurable duration. Do not hard-code one hour as the universal answer.
- If a server owner explicitly enables expiry, display the remaining time clearly and warn the owner before irreversible deletion when practical. The timer starts at death and must continue consistently across logout, server shutdown, chunk unload, and dimension changes.
- If an expiry policy is enabled, expiry permanently removes the body and its unrecovered contents; do not silently respawn the companion or restore old inventory.
- A configurable visual decay stage (for example, body-to-skeleton) must not itself delete contents or disable recovery.

### Persistence and dimensions
- Persist owner/companion identity, unique death-generation token, dimension ResourceKey, BlockPos, complete contents, visual stage, and optional absolute expiry timestamp.
- The body remains in the dimension where death occurred. Never teleport it to the player's current dimension.
- Support vanilla and modded dimensions without assuming only Overworld/Nether/End.
- Body data must survive world save, chunk unload/reload, player logout, and server restart.
- Do not force-load chunks indefinitely just to keep a body alive. Store enough durable metadata to reconcile the body when its chunk loads again. If expiry is enabled, enforce the saved deadline when the body/chunk is next processed; a world-level registry may be used if needed to track unloaded bodies.
- If the owner is in another dimension, keep the body and its contents intact while the owner travels back, unless the server explicitly configured a hard-expiry policy.

### Inventory and mod compatibility
- Capture the final death drops after vanilla and other mods have applied their death rules, rather than blindly copying only vanilla inventory slots. Respect keepInventory, Curse of Vanishing, soulbound behavior, and items that other mods intentionally retain.
- Preserve main inventory, hotbar, armor, offhand, XP if supported by the existing design, and additional modded equipment/inventories where a supported API or compatibility integration exists (for example Curios).
- Never process the same item twice. If another grave/corpse mod or slot integration already owns a drop, avoid duplicating or stealing it. Prefer Forge public events and documented mod APIs; avoid brittle mixins or hard dependencies for optional integrations.
- If an item type or third-party inventory cannot be safely captured, fail safely and preserve the normal drop behavior instead of deleting the item.
- On recovery, restore original slots when valid and non-occupied; if a slot no longer exists or is occupied, keep the item recoverable and never overwrite or delete it.

### Interaction and permissions
- Owner can recover the body. Other players may access it only if the server's explicit permission/configuration allows it.
- Recovery is atomic/idempotent: repeated clicks, latency, reconnects, or duplicate packets must never duplicate contents.
- If the design spills items into the world, persist a claim/transfer state so a crash cannot cause duplication or loss. Prefer direct inventory restoration with safe overflow handling if that proves more reliable in tests.
- If a claim/protection mod denies the recovery action, do not delete the contents. Keep the body and show a clear failure message.
- Empty bodies may remain as a marker for a configurable cosmetic duration, or disappear immediately; this must be configurable and must not affect item safety.

Regression cases:
1. Death with mixed stacks, armor, offhand, and supported modded slots -> every eligible item is captured once.
2. keepInventory / soulbound / Curse of Vanishing / third-party death rules -> behavior matches those rules.
3. Right-click recovery -> contents restored or safely spilled once; no loss or duplication.
4. Spam interaction, reconnect, duplicate packets, or crash during recovery -> no duplication and no silent loss.
5. Save/reload and chunk unload/reload -> same body, contents, dimension, position, and expiry state.
6. Owner travels to another dimension or logs out -> body remains recoverable.
7. Optional expiry disabled -> body contents never expire automatically.
8. Optional expiry enabled -> deadline is honored across offline time and unloaded chunks, with clear owner-facing information.
9. Visual skeleton/decay stage -> contents remain recoverable.
10. Claim protection denies recovery -> contents remain stored.
11. Existing grave/corpse mod or Curios integration -> no double capture or duplicate item handling.

## 4. Work and follow regression

- Existing work orders remain usable: farming, replanting, woodcutting, mining, ore gathering, and item collection.
- Work orders do not switch the companion into autonomous exploration.
- When no work is active, companion follows the configured player.
- On threat, defend first; after threat ends, resume follow or the still-valid work order.
- Keep GUI controls consistent with the retained behavior; remove dead Explore controls rather than leaving inert buttons.

## 5. Implementation and release gates

Do not call the mod complete on compilation alone.

Required gates:
- Compile with the repository's pinned Java/Forge/Gradle setup.
- Run unit/harness tests for combat policy, corpse inventory transfer, expiry, persistence, and duplicate-interaction protection.
- Run dedicated-server startup and world save/reload tests.
- Inspect the final JAR contents and mod metadata.
- Provide one final playable JAR only after all available gates pass; report any unavailable in-game test honestly.

## 6. Non-goals

Do not add new radial wheels, AI providers, elaborate exploration, or unrelated UX features during this restoration pass. Stabilize the core bodyguard and existing work systems first.
