# Phase 1 — Owner identity and lifecycle foundation

## Included
- Companion entities persist their stable companion ID, owner UUID, and entity generation in entity NBT.
- A server-side lifecycle service creates the first companion for an owner.
- The persistent profile is written only after the entity is successfully added to the server world.
- The service rejects a second profile for the same owner, preventing accidental duplicate creation.
- The `/bodyguard summon` server command provides a minimal entry point for creating the owner's companion.
- A temporary vanilla humanoid renderer is registered on the client so the entity has a visible model while dedicated artwork is pending.

## Deliberately not included
- GUI, networking, AI, combat, death/revival timers, cross-dimension recovery, and custom companion artwork/animation.
- Automatic recovery of an unloaded or missing active entity. This requires the later lifecycle reconciliation phase and must not spawn duplicates based on incomplete world/chunk state.

## Validation
- GitHub Actions compiles and reobfuscates the mod JAR.
- GitHub Actions launches a Forge 1.20.1 dedicated server and confirms the server reaches its `Done (...)` ready marker.
- The player command and client renderer still require an in-game client test.

## Integration contract
Call `CompanionLifecycleService.createForOwner(ServerPlayer)` only from a server-authoritative interaction or command. A null result means creation was not performed. Do not call it on the logical client.
