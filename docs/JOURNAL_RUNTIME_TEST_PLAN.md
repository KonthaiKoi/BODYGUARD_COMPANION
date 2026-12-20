# Persistence Journal Runtime Verification Plan

**Status:** Test plan only; not implementation authorization.  
**Target:** Minecraft 1.20.1 / Forge 47.4.5 / Java 17.  
**Related:** `PERSISTENCE_JOURNAL_SPEC.md`, `V3_TECHNICAL_VERIFICATION_MATRIX.md`.

## 1. Purpose and boundaries

This plan defines the evidence required before the mod-owned persistence journal can be considered ready for production implementation. The current `JournalFormatHarness` is a test-only reference harness. It is not the production journal and does not read or write Minecraft world data.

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
2. **Forge compile probe:** compile-time confirmation that the exact target workspace exposes the required APIs.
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

**Latest verified harness result before this change: 16 checks passed.** CI
run #84, attempt 2, for commit
`b2b18cbff37616b6be297d0b1fefde3644e6b06a` explicitly reports
`JournalFormatHarness: 16 checks passed.`, `BUILD SUCCESSFUL`, the Forge
dedicated-server ready marker and successful artifact upload.
Run: https://github.com/KonthaiKoi/BODYGUARD_COMPANION/actions/runs/50559727786

The verified checks cover record encode/decode and CRC32C; sequence and
identity retention; empty and zero-length payloads; maximum and oversized
payloads; partial record truncation and backup-before-truncate; valid partial
header prefixes at every byte boundary 1–59; three contiguous records and
valid-byte boundary; malformed unsigned payload lengths; invalid
magic/version/type and sequence gaps; 128 fixed-seed payload checksum
mutations; forced temporary snapshot plus atomic replacement; duplicate
PREPARE operation IDs (identical payload accepted, conflicting payload
rejected); and rejection of a torn conflicting duplicate operation ID.

**Evidence boundary:** this is still a test-only reference harness. It does
not exercise a production journal, Minecraft world storage, entity/chunk
persistence, event ordering, foreign mod listeners, actual process termination,
or Windows filesystem behavior.

The next parser edge case is partial-header validation: arbitrary corrupted
bytes in a short final prefix must not be silently classified as a torn tail.
The scanner should validate all fixed header fields that are already present,
including the known sequence prefix and any available payload-length prefix.
A fixed-seed mutation test will cover 256 damaged partial-header prefixes.

The current reference encoder supports PREPARE only, so cross-phase duplicate
validation across all production record types remains a later integration
test.

Remaining Stage A work:
- broader bounded property-based/random byte-stream fuzzing beyond the
  targeted header-prefix and checksum mutation probes.

**Pass:** every malformed complete record fails closed; a partial final
header is eligible for backup-and-truncate only if its available bytes are a
valid prefix of the expected header; only a partial final record in the newest
segment is eligible for backup-and-truncate; no parser path allocates beyond
configured limits.

### Stage B — Append and force failure injection

Use an injectable `JournalStorage` abstraction with test-only fault points:
- before opening the segment;
- after opening but before any bytes are written;
- after a partial record write;
- after all bytes are written but before force;
- when force reports failure;
- during segment rotation;
- during close.

For each injected failure, assert:
- no associated world-side effect is invoked unless PREPARE force returned successfully;
- the operation remains pending/error or ambiguous as specified;
- the coordinator rejects conflicting subsequent mutations;
- diagnostics identify the operation ID and failure stage without exposing secrets;
- restart scanning either recovers the last complete record or quarantines corruption without guessing.

**Pass:** every failure point has a deterministic expected state and no test silently treats a failed force as a successful commit.

### Stage C — Snapshot and compaction

Test:
- valid snapshot load and covered-sequence handling;
- temporary snapshot write failure;
- truncated temporary snapshot;
- invalid checksum/schema;
- atomic move unsupported;
- replacement failure while preserving the previous snapshot;
- crash before replacement, immediately after replacement, and before old-segment cleanup;
- journal retention until the replacement snapshot is reopened and validated.

**Pass:** at every interruption point at least one validated snapshot plus the required journal segments remain available; compaction never deletes the only recoverable copy.

### Stage D — Process restart and replay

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
- Keep the current 128-case deterministic mutation probe bounded in the normal harness; add broader property-based fuzzing as a separate task with fixed seeds and execution limits.
- Run process-crash tests in a dedicated integration workflow using only temporary saves.
- Run Linux filesystem tests on every relevant change; run Windows tests before signoff and for storage-layer changes.
- Do not interpret a Linux atomic-move success as proof of Windows behavior.
- Preserve test logs and summaries even when a test fails.

## 7. Current gaps

The existing `JournalFormatHarness` is a reference implementation and currently encodes the PREPARE envelope type only. It scans concatenated records for sequence validation, but does not implement the production segment header, all record types, operation replay rules, a production storage abstraction, injected I/O failures, Minecraft server integration, or process-kill recovery. Its seeded mutation probe changes payload bytes only; it is not a general-purpose fuzzing framework.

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
