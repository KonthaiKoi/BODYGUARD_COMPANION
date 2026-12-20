# Phase 1 — Owner identity and lifecycle foundation

**Status:** Early implementation exists; full owner lifecycle is not complete.  
**Target:** Minecraft 1.20.1 / Forge 47.4.5 / Java 17.

## Included in the current code

- Companion entities persist a Companion ID, owner UUID and entity generation in entity NBT.
- A server-side lifecycle service can create a Companion for a player.
- The basic profile map is stored in Overworld SavedData.
- The /bodyguard summon command provides a manual entry point.
- A temporary vanilla humanoid renderer is registered on the client.
- Same-dimension follow, stay, wander and passive mode values exist.

## Important limitations and ordering issue

- The current creation method adds the entity to the world **before** storing its profile. A crash between these actions can leave an entity without an authoritative profile. This is a known defect in the early implementation, not an accepted lifecycle guarantee.
- The current entity NBT also duplicates mutable state (owner, mode and follow target). This conflicts with the V3 target architecture and requires a versioned migration plan before replacing the old keys.
- The profile is not a complete CompanionRecord and is not protected by a production transaction journal.
- Creation is manual. First-join auto-spawn, logout park, login restore, cross-dimension follow, offline-owner sweep, safe-spawn validation and duplicate-generation reconciliation are not implemented.
- The current summon path places the entity at owner X + 1 block without a full collision, support, hazard or loaded-chunk safe-spawn search. It must not be treated as a safe-spawn implementation.
- Entity-join reconciliation currently restores mode and follow-target fields only when a matching profile is found. It does not retire orphan entities, detect duplicate generations or reconcile offline owners.
- Roles, invites, transfer, packets, GUI, inventory, death/drop transactions and recovery are not implemented.
- Autonomous target/attack goals are disabled and must remain gated.

## Validation

- CI compiles and reobfuscates the mod JAR on Ubuntu.
- CI runs seven test-only verification harnesses on Ubuntu and Windows.
- CI launches a Forge Dedicated Server to its ready marker on both Ubuntu and Windows.
- These checks do not replace an in-game Minecraft client test of entity rendering, commands, navigation and mode changes.
- The journal harnesses are reference/test-only and do not exercise the current production profile/lifecycle code.

## Integration contract

Call CompanionLifecycleService.createForOwner(ServerPlayer) only from a server-authoritative interaction or command. A null result means creation was not performed. Do not call it on the logical client.

## Required replacement before expanding lifecycle

After Architecture V3 receives explicit signoff, replace the current ordering with the specified journaled intent-first protocol: durable CREATE intent, safe loaded-chunk spawn validation, entity insertion with stable Companion UUID/generation, then durable commit and idempotent restart reconciliation. Do not treat current creation ordering as crash-safe.
