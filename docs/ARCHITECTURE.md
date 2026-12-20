# Architecture Boundaries

**Status:** Current implementation summary and development boundaries. The authoritative proposed architecture is [Architecture V3](ARCHITECTURE_V3_DRAFT.txt); V3 remains unsigned and does not authorize production lifecycle/persistence implementation.

## Current implementation versus target architecture

- Current storage is a basic Overworld SavedData profile map keyed by Companion UUID. It is not the proposed versioned CompanionRecord and is not a durable transaction journal.
- Current entity NBT persists Companion ID, owner UUID, entity generation, behavior mode and follow-target UUID. The V3 target is stricter: the entity should be only a runtime projection carrying stable Companion identity and generation; record-backed state should be authoritative.
- Entity creation currently inserts the entity into the level before storing the profile. This ordering is not crash-safe and must be replaced by an intent-first journaled lifecycle only after architecture signoff.
- The current command creates a Companion only when requested; automatic first-join spawn, logout park, login restore, cross-dimension following and duplicate reconciliation are not implemented.
- The current implementation is an early foundation, not the full Companion lifecycle.

## Authority and networking

- Existing commands execute on the logical server.
- No Companion packet/network layer or role-based permission system is implemented yet.
- Future packets must validate sender, ownership, role, parameters, lifecycle state and rate limits on the server.
- Future AI or UI requests are request sources, never authorities over world state.
- Emergency stop is a target architecture requirement; it is not yet implemented.

## Persistence and recovery boundary

- Existing SavedData stores a small profile and marks it dirty after mutation.
- The proposed mod-owned journal and validated snapshot layer are specified in [Persistence Journal Specification](PERSISTENCE_JOURNAL_SPEC.md), but production journal code does not exist.
- The reference harnesses in src/test/java test a format contract and selected filesystem/restart simulations only. They do not test production Companion state, Minecraft world saves or actual power-loss behavior.
- Do not treat SavedData.save() return or a successful dedicated-server startup as transaction durability.
- Architecture signoff remains withheld until the technical verification gates in [V3 Technical Verification Matrix](V3_TECHNICAL_VERIFICATION_MATRIX.md) are satisfied.

## Implemented movement and modes

- FOLLOW_OWNER: navigates toward the bound owner while in the same dimension and within the current tracking range.
- FOLLOW_PLAYER: navigates toward the selected online player while in the same dimension and within the current tracking range. The current command path does not provide the future membership/role permission model.
- STAY_GUARD: stops owner-follow navigation and holds position.
- WANDER: enables local water-avoiding random stroll.
- PASSIVE: currently still runs OwnerFollowGoal and therefore follows the owner UUID; it does not currently mean 'stay still'. Its precise product meaning needs to be reconciled before expanding behavior.

Commands currently present:
- /bodyguard summon
- /bodyguard mode follow
- /bodyguard mode follow_player <player>
- /bodyguard mode stay
- /bodyguard mode wander
- /bodyguard mode passive
- /bodyguard status

Autonomous attack and target goals are not registered by BodyguardEntity. The legacy target-goal class is dormant. No TargetPolicy exists; do not re-enable any autonomous target/attack behavior without a separate reviewed policy and approval.

## Roadmap and validation

1. **Foundation:** entity registration, current profile store, basic commands and renderer are present. Dedicated-server startup is CI-validated; in-game client testing remains pending.
2. **P0/P1 lifecycle and persistence:** CompanionRecord, migration, journal, idempotent creation, loaded-chunk safe spawn, park/restore, and dimension reconciliation are not implemented.
3. **Movement and commands:** basic same-dimension follow/stay/wander modes exist; the full CommandService, STOP, cross-dimension lifecycle and safe left-behind recovery do not.
4. **Inventory, needs and recovery:** not implemented.
5. **Membership, roles and ownership transfer:** not implemented.
6. **Companion GUI and OP Admin UI:** not implemented.
7. **Personality, dialogue and approved memory:** not implemented.
8. **Optional AI adapter and server-only credential management:** not implemented.

CI currently runs seven test-only verification harnesses and dedicated-server startup smoke tests on Ubuntu and Windows. The Ubuntu job also builds/reobfuscates and uploads the mod JAR. This proves compilation, the bounded harnesses and server startup only; it does not prove gameplay correctness, world lifecycle behavior, client rendering, permission security, production persistence durability or full classloading safety.
