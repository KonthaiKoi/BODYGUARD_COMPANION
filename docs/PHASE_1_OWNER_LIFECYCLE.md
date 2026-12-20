# Phase 1 — Owner identity and lifecycle foundation

**Status:** Partially implemented in the 0.1.1 early playable baseline.  
**Target:** Minecraft 1.20.1 / Forge 47.4.5 / Java 17.

## Implemented

- A persistent profile keyed by stable Companion UUID, separate from the Minecraft entity-instance UUID.
- First eligible player login creates a Companion if the player has no profile.
- Owner logout journals a park intent, retires the active entity projection, then journals the parked state.
- Owner login restores/recreates one Companion projection when the profile is recoverable.
- Owner dimension change recreates the projection in the destination dimension, retains the Companion UUID and advances the entity generation.
- Safe spawn search checks only already-loaded nearby chunks, floor support, collision volume, fluid and selected hazard blocks. If no safe position is found, the operation does not insert an entity.
- Entity-join reconciliation rejects stale generation, mismatched active entity, parked/error records and entities whose owner is offline.
- Mutable owner and behavior state are restored from server-side profile data. Entity NBT stores only Companion UUID and entity generation.
- Journal and snapshot files live under the active world save root. The journal records PREPARE/COMMIT phases; unresolved or ambiguous lifecycle operations are not blindly replayed into a second entity.
- Modes: FOLLOW_OWNER, FOLLOW_PLAYER, STAY_GUARD, WANDER and PASSIVE.
- Server-authoritative commands for summon, mode changes and status.
- Renderer registration is isolated to the client distribution.

## Persistence behavior and limits

- The mod-owned journal is authoritative for the current create/park/recreate operations. Each append writes the complete encoded record and calls FileChannel.force(true); this is a process/OS flush acknowledgment, not a universal hardware or power-loss guarantee.
- The snapshot store writes and validates a staged snapshot, retains a previous snapshot, and uses atomic replacement where supported. Journal segments are deliberately retained; automatic segment pruning/compaction is not yet enabled.
- Vanilla SavedData remains a profile snapshot/cache. The entity/chunk data and mod-owned journal are separate persistence files, so exactly-once recovery across all storage systems is not claimed.
- A transaction that cannot be safely resolved is marked ERROR and automatic respawn is blocked. An operator-facing resolution UI/command is not yet available.
- Older ownerless profile entries are retained as ERROR rather than assigned to an unrelated player.

## Validation

CI run #131 for commit `eccdd9117b44251b4be156c00c4d6925f2051ee2` passes: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50596027181
- Gradle verification tasks on Windows and Ubuntu.
- Forge Dedicated Server ready-marker startup smoke test on Windows and Ubuntu.
- Ubuntu reobfuscated JAR build and artifact upload.

The verification tasks include production journal and snapshot storage harnesses, lifecycle payload codecs, reference parser/failure/restart harnesses, a non-combat behavior gate, exact-target Forge API probes and a dedicated-server classloading source gate.

These checks do not replace an in-game Minecraft client test. Rendering, navigation and real player login/logout/dimension travel have not yet been covered by a full Forge GameTest suite.

## Remaining work

- Full lifecycle GameTests and controlled in-game testing across restarts.
- Dedicated admin diagnostics and resolution for ERROR/ambiguous records.
- Cross-dimension behavior polish and robust recovery for third-party teleport/event interactions.
- Full GUI, roles, invites, transfer, inventory, equipment, food policies, death/recovery, personality, approved memory and optional AI chat remain future phases.
- Autonomous attack/target selection remains disabled and outside this build's scope.
