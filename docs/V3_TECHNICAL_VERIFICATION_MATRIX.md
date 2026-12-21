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
| Player login/logout/respawn/dimension hooks | ForgeEventApiProbeHarness compile-checks and reflectively verifies PlayerLoggedInEvent, PlayerLoggedOutEvent, PlayerRespawnEvent, PlayerChangedDimensionEvent and getFrom/getTo against the configured Forge 47.4.5 development classpath. | DOC CONFIRMED; EXACT-TARGET API PROBE ADDED (CI PENDING) | After the probe passes, event dispatch order and lifecycle idempotency still require Forge integration tests for login, logout, respawn, portal travel, End return, other-mod teleports and server stop. |
| Entity join and chunk-load timing | ForgeEventApiProbeHarness compile-checks EntityJoinLevelEvent.getLevel/loadedFromDisk and ChunkEvent.Load/getChunk/getLevel against the configured Forge 47.4.5 development classpath. The dated source snapshot warns callbacks may occur before ChunkStatus.FULL. | DOC CONFIRMED; EXACT-TARGET API PROBE ADDED (CI PENDING) | Defer chunk-dependent work; test loaded-from-disk, fresh spawn, partially promoted chunks and duplicate reconciliation in a real server. |
| Item death drops | ForgeEventApiProbeHarness compile-checks LivingDropsEvent.getDrops and @Cancelable against the configured Forge 47.4.5 development classpath. Current source has no complete Companion death transaction. | EXACT-TARGET API PROBE ADDED (CI PENDING); NOT IMPLEMENTED | Test own handler with vanilla drops, equipment, loot tables and other-mod listeners; prove no duplication/loss through every death-policy branch. |
| Death preflight | ForgeEventApiProbeHarness compile-checks LivingDeathEvent.getSource and @Cancelable against the configured Forge 47.4.5 development classpath. Dated LivingEntity source calls ForgeHooks.onLivingDeath at the start of die(). | DATED SOURCE CONFIRMED; EXACT-TARGET API PROBE ADDED (CI PENDING) | Test event dispatch, journal failure, cancellation, health restoration and foreign listeners in a real server; the compile probe does not prove ordering. |
| XP death drops | ForgeEventApiProbeHarness compile-checks getOriginalExperience/getDroppedExperience/getAttackingPlayer and @Cancelable against the configured Forge 47.4.5 development classpath. | DOC CONFIRMED; EXACT-TARGET API PROBE ADDED (CI PENDING) | Test XP suppression separately from item drops, including other-mod listeners. |
| Event ordering / lifecycle idempotency | Event existence is documented, but docs do not establish the complete ordering needed for park/restore, death, transfer and duplicate reconciliation. | RUNTIME TEST REQUIRED | Build an event trace harness and test crash/restart at each transaction boundary; every handler must be idempotent. |
| Current target/attack behavior gate | BodyguardEntity no longer registers MeleeAttackGoal or OwnerDefenseTargetGoal. The legacy OwnerDefenseTargetGoal class remains dormant; the source-level gate scans every production Java file for target/attack goal registration. No TargetPolicy exists. | SOURCE AUDIT CONFIRMED; CI #100 SOURCE-GATE PASSED; DISABLED BY DEFAULT | Keep autonomous target/attack behavior disabled. Any future change requires a separately reviewed server-side policy and complete authorization/safety review before registration. |
| Dedicated-server classloading | CI #102 starts the Forge Dedicated Server to its ready marker on both Ubuntu and Windows. Renderer registration remains isolated in client setup; this is startup smoke evidence only. | STARTUP SMOKE CONFIRMED ON BOTH OS; FULL CLASSLOADING AUDIT STILL REQUIRED | Exercise all common entry points with client classes absent; inspect crash logs and classloading beyond startup. |
| Safe spawn / loaded-chunk-only | Product default requires loaded chunks, full bounding-box collision/support/hazard validation and no forced chunk loads. Algorithm is not implemented. | NOT IMPLEMENTED | GameTests for unsafe surfaces, hazards, obstructed bounding boxes, unloaded boundaries and no-safe-location fallback; assert no chunk tickets/loads are forced. |
| Secret isolation | Product decision keeps keys outside world data, synced config, packets, command args, Git and logs. No credential system exists yet. | ARCHITECTURE DECISION; NOT IMPLEMENTED | Secret scanning plus packet/config/log/crash-report tests; prove only server-side process can read the secret. |
| AI provider execution | Architecture requires bounded background calls and server-thread result application. No AI adapter exists yet. | ARCHITECTURE DECISION; NOT IMPLEMENTED | Test timeouts, cancellation, rate/cost limits, endpoint validation, redirects, stale responses and permission revalidation at commit. |
| Schema migration and crash recovery | Current profile/entity data is simpler than the proposed CompanionRecord and transaction model. Migration/crash harness is absent. | SOURCE AUDIT CONFIRMED; NOT IMPLEMENTED | Versioned fixtures for old saves; crash injection at every pendingOp transition; duplicate-generation and ambiguous escrow recovery tests. |
| Automated gameplay tests | Gradle check runs seven test-only JavaExec verification harnesses: journal format, append/force, snapshot, process restart, source-level target/attack gate, exact-target Forge API probe and dedicated-server client-classloading source gate. No JUnit or Forge GameTest suite is configured. | SOURCE AUDIT CONFIRMED | Add pure-domain tests and Forge GameTests/integration tests for lifecycle, permissions, inventory, movement, persistence integration and multiplayer. |


| Cross-platform journal harness execution | CI #99 (commit `623f9169b3954fcc489459a341a45b5eaa367f03`) completed successfully on Ubuntu and Windows. Windows Gradle check reports all four journal harnesses passed; Ubuntu also built the mod, started the Forge dedicated server and uploaded the artifact. | TEST-ONLY CI EVIDENCE CONFIRMED | This does not test the production journal (not implemented), actual Minecraft world persistence, power loss, or full lifecycle behavior. Repeat Windows/Linux coverage when storage code changes. |

| Cross-platform source-gate regression | CI #100 (commit `ed6e656eea57ae0861ecdc9080274707c8d75f23`) passed the five JavaExec verification tasks on Ubuntu and Windows, including a source-level scan of all production Java files for unreviewed target/attack goal registrations. | TEST-ONLY CI EVIDENCE CONFIRMED | This is a source-level regression guard, not a runtime AI test or proof of gameplay safety. It does not implement a TargetPolicy. |

| Expanded all-source gate | CI #101 (commit `c045580d03e13e2b2506e75b31c19cd4fd3f7a46`) passed the five verification harnesses on Windows and Ubuntu. The gate scanned all 14 production Java files and found no autonomous attack/target goal registration. | TEST-ONLY CI EVIDENCE CONFIRMED | Static source checking is not runtime behavior proof. Dedicated-server startup on Windows is being added separately; current startup evidence remains Ubuntu-only until that job passes. |

| Cross-platform server startup | CI #102 (commit `c3948cd3a6d47456ad951bbc64d85ae0de16c1c0`) passed the five verification tasks and Forge Dedicated Server ready-marker smoke test on both Ubuntu and Windows. Ubuntu also uploaded the mod artifact. | TEST-ONLY CI EVIDENCE CONFIRMED | A ready marker proves startup only; it does not prove full client-class absence, world lifecycle correctness, or persistence durability. |

| Latest dual-OS smoke run | CI #103 (commit `24192481a73fd4957ed9f514568838214f358009`) passes five verification harnesses and Forge Dedicated Server ready-marker startup on Ubuntu and Windows. Ubuntu artifact upload succeeds. | TEST-ONLY CI EVIDENCE CONFIRMED | Windows Gradle cache emits a non-fatal cache-save warning; no effect on test conclusions. Startup is not full gameplay or durability proof. |

| Child-process test liveness | CI #106 confirms the process-restart harness runs with a 30-second per-child timeout, log capture and forced termination of hung child JVMs on Windows and Ubuntu. | TEST-ONLY CI EVIDENCE CONFIRMED | This bounds test execution only; it does not add production crash recovery or prove the timeout path itself under a fault. |

| Latest process-restart regression | CI #107 (commit `da6c8b6b5942c8b60bb04e5dd8911b9e3ccbd67e`) passes all eight separate-process reference crash/restart cases, the other four verification harnesses and dedicated-server startup on Windows and Ubuntu. | TEST-ONLY CI EVIDENCE CONFIRMED | This is not production journal/world persistence, actual arbitrary-byte OS write interruption, power-loss or gameplay lifecycle proof. |

## Forge 1.20.1 source snapshot review

A source-level review was performed against the MinecraftForge/MinecraftForge `1.20.1` branch commit:

- Commit: `f4e8c6b67efe15ea76721ae384dc877e89d51202`
- Commit timestamp: 2025-08-01 20:25:26 UTC.
- Forge's official 1.20.1 download index lists Forge `47.4.5` on 2025-08-01.
- This is a date-aligned source snapshot, not a cryptographic proof that the public source commit is byte-for-byte identical to the published `47.4.5` binary. Therefore exact artifact/classpath verification remains open.

### Confirmed from the dated source snapshot

| Area | Source-level finding | Consequence |
|---|---|---|
| EntityJoinLevelEvent | The class is cancellable, fired on the main Forge event bus on both logical sides, exposes `loadedFromDisk()`, and explicitly warns that it may run before the chunk reaches `ChunkStatus.FULL`. The matching `ForgeEventFactory.onEntityJoinLevel(...)` dispatch method exists. | Handler must be server-side guarded and defer chunk-dependent work. The precise invocation callsite/order in the pinned release artifact remains to be proven. |
| Player login/logout/respawn | `PlayerEvent` defines PlayerLoggedInEvent, PlayerLoggedOutEvent and PlayerRespawnEvent. The dated PlayerList patch posts login after the connection/player initialization path, logout at the start of the removal path, and respawn after the replacement player is reinserted and health is restored. | Hooks exist, but handlers must remain idempotent; logout is not a substitute for crash recovery. |
| Player dimension change | `PlayerEvent.PlayerChangedDimensionEvent` exposes from/to keys. The dated ServerPlayer patch posts it after the player is placed in the destination and player-list dimension updates complete, in both the teleporter-based and direct dimension-change paths. | Use it as a notification hook, not as the only recovery mechanism. Teleports and crash windows still require reconciliation. |
| Item death drops | ForgeEventApiProbeHarness compile-checks LivingDropsEvent.getDrops and @Cancelable against the configured Forge 47.4.5 development classpath. Current source has no complete Companion death transaction. | EXACT-TARGET API PROBE ADDED (CI PENDING); NOT IMPLEMENTED | Test own handler with vanilla drops, equipment, loot tables and other-mod listeners; prove no duplication/loss through every death-policy branch. |
| XP death drops | ForgeEventApiProbeHarness compile-checks getOriginalExperience/getDroppedExperience/getAttackingPlayer and @Cancelable against the configured Forge 47.4.5 development classpath. | DOC CONFIRMED; EXACT-TARGET API PROBE ADDED (CI PENDING) | Test XP suppression separately from item drops, including other-mod listeners. |
| Item/XP event order | In the dated LivingEntity patch, the XP routine (`m_21226_()`) is called before the captured item collection is dispatched through LivingDropsEvent. | Do not assume item-drop cancellation also prevents XP. The two policy hooks must be coordinated and tested together. |

Dated source references:
- [Forge 1.20.1 branch commit f4e8c6b](https://github.com/MinecraftForge/MinecraftForge/commit/f4e8c6b67efe15ea76721ae384dc877e89d51202)
- [EntityJoinLevelEvent.java](https://github.com/MinecraftForge/MinecraftForge/blob/f4e8c6b67efe15ea76721ae384dc877e89d51202/src/main/java/net/minecraftforge/event/entity/EntityJoinLevelEvent.java)
- [PlayerEvent.java](https://github.com/MinecraftForge/MinecraftForge/blob/f4e8c6b67efe15ea76721ae384dc877e89d51202/src/main/java/net/minecraftforge/event/entity/player/PlayerEvent.java)
- [ForgeEventFactory.java](https://github.com/MinecraftForge/MinecraftForge/blob/f4e8c6b67efe15ea76721ae384dc877e89d51202/src/main/java/net/minecraftforge/event/ForgeEventFactory.java)
- [LivingExperienceDropEvent.java](https://github.com/MinecraftForge/MinecraftForge/blob/f4e8c6b67efe15ea76721ae384dc877e89d51202/src/main/java/net/minecraftforge/event/entity/living/LivingExperienceDropEvent.java)
- [LivingDropsEvent.java](https://github.com/MinecraftForge/MinecraftForge/blob/f4e8c6b67efe15ea76721ae384dc877e89d51202/src/main/java/net/minecraftforge/event/entity/living/LivingDropsEvent.java)
- [LivingEntity.java.patch](https://github.com/MinecraftForge/MinecraftForge/blob/f4e8c6b67efe15ea76721ae384dc877e89d51202/patches/minecraft/net/minecraft/world/entity/LivingEntity.java.patch)
- [ServerPlayer.java.patch](https://github.com/MinecraftForge/MinecraftForge/blob/f4e8c6b67efe15ea76721ae384dc877e89d51202/patches/minecraft/net/minecraft/server/level/ServerPlayer.java.patch)
- [PlayerList.java.patch](https://github.com/MinecraftForge/MinecraftForge/blob/f4e8c6b67efe15ea76721ae384dc877e89d51202/patches/minecraft/net/minecraft/server/players/PlayerList.java.patch)
- [Forge 1.20.1 release index](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.20.1.html)

### Still not source-verified

- Vanilla `DimensionDataStorage.save()` implementation and filesystem durability semantics. Forge's public JavaDocs establish the method signature only.
- Exact invocation callsite for EntityJoinLevelEvent in the dated Forge snapshot.
- Exact event-bus listener ordering relative to all other mods and priorities.
- Full dedicated-server classloading behavior of this mod.
- Runtime behavior under forced termination, filesystem errors, other-mod listeners, and multi-dimension lifecycle races.


## Persistence implementation finding (decompiled Minecraft 1.20.1 corroboration)

Two independent public decompiled Minecraft 1.20.1 source mirrors were inspected for the vanilla persistence classes. These are corroborating decompilations, not the official Mojang server artifact or a byte-for-byte Forge 47.4.5 source bundle; exact-target verification remains required.

Observed implementation pattern in both mirrors:

1. `DimensionDataStorage.save()` iterates its cached SavedData entries and calls each entry's `save(file)`.
2. `SavedData.save(File)` checks `isDirty()`, serializes the CompoundTag, calls `NbtIo.writeCompressed(..., file)`, catches/logs `IOException`, and then calls `setDirty(false)` after the catch.
3. `NbtIo.writeCompressed(CompoundTag, File)` opens a `FileOutputStream(file)` directly and writes gzip-compressed NBT to that stream. The inspected implementation does not use a temporary file plus atomic rename, and no explicit `FileDescriptor.sync()` / `FileChannel.force()` appears in this write path.

**Architectural consequence:** a normal return from `DimensionDataStorage.save()` is not a durable-commit acknowledgment. A write IOException can be logged and the SavedData dirty flag can still be cleared, so the normal dirty-save mechanism may not retry that record. Direct-to-target-file output also does not establish crash-safe atomic replacement. Do not use SavedData save completion as the write-ahead-log commit point for Companion lifecycle, transfer, inventory escrow or death recovery.


**Additional corroboration:** two independent decompiled 1.20.1 source mirrors show the same persistence behavior: `DimensionDataStorage.save()` delegates to each cached `SavedData.save(File)`; `SavedData.save(File)` logs `IOException` from `NbtIo.writeCompressed` and then clears the dirty flag; and `NbtIo.writeCompressed(File)` opens a direct `FileOutputStream`. These findings are not yet verified against the official 47.4.5-resolved runtime artifact, but they are strong enough to reject SavedData.save() as a transaction commit acknowledgment. The mod-owned journal/snapshot design is now a required architecture gate, not an optional optimization.

### Revised persistence rule

- SavedData is suitable as a compact, rebuildable world snapshot/cache for Companion records, but is not the sole transaction journal.
- Critical lifecycle/transfer/death/escrow state transitions require a dedicated, versioned journal owned by the mod, with sequence numbers, checksums, explicit write/flush error handling, replay rules and conservative handling of truncated/corrupt tail records.
- A journal flush must report success/failure to the transaction coordinator. If it fails, do not perform the corresponding irreversible entity/drop/transfer side effect; remain in a safe pending state and surface an admin diagnostic.
- Snapshot compaction is allowed only after a snapshot has been written and independently validated. Never truncate the only recoverable journal copy merely because vanilla SavedData.save() returned.
- This improves recoverability but still does not create an atomic transaction across journal, SavedData, entity and chunk files. Keep AMBIGUOUS/escrow recovery and crash-injection tests.

Corroborating source mirrors:
- [Minecraft 1.20.1 DimensionDataStorage.java](https://github.com/Blackjack200/minecraft_client_1_20_1/blob/c129e3e3e6ca89a731d4cfc35bb606c6bd2cae2c/net/minecraft/world/level/storage/DimensionDataStorage.java)
- [Minecraft 1.20.1 SavedData.java](https://github.com/Blackjack200/minecraft_client_1_20_1/blob/c129e3e3e6ca89a731d4cfc35bb606c6bd2cae2c/net/minecraft/world/level/saveddata/SavedData.java)
- [Minecraft 1.20.1 NbtIo.java](https://github.com/Blackjack200/minecraft_client_1_20_1/blob/c129e3e3e6ca89a731d4cfc35bb606c6bd2cae2c/net/minecraft/nbt/NbtIo.java)
- [Independent 1.20.1 DimensionDataStorage.java mirror](https://github.com/0xFruzz/Extazyy-1.20.1/blob/59e64d4de4bc99fb5fb5e7149b8c866abb3b2b4b/src/main/java/net/minecraft/world/level/storage/DimensionDataStorage.java)
- [Independent 1.20.1 SavedData.java mirror](https://github.com/0xFruzz/Extazyy-1.20.1/blob/59e64d4de4bc99fb5fb5e7149b8c866abb3b2b4b/src/main/java/net/minecraft/world/level/saveddata/SavedData.java)
- [Independent 1.20.1 NbtIo.java mirror](https://github.com/0xFruzz/Extazyy-1.20.1/blob/59e64d4de4bc99fb5fb5e7149b8c866abb3b2b4b/src/main/java/src/main/java/net/minecraft/nbt/NbtIo.java)


## Repository compile probe

A non-production compile-only source probe now exists at
`src/test/java/com/konthaikoi/bodyguard/verification/ForgeApiCompileProbe.java`.
It references the target API signatures for:
- `DimensionDataStorage.save()`
- `SimpleChannel` registration and `NetworkEvent.Context.enqueueWork`
- `Level.hasChunkAt(BlockPos)` loaded-chunk query
- `EntityJoinLevelEvent` constructor, `getLevel()` and `loadedFromDisk()`
- Player login/logout/respawn/dimension-change event constructors and dimension accessors
- `LivingDeathEvent` constructor and cancellability
- `LivingDropsEvent` constructor and cancellability
- `LivingExperienceDropEvent` constructor and XP accessors

The GitHub Actions run for commit `fb51fbd1336b8e3f4f87e60c82838194cc313517` completed its **Build mod** step successfully, which includes compiling the Gradle test source set. This confirms these referenced signatures compile against the repository's configured Forge `1.20.1-47.4.5` dependency. It does not verify event dispatch ordering, persistence durability or gameplay behavior. The full workflow's dedicated-server smoke-test step was still running at the time this note was added.

Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50555269981

The expanded probe also compiles the `LivingDeathEvent`, `SimpleChannel`,
`NetworkEvent.Context.enqueueWork` and `Level.hasChunkAt(BlockPos)` signatures.
GitHub Actions run #70 for commit
`13bc06b0f24a9ef08527379fe5b61d3e750bcb82` completed successfully, confirming
the expanded test source compiles against the configured Forge 47.4.5 dependency
and the Dedicated Server launch smoke test passes. This still does not verify
runtime event ordering, journal crash consistency or lifecycle correctness.
Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50555673022

The compile probe is intentionally never invoked and contains no production gameplay logic. The latest successful workflow for commit `99ed29c004224e4ba7395813d46ad6dbba4ca144` is run #69; both the Build mod step (including test-source compilation) and Dedicated Server launch smoke test completed successfully. This confirms the compile-only probe against the configured Forge 47.4.5 dependency and a startup smoke test, not lifecycle/drop/crash correctness. Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50555382481


## Journal format harness (test-only)

A JDK-only executable reference harness exists at
`src/test/java/com/konthaikoi/bodyguard/verification/JournalFormatHarness.java`.
The Gradle `check` lifecycle runs it through `verifyJournalFormat`.

**Latest verified result: 14 checks passed.** GitHub Actions run #80 for commit
`b5a3109599aaed7164d4de688fc1b761fae638b5` completed successfully. Its job log
explicitly reports `JournalFormatHarness: 14 checks passed.`,
`BUILD SUCCESSFUL`, the Forge dedicated-server ready marker, and successful
artifact upload.
Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50557406911

The 14 checks cover:
- Record envelope encode/decode and CRC32C validation, including sequence,
  operation UUID, Companion UUID, expected revision and payload retention.
- Empty journal and valid zero-length payload acceptance.
- Exact maximum 1 MiB payload acceptance and oversized payload rejection.
- Partial first-record truncation at every byte boundary, including payload and
  checksum; byte-identical backup before truncation and forced truncation only
  to the last verified boundary.
- Partial header prefixes at every byte boundary from 1 through 59.
- Three contiguous records decoded in sequence with the full valid-byte
  boundary verified.
- Rejection of malformed unsigned payload lengths above the configured limit,
  including high-bit and all-bits-set values.
- Rejection of a complete record with a bad checksum, sequence gap, invalid
  magic, unsupported format version and unsupported record type.
- 128 fixed-seed payload-bit mutations that must be rejected by CRC32C.
- FileChannel force, temporary snapshot validation and atomic replacement.

**Evidence boundary:** this remains a test-only reference implementation of the
file format and selected filesystem primitives. It does not exercise a
production journal (none exists yet), Minecraft world storage, entity/chunk
persistence, event ordering, foreign mod listeners, actual process termination,
or Windows filesystem behavior. The seeded mutation probe changes payload bytes
only and is not general-purpose fuzzing. Passing these 14 checks is necessary
groundwork, not proof that the Companion journal is implemented or crash-safe.

The next Stage A gap is semantic validation for duplicate operation IDs,
followed by broader bounded property-based byte-stream fuzzing. The specification
already requires identical phase/payload for an allowed duplicate and treats
conflicting duplicates as corruption. After Stage A, design the production
storage abstraction and failure-injection tests; production writes remain gated
on architecture signoff.

## Source and evidence limits

1. The repository baseline above is the exact main-branch commit inspected for this matrix. The source audit found a small existing implementation, not the proposed full Companion system.
2. Forge documentation and JavaDocs establish API descriptions, not exact behavior of Forge 47.4.5 at runtime. Search results currently available for several event pages are for generic Forge 1.20.1 or earlier 47.1.0/47.2.x documentation. Do not relabel them as exact 47.4.5 source verification.
3. The prior GitHub Actions success proves that the configured Gradle build and Dedicated Server smoke-test workflow passed for its commit. It does not prove gameplay correctness, crash consistency, event ordering, permission security or drop safety.
4. No code implementation or gameplay behavior is approved by this matrix.

## Current decision

**Architecture signoff remains WITHHELD.** Next engineering gate is runtime verification of event ordering and journal crash behavior, then lifecycle/crash tests before implementing the broad feature set. Dedicated-server startup smoke testing is now green; it is not a substitute for lifecycle integration tests. Autonomous combat remains feature-gated until TargetPolicy is implemented and tested.


| Forge event API compile probe | ForgeEventApiProbeHarness forces javac to resolve lifecycle, chunk, player, death/drop, SavedData and packet-context signatures from the configured Forge 47.4.5 development classpath, then checks public method presence and @Cancelable metadata at runtime. CI #112 reports 20 exact-target API checks passed on both Windows and Ubuntu. | TEST-ONLY EXACT-TARGET API PROBE; CI #112 PASSED ON WINDOWS AND UBUNTU | A passing probe closes selected API-surface questions only. It does not prove event dispatch ordering, listener priority, packet authorization, SavedData durability, behavior with other mods, or lifecycle correctness. |


| Dedicated-server client-classloading source gate | `DedicatedServerClassloadingGateHarness` scanned all 14 production Java files in CI #115 on Windows and Ubuntu. Both logs confirm obvious client-only references are confined to the client package and the renderer subscriber is `Dist.CLIENT`. | TEST-ONLY STATIC SOURCE GATE; CI #115 PASSED ON WINDOWS AND UBUNTU | This catches common accidental references but cannot prove all transitive classloading paths. Dedicated-server startup smoke tests also passed; a full classloading audit remains open. |


| Dedicated-server classloading regression — CI #115 | Commit `5e373b1886d073d281e1122d33cf3ad566bad4c1` passed on Windows and Ubuntu. Both logs report `DedicatedServerClassloadingGateHarness: scanned 14 production Java files`; all six other verification harnesses passed and both Forge Dedicated Server startup smoke tests reached their ready markers. Ubuntu uploaded the mod artifact. | TEST-ONLY STATIC SOURCE GATE AND STARTUP SMOKE CONFIRMED | Static scanning plus startup does not prove every transitive client-classloading path or all server entry points. Full classloading review remains open. |
Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50590333275
