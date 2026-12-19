# Phase 1 — Owner identity and lifecycle foundation

## Included
- Companion entities persist their stable companion ID, owner UUID, and entity generation in entity NBT.
- A server-side lifecycle service creates the first companion for an owner.
- The persistent profile is written only after the entity is successfully added to the server world.
- The service rejects a second profile for the same owner, preventing accidental duplicate creation.

## Deliberately not included
- Commands, GUI, networking, AI, combat, death/revival timers, cross-dimension recovery, and client-side presentation.
- Automatic recovery of an unloaded or missing active entity. This requires the later lifecycle reconciliation phase and must not spawn duplicates based on incomplete world/chunk state.

## Integration contract
Call `CompanionLifecycleService.createForOwner(ServerPlayer)` only from a server-authoritative interaction or command. A null result means creation was not performed. Do not call it on the logical client.
