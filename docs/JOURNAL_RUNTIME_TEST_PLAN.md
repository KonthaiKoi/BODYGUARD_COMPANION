# Persistence Journal Runtime Verification Plan

**Status:** Partially implemented. Production journal/snapshot storage and a limited lifecycle integration exist; remaining sections are acceptance criteria and are not proof of full persistence correctness.  
**Target:** Minecraft 1.20.1 / Forge 47.4.5 / Java 17.  
**Related:** `PERSISTENCE_JOURNAL_SPEC.md`, `V3_TECHNICAL_VERIFICATION_MATRIX.md`.

## 1. Purpose and boundaries

This plan distinguishes production storage components from their reference harnesses and lists the remaining evidence required for broader lifecycle use. CompanionJournal and CompanionSnapshotStore now exist as production storage classes and have dedicated temporary-directory test harnesses. JournalFormatHarness, JournalFailureInjectionHarness, JournalSnapshotCompactionHarness and JournalProcessRestartHarness remain reference/test-only harnesses and do not exercise the complete production lifecycle.

The first runtime-verification scope is deliberately limited to generic persistence and non-combat Companion records:
- journal framing, checksums, sequence and operation identity;
- append/force failure handling;
- snapshot validation and compaction safety;
- process restart and replay of generic lifecycle/ownership records;
- read-only/quarantine behavior after corruption;
- dedicated-server and integrated-server filesystem path handling.

This plan does not authorize autonomous combat, target selection, weapon handling, or other combat features. It also does not authorize production lifecycle/ownership side effects until architecture signoff.

## 2. Evidence levels

Every result must be labeled accurately:

1. **Unit/reference harness:** pure Java tests of the documented binary contract and filesystem primitives.
2. **Forge API compile probe:** compile-time and reflective confirmation that the resolved exact-target workspace exposes selected event types, methods and cancelability annotations. This does not prove event ordering.
3. **In-process integration test:** test the actual production journal implementation inside a controlled server test environment.
4. **Process-crash test:** terminate a separate test server process at a controlled transaction boundary, restart it, and inspect recovered state.
5. **Platform test:** repeat relevant filesystem tests on supported Windows and Linux environments.

A lower level never substitutes for a higher level. In particular, a successful Gradle build or Dedicated Server startup is not proof of journal durability or recovery correctness.

## 3. Preconditions before production journal tests

- Architecture V3 must receive explicit signoff before production journal writes are implemented.
- Production journal implementation must be isolated behind a single server-thread coordinator and an injectable storage interface.
- Tests must use a disposable temporary world/save directory, never a user's real world.
- Every test must record the commit SHA, Java version, OS/filesystem, test identifier and result.
- Fault injection must be deterministic and test-only. It must not be exposed as a normal server command or network packet.
- No test may force-load chunks or perform unrelated gameplay actions.
- A failed or ambiguous transaction must stop conflicting writes and preserve the previous recoverable snapshot.

## 4. Test stages and acceptance criteria

### Stage A — Format and parser hardening

**Latest verified harness result: 19 test groups passed.** CI run #90 for commit
`6d10ef08241594aac86f3a6a976d6e76f13e39e7` explicitly reports
`JournalFormatHarness: 19 test groups passed.`, `BUILD SUCCESSFUL`, the Forge
dedicated-server ready marker and successful artifact upload.

Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50563142593

The verified checks cover record encode/decode and CRC32C; sequence and
identity retention; empty and zero-length payloads; maximum and oversized
payloads; partial record truncation and backup-before-truncate; valid partial
header prefixes at every byte boundary 1–59; three contiguous records and
valid-byte boundary; malformed unsigned payload lengths; invalid
magic/version/type and sequence gaps; 128 fixed-seed payload checksum
mutations; forced temporary snapshot plus atomic replacement; duplicate
PREPARE operation IDs (identical payload accepted, conflicting payload
rejected); rejection of a torn conflicting duplicate operation ID; 256
fixed-seed mutations of partial header prefixes; and rejection of a torn
record whose sequence is not contiguous.

**Evidence boundary:** this is still a test-only reference harness. The harnesses execute on both Windows and Ubuntu in CI #107, including their temporary-file operations. They do not exercise a production journal, Minecraft world storage, entity/chunk persistence, event ordering, foreign mod listeners, actual process termination of a server, or production filesystem durability on either OS.

Additional bounded fuzz evidence in CI #90: 512 fixed-seed byte-stream trials exercise generated records and payloads with truncation, mutation and random suffix variations. Record UUIDs are generated from the same seeded random source, so the complete test input is deterministic. This remains a bounded regression probe, not an exhaustive or general-purpose property-based fuzzing framework.

Remaining Stage A work:
- broader property-based/random byte-stream fuzzing beyond the current 512-trial bounded deterministic probe.

**Pass:** every malformed complete record fails closed; a partial final
header is eligible for backup-and-truncate only if its available bytes are a
valid prefix of the expected header; only a partial final record in the newest
segment is eligible for backup-and-truncate; no parser path allocates beyond
configured limits; and a torn record with a sequence gap is rejected.

### Stage B — Append and force failure injection

A test-only `JournalFailureInjectionHarness` currently models coordinator/storage ordering with fake in-memory storage. CI run #90 reports `JournalFailureInjectionHarness: 8 scenarios passed.` The seven injected failure points are segment rotation, before open, after open, partial write, before force, force failure and close failure; one success-control scenario checks that the side effect occurs only after the complete storage sequence succeeds.

Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50563142593

**Evidence boundary:** this harness is a contract simulation only. It does not exercise production journal code, real file I/O, actual `FileChannel.force` durability, Minecraft server side effects, process termination/restart, or platform-specific filesystem behavior. Therefore Stage B production evidence is still pending; the eight passing scenarios do not complete Stage B.

Next required work after architecture signoff: implement the production journal behind the injectable storage boundary, then repeat these cases against temporary real files and controlled server-side transaction hooks.

**Pass:** every failure point has a deterministic expected state and no test silently treats a failed force as a successful commit.

### Stage C — Snapshot and compaction

**Latest verified test-only harness result: 10 scenarios passed.** CI run #92
for commit `84e0ed9c9f58f9335fd3897ccdb00c5517814e43` reports
`JournalSnapshotCompactionHarness: 10 scenarios passed.`, alongside the
19 Stage A test groups, 8 Stage B model scenarios, successful Gradle build,
Forge dedicated-server ready marker and artifact upload.

Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50563891199

The temporary-file harness checks failures before temp write, partial temp
write, truncated temp snapshot, invalid checksum, unsupported atomic move,
replacement failure and simulated interruption before replacement; it also
checks interruption after replacement but before cleanup, successful
replacement/validation/cleanup ordering, and rejection of invalid/truncated
snapshots. Each pre-replacement failure verifies that the old snapshot remains
byte-identical and the journal remains present. The post-replacement
interruption verifies that the new snapshot can be reopened and the journal
is retained until validation.

**Evidence boundary:** this is a test-only temporary-file simulation, not the
production journal or Minecraft world save path. CI #107 executes the harness
on both Windows and Ubuntu, so its reference temp-file operations are exercised
on both platforms. It does not kill a separate server process, test actual
power-loss behavior, prove filesystem metadata durability, or exercise
production snapshot schemas or the production save path. Atomic move unsupported
is verified as a fail-closed interruption; no fallback replacement strategy
is claimed. Therefore Stage C production evidence remains
pending, and the harness result alone does not complete Stage C.

After architecture signoff, repeat the interruption matrix against the
production snapshot/compaction implementation using disposable real save
directories and controlled process-restart tests.

**Pass:** at every interruption point at least one validated snapshot plus the
required journal segments remain available; compaction never deletes the only
recoverable copy.

### Stage D — Required production process restart and replay matrix

Use a disposable test server process and generic records only (for example CREATE_INTENT, PARK_INTENT, OWNER_TRANSFER_INTENT, COMMIT and ABORT). The production record types may use the final schema names.

Crash points:
1. before PREPARE append;
2. during PREPARE append;
3. after PREPARE force, before side effect;
4. after a simulated side effect, before COMMIT append;
5. during COMMIT append;
6. after COMMIT force, before snapshot update;
7. during snapshot replacement;
8. after validated snapshot replacement, before journal segment cleanup.

For each restart:
- compare journal replay with the expected state table;
- prove replay by operation ID is idempotent;
- verify unresolved PREPARE becomes a pending reconciliation item, not a blind repeated side effect;
- verify AMBIGUOUS operations block conflicting mutations;
- verify no duplicate active record/entity is created by a retry;
- verify unloaded chunks are treated as unknown and are never force-loaded by recovery.

**Pass:** every crash point has a documented recovery result, and repeated restarts converge to the same state without duplicate side effects.

### Stage D — Process restart and replay

**Latest verified test-only harness result: 8 separate-process scenarios passed in CI #107** for commit `da6c8b6b5942c8b60bb04e5dd8911b9e3ccbd67e`. The workflow logs report `JournalProcessRestartHarness: 8 separate-process crash/restart scenarios passed.`, and all other verification harnesses passed on both operating systems.

Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50588518934

The new `JournalProcessRestartHarness` starts separate child JVMs and terminates each
at a controlled transaction boundary using a test-only hard halt. It uses
only disposable temporary directories and generic PREPARE/COMMIT text records;
it does not load Minecraft, modify a world, or call production lifecycle code.

The eight implemented test-only crash boundaries are: before PREPARE;
during a deliberately incomplete PREPARE append; after PREPARE is forced;
after a simulated side-effect marker is forced but before COMMIT; during a
deliberately incomplete COMMIT append; after COMMIT is forced; after a
temporary snapshot has been written but before its atomic replacement; and
after a validated snapshot has been atomically replaced but before journal
cleanup. A separate recovery JVM is started twice for every case. The harness
checks stable recovery classification (NO_OPERATION, PENDING_RECONCILIATION,
AMBIGUOUS_RECONCILIATION, or COMMITTED), side-effect marker stability, and
snapshot/journal retention at the two replacement boundaries.

**Evidence boundary:** this is a process-level reference simulation, not a
production journal, Minecraft server restart, production side effect, or
power-loss test. Its newline-delimited records and simple snapshot text are
intentionally simpler than the specified binary envelope and production
snapshot schema. The PREPARE and COMMIT append cases create controlled
unterminated suffixes; they do not interrupt an operating-system write at an
arbitrary byte boundary. The snapshot-replacement interruption is injected
after staging the temporary file but before the atomic move; the harness does
not simulate interruption inside the filesystem's atomic rename operation.
It does not validate production record schemas, filesystem metadata
durability, production filesystem behavior on Windows or Linux, or real server
reconciliation. CI #107 does confirm that this reference harness itself passes
on both operating systems. A passing result
is not Stage D production completion; production evidence remains pending
architecture signoff.

### Stage E — Lifecycle and ownership integration

Only after Stages A–D pass and architecture signoff is granted:
- create record before entity insertion and reconcile the entity projection by stable Companion UUID/generation;
- owner logout parks or preserves the record without losing it;
- owner login restores at most one active entity;
- duplicate entity/generation evidence is quarantined or reconciled by the specified policy;
- transfer is two-step, revision-checked, journaled before retiring the old projection, and never leaves two active entities;
- former-owner access follows the default revocation policy;
- unauthorized/stale packet requests do not mutate state;
- server restart between each transfer phase produces a deterministic, reviewable state.

No combat, target, damage, or weapon behavior is included in these tests.

**Pass:** lifecycle and transfer behavior matches the signed architecture under normal operation, duplicate events, restart and injected failures.

## 5. Required test artifacts

For each CI run, retain:
- commit SHA and workflow run URL;
- machine-readable test summary (test ID, result, failure point);
- journal bytes for failed cases, with test-generated UUIDs only;
- snapshot and quarantine directory listing;
- server log excerpt around the failure point;
- recovery-state summary before and after restart.

Do not upload real world saves, player-identifying data, API keys, or other secrets as artifacts.

## 6. CI and platform strategy

- Keep the fast pure-Java harness in the normal Gradle `check` task.
- Keep deterministic mutation and the 512-trial fixed-seed byte-stream probe bounded in the normal harness; add broader property-based fuzzing as a separate task with fixed seeds and execution limits.
- Run process-crash tests in a dedicated integration workflow using only temporary saves.
- Run Linux filesystem tests on every relevant change; run Windows tests before signoff and for storage-layer changes.
- Do not interpret a Linux atomic-move success as proof of Windows behavior.
- Preserve test logs and summaries even when a test fails.

### Cross-platform test-only evidence — CI #99

CI run #99 for commit `623f9169b3954fcc489459a341a45b5eaa367f03`
completed successfully on 2026-12-20:
https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50586537832

The Windows `gradle check --no-daemon` job reports:
- JournalFailureInjectionHarness: 8 scenarios passed.
- JournalFormatHarness: 19 test groups passed.
- JournalProcessRestartHarness: 8 separate-process crash/restart scenarios passed.
- JournalSnapshotCompactionHarness: 10 scenarios passed.
- BUILD SUCCESSFUL.

The Ubuntu job also completed Gradle build, all four journal harnesses,
Forge Dedicated Server ready-marker smoke test, and artifact upload.

**Evidence boundary:** these remain test-only harnesses. Windows/Linux CI does
not prove production journal durability, Minecraft world-save transactions,
real power-loss behavior, event ordering, or lifecycle correctness. The
production journal remains unimplemented and architecture signoff remains
withheld.

### CI #100 — source-level target/attack gate and five-task cross-platform verification

CI run #100 for commit `ed6e656eea57ae0861ecdc9080274707c8d75f23`
completed successfully on 2026-12-20:
https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50586917580

Both Ubuntu and Windows completed all five Gradle JavaExec verification tasks:
- JournalFailureInjectionHarness: 8 scenarios passed.
- JournalFormatHarness: 19 test groups passed.
- JournalProcessRestartHarness: 8 separate-process crash/restart scenarios passed.
- JournalSnapshotCompactionHarness: 10 scenarios passed.
- NonCombatBehaviorGateHarness: scanned all production Java sources and found
  no autonomous target/attack goal registration.

The Ubuntu job also passed the Forge Dedicated Server ready-marker smoke test
and artifact upload. Workflow jobs now have bounded 15-minute timeouts.

**Evidence boundary:** the additional target/attack guard is a static source
scan, not a runtime behavior test. All persistence harnesses remain test-only;
the production journal and Minecraft lifecycle integration are not implemented.
No architecture signoff is implied.

### CI #101 — full-source gate and bounded CI jobs

CI run #101 for commit `c045580d03e13e2b2506e75b31c19cd4fd3f7a46`
completed successfully on 2026-12-20:
https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50587176403

Both Windows and Ubuntu passed all five verification tasks. The
NonCombatBehaviorGateHarness scanned 14 production Java files and found no
autonomous attack/target goal registration. Ubuntu also passed the dedicated
server ready-marker smoke test and uploaded the mod artifact. Both CI jobs
now have 15-minute job timeouts.

The Windows job in this run performed the cross-platform file/JVM harness
checks only. A separate Windows dedicated-server startup step has been added
in the next workflow revision and will not be considered verified until its
own CI result is successful.

### CI #102 — dedicated-server startup on both operating systems

CI run #102 for commit `c3948cd3a6d47456ad951bbc64d85ae0de16c1c0`
completed successfully on 2026-12-20:
https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50587364962

Both Windows and Ubuntu passed all five test-only verification tasks:
- JournalFailureInjectionHarness: 8 scenarios passed.
- JournalFormatHarness: 19 test groups passed.
- JournalProcessRestartHarness: 8 separate-process crash/restart scenarios passed.
- JournalSnapshotCompactionHarness: 10 scenarios passed.
- NonCombatBehaviorGateHarness: scanned all 14 production Java files and passed.

Both operating systems also launched the Forge Dedicated Server to its ready
marker. The Ubuntu job built/reobfuscated the mod JAR and uploaded the artifact.

**Evidence boundary:** this proves build/startup smoke coverage on both OSes,
not full client-class absence, world lifecycle correctness, production journal
durability, power-loss recovery, or integrated gameplay behavior. The server
smoke tests use disposable run directories and do not load player worlds.

### CI #103 — clean cross-platform smoke-test setup

CI run #103 for commit `24192481a73fd4957ed9f514568838214f358009`
completed successfully on 2026-12-20:
https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50587740174

Both Ubuntu and Windows passed all five test-only verification tasks and
reached the Forge Dedicated Server ready marker. Ubuntu also built the
reobfuscated mod JAR and uploaded the artifact. The run setup now writes a
minimal disposable `server.properties` file before server startup; the
previous first-boot `NoSuchFileException: server.properties` log noise is
absent from both successful smoke tests.

The Windows Gradle cache post-step still emits a non-fatal cache path warning;
the Windows job and overall workflow conclude successfully. This warning
affects cache saving only and is not a test failure.

**Evidence boundary:** same as CI #102. Harnesses remain test-only; server
ready markers do not prove full lifecycle correctness, production journal
durability, event ordering, or power-loss recovery.

### CI #107 — latest process-restart verification

CI run #107 for commit `da6c8b6b5942c8b60bb04e5dd8911b9e3ccbd67e`
completed successfully on 2026-12-20:
https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50588518934

Both Windows and Ubuntu passed:
- JournalFailureInjectionHarness: 8 scenarios.
- JournalFormatHarness: 19 test groups.
- JournalProcessRestartHarness: 8 separate-process crash/restart scenarios.
- JournalSnapshotCompactionHarness: 10 scenarios.
- NonCombatBehaviorGateHarness: all 14 production Java files scanned.

Both systems reached the Forge Dedicated Server ready marker. Ubuntu also
built/reobfuscated and uploaded the mod artifact.

### CI #106 — bounded child JVM execution

CI run #106 for commit `d68c86a268c7ea3d588c95185e2924756fd95015`
completed successfully on 2026-12-20:
https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50588289274

The process-restart harness now bounds each child JVM to 30 seconds, forcibly
terminates a hung child, captures its output to a temporary log file, and
cleans up the log after the process exits. This prevents a broken child scenario
from hanging the entire harness indefinitely.

Both Windows and Ubuntu passed all five verification tasks. Both also reached
the Forge Dedicated Server ready marker; Ubuntu uploaded the artifact.

**Evidence boundary:** the timeout is a harness liveness guard, not an extra
crash scenario. The process-restart cases remain reference simulations, not
production journal/world-save recovery tests.

## 7. Current gaps

The existing `JournalFormatHarness` is a reference implementation and currently encodes the PREPARE envelope type only. It scans concatenated records for sequence validation, but does not implement the production segment header, all record types, operation replay rules, a production storage abstraction, Minecraft server integration, or process-kill recovery. Its deterministic mutation and 512-trial byte-stream probes are targeted and bounded; they are not a general-purpose fuzzing framework. The new `JournalFailureInjectionHarness` is also test-only and uses fake in-memory storage; it does not test real I/O or production journal failure handling. The `JournalSnapshotCompactionHarness` uses disposable temporary files to model snapshot replacement ordering, but it does not exercise the production save path, separate-process crashes, power loss, or Windows filesystem behavior.

The current CI Dedicated Server step proves only that Forge reaches its ready marker. It does not exercise journal recovery. These gaps must remain visible in the verification matrix until corresponding tests exist and pass.

## 8. Signoff checklist

- [ ] Stage A parser hardening complete.
- [ ] Stage B append/force failure matrix complete.
- [ ] Stage C snapshot/compaction interruption matrix complete.
- [ ] Stage D process restart/replay matrix complete.
- [ ] Windows and Linux storage tests complete.
- [ ] Exact Forge 47.4.5 workspace/API verification complete.
- [ ] Stage E lifecycle/ownership integration complete.
- [ ] Dedicated-server classloading and save-path tests complete.
- [ ] Verification matrix updated with links to reproducible CI evidence.
- [ ] Final architecture review and explicit signoff recorded.

Until every applicable item is evidenced, architecture signoff remains withheld and production lifecycle/ownership persistence remains disabled.


### Forge API compile probe — exact-target surface only

The test-only `ForgeEventApiProbeHarness` is wired into `gradle check`. It
forces javac to resolve the selected Forge 1.20.1 event signatures from the
project's configured Forge 47.4.5 development dependency and reflectively
checks the public methods and `@Cancelable` annotations. It covers entity join,
chunk load, player login/logout/respawn/dimension change, living death, item
drops and XP drops.

**Evidence boundary:** a passing probe confirms selected types, method
signatures and cancelability metadata exist in the resolved compile/runtime
classpath. It does not prove that the published Forge 47.4.5 binary is
byte-for-byte identical to the dated public source snapshot, establish event
ordering or listener priority, or replace in-process Forge integration tests.


### Dedicated-server classloading source gate

The test-only `DedicatedServerClassloadingGateHarness` is wired into
`gradle check`. CI #115 for commit `5e373b1886d073d281e1122d33cf3ad566bad4c1`
passed on Windows and Ubuntu; both logs report that it scanned all 14
production Java files and found obvious client-only API references confined
to the client package, with renderer registration restricted to `Dist.CLIENT`.
Both Dedicated Server startup smoke tests also reached their ready markers.

Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50590333275

It scans all production Java sources for obvious `net.minecraft.client`,
`net.minecraftforge.client` and `com.mojang.blaze3d` references outside the
client package, rejects direct common-code references to the renderer, and
verifies the renderer subscriber is restricted to `Dist.CLIENT`.

**Evidence boundary:** this is a static source regression guard. It does not
prove every transitive classloading path or runtime behavior; CI's separate
Forge Dedicated Server startup smoke test remains required, and a complete
classloading audit is still open.
