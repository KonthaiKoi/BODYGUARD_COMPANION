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

Death creates a persistent in-world corpse/body entity at the death position. It must not be replaced by a bone item, a generic remains pickup, or an automatic pile of item drops.

The corpse owns the complete inventory snapshot:
- Main inventory, armor, offhand, and equipped items are transferred exactly once.
- The dead companion entity must not also drop the same items.
- The corpse stores its owner/companion identity and an immutable death-generation token to prevent stale or duplicate recovery.
- The body must save/load across chunk unload, world save, and server restart.
- The recovery timer must be persisted as an absolute server game-time deadline, not reset on reload.
- Default recovery window: 10 in-game minutes (12,000 ticks), with a server config option to change it.
- When the deadline expires, the corpse and its unrecovered contents are permanently lost. Do not silently respawn the companion or restore its old inventory.
- Owner receives a clear death/recovery notification with the remaining time where practical.

Interaction:
- Owner (and only explicitly authorized recovery roles if the permission model supports them) can right-click the corpse.
- A successful right-click spills all stored stacks into normal world item entities at the corpse location so the player can pick them up.
- The operation is atomic/idempotent: mark recovery as claimed and persist that state before or as part of spawning item entities; repeated clicks, latency, reconnects, or duplicate interaction packets must never duplicate contents.
- After successful recovery, remove the corpse.
- If the corpse expires first, no recovery is possible.
- If the corpse is in a protected/claimed area where item spawning is denied, do not delete the contents; show a clear failure and retain the corpse until recovery is permitted or expiry.

Regression cases:
1. Kill companion while carrying mixed stacks, armor, offhand, and tools -> corpse appears and all contents are present exactly once.
2. Right-click -> contents spill once; corpse disappears.
3. Spam right-click / send duplicate packets -> no duplication.
4. Save/reload while corpse exists -> same corpse, contents, and remaining timer.
5. Let timer expire -> corpse and unrecovered contents disappear; no resurrection.
6. Kill companion while journal is unavailable/read-only -> fail safely; never delete inventory without durable corpse ownership.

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
