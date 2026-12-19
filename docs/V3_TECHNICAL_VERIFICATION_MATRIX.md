# V3 Technical Verification Matrix

**Repository:** KonthaiKoi/BODYGUARD_COMPANION  
**Baseline reviewed:** main at `0c3ab25e68bd3fdf1a7ff56a105251361b3578d0`  
**Target:** Minecraft 1.20.1 / Forge 47.4.5 / Java 17  
**Purpose:** Separate documentation/API evidence from exact-target compilation and runtime proof. This matrix is a signoff aid, not implementation authorization.

## Status vocabulary

- **DOC CONFIRMED** — the cited public documentation/JavaDocs describe the API or behavior.
- **SOURCE AUDIT CONFIRMED** — the current repository source was inspected and the stated current-code finding is directly visible.
- **TARGET VERSION UNVERIFIED** — the evidence is not pinned to the exact Forge 47.4.5 artifact or its resolved development classpath.
- **RUNTIME TEST REQUIRED** — behavior, ordering, durability, or integration cannot be established by documentation alone.
- **NOT IMPLEMENTED** — the current project source does not yet contain the proposed system.

## Verification matrix

| Contract / concern | Current evidence | Status | Required proof before signoff |
|---|---|---|---|
| Cross-dimension persistent registry | Forge SavedData guide recommends Overworld DimensionDataStorage for global data; current SavedData is a map keyed by Companion UUID. | DOC CONFIRMED; SOURCE AUDIT CONFIRMED | Compile against exact 47.4.5 workspace; implement registry; verify load/save across all dimensions and world restart. |
| Explicit SavedData save entry point | Minecraft 1.20.1 DimensionDataStorage JavaDocs list public `save()`. This does not establish fsync, atomic replacement, or cross-file transactionality. | DOC CONFIRMED; TARGET VERSION UNVERIFIED | Resolve method from exact 47.4.5 development dependencies; inspect mapped implementation; force-stop tests immediately before/after return and after entity/chunk writes. |
| Packet thread and validation | Forge SimpleImpl guide says handlers run on network thread by default, recommends `enqueueWork` for game-state changes, and requires server-side validation. | DOC CONFIRMED; TARGET VERSION UNVERIFIED | Compile packet layer against exact target; test malformed, stale, unauthorized, replayed and oversized packets; verify no client-controlled chunk loads. |
| Player login/logout/respawn/dimension hooks | PlayerEvent JavaDocs list the relevant events; dimension event exposes from/to dimension accessors. | DOC CONFIRMED; TARGET VERSION UNVERIFIED | Verify signatures in exact 47.4.5 dependency; integration-test login, logout, death/respawn, portal travel, End return, commands/other-mod teleports and server stop. |
| Entity join and chunk-load timing | EntityJoinLevelEvent and ChunkEvent.Load JavaDocs warn callbacks may occur before ChunkStatus.FULL; EntityJoinLevelEvent exposes loadedFromDisk(). | DOC CONFIRMED; TARGET VERSION UNVERIFIED | Verify exact-target signatures; defer chunk-dependent work; test loaded-from-disk, fresh spawn, partially promoted chunks and duplicate reconciliation. |
| Item death drops | LivingDropsEvent is cancellable; cancellation prevents its item drops. Current source has no complete Companion death transaction. | DOC CONFIRMED; NOT IMPLEMENTED | Test own handler with vanilla drops, equipment, loot tables and other-mod listeners; prove no duplication/loss through every death-policy branch. |
| XP death drops | LivingExperienceDropEvent is a separate event and JavaDocs describe cancellation as preventing XP drops. | DOC CONFIRMED; TARGET VERSION UNVERIFIED | Verify exact-target event and test XP suppression separately from item drops, including other-mod listeners. |
| Event ordering / lifecycle idempotency | Event existence is documented, but docs do not establish the complete ordering needed for park/restore, death, transfer and duplicate reconciliation. | RUNTIME TEST REQUIRED | Build an event trace harness and test crash/restart at each transaction boundary; every handler must be idempotent. |
| Current combat safety chokepoint | Current BodyguardEntity registers MeleeAttackGoal and OwnerDefenseTargetGoal; no single TargetPolicy governs target selection, assignment, canAttack and pre-damage checks. | SOURCE AUDIT CONFIRMED; NOT IMPLEMENTED | Gate autonomous combat until one server-side TargetPolicy is used by every target/damage path; add multiplayer and hostile/neutral/friendly policy tests. |
| Dedicated-server classloading | Renderer registration is isolated in client setup, but the complete source/runtime classloading path has not been proven. | PARTIALLY SOURCE AUDITED; RUNTIME TEST REQUIRED | Run dedicated-server startup and exercise all common entry points with client classes absent; inspect crash logs and classloading. |
| Safe spawn / loaded-chunk-only | Product default requires loaded chunks, full bounding-box collision/support/hazard validation and no forced chunk loads. Algorithm is not implemented. | NOT IMPLEMENTED | GameTests for unsafe surfaces, hazards, obstructed bounding boxes, unloaded boundaries and no-safe-location fallback; assert no chunk tickets/loads are forced. |
| Secret isolation | Product decision keeps keys outside world data, synced config, packets, command args, Git and logs. No credential system exists yet. | ARCHITECTURE DECISION; NOT IMPLEMENTED | Secret scanning plus packet/config/log/crash-report tests; prove only server-side process can read the secret. |
| AI provider execution | Architecture requires bounded background calls and server-thread result application. No AI adapter exists yet. | ARCHITECTURE DECISION; NOT IMPLEMENTED | Test timeouts, cancellation, rate/cost limits, endpoint validation, redirects, stale responses and permission revalidation at commit. |
| Schema migration and crash recovery | Current profile/entity data is simpler than the proposed CompanionRecord and transaction model. Migration/crash harness is absent. | SOURCE AUDIT CONFIRMED; NOT IMPLEMENTED | Versioned fixtures for old saves; crash injection at every pendingOp transition; duplicate-generation and ambiguous escrow recovery tests. |
| Automated gameplay tests | Current workflow performs Gradle build and Dedicated Server launch smoke test; no JUnit/GameTest suite is configured. | SOURCE AUDIT CONFIRMED | Add unit tests for pure policies and Forge GameTests/integration tests for lifecycle, permissions, inventory, drops, movement and multiplayer. |

## Source and evidence limits

1. The repository baseline above is the exact main-branch commit inspected for this matrix. The source audit found a small existing implementation, not the proposed full Companion system.
2. Forge documentation and JavaDocs establish API descriptions, not exact behavior of Forge 47.4.5 at runtime. Search results currently available for several event pages are for generic Forge 1.20.1 or earlier 47.1.0/47.2.x documentation. Do not relabel them as exact 47.4.5 source verification.
3. The prior GitHub Actions success proves that the configured Gradle build and Dedicated Server smoke-test workflow passed for its commit. It does not prove gameplay correctness, crash consistency, event ordering, permission security or drop safety.
4. No code implementation or gameplay behavior is approved by this matrix.

## Current decision

**Architecture signoff remains WITHHELD.** Next engineering gate is to verify the exact Forge 47.4.5 resolved API surface, then add test infrastructure and lifecycle/crash tests before implementing the broad feature set. Autonomous combat remains feature-gated until TargetPolicy is implemented and tested.
