# Companion Persistence Journal Specification

**Status:** Partially implemented for the 0.1.1 non-combat lifecycle baseline; ownership transfer, inventory escrow and death/drop transaction integrations remain unimplemented.  
**Target:** Minecraft 1.20.1 / Forge 47.4.5 / Java 17.  
**Related:** docs/ARCHITECTURE_V3_DRAFT.txt, docs/V3_TECHNICAL_VERIFICATION_MATRIX.md.

## 1. Purpose and authority

The mod-owned journal is the transaction authority for lifecycle, ownership transfer, inventory escrow and death/drop decisions. Vanilla `SavedData` remains a rebuildable world snapshot/cache and query convenience; its save completion is never treated as a transaction commit acknowledgment.

The journal does not make entity/chunk storage and mod storage one atomic database. It provides a durable intent log, explicit write-result handling and conservative reconciliation after interrupted operations. No exactly-once guarantee is made across Minecraft's separate persistence files.

## 2. Storage layout

Store under a mod-owned directory within the active world save root:

```
data/bodyguard_companion/
  journal/
    segment-000000000001.log
    segment-000000000002.log
  snapshots/
    snapshot-current.dat
    snapshot-previous.dat
  quarantine/
    <timestamp>-<reason>/
```

- No secrets or API credentials are stored here.
- Only the logical server process may write these files.
- Exactly one server-thread coordinator owns journal mutation. Background AI/HTTP workers cannot write the journal.
- Resolve the save root through the supported Minecraft server path API; do not hardcode working-directory-relative paths.
- Create files only under the active world save root. Reject paths that escape the canonical root.

## 3. Record envelope

Each journal record is length-prefixed and checksummed:

| Field | Type | Meaning |
|---|---|---|
| Magic | 4 bytes | Fixed identifier `BGCJ` |
| Format version | unsigned 16-bit | Journal envelope version |
| Record type | unsigned 16-bit | PREPARE, PHASE_UPDATE, COMMIT, ABORT, RECOVERY_RESOLUTION |
| Sequence | unsigned 64-bit | Strictly increasing world-wide sequence |
| Operation ID | 128-bit UUID | Idempotency identity for the logical operation |
| Companion ID | 128-bit UUID | Stable Companion identity |
| Expected revision | unsigned 64-bit | Optimistic concurrency guard |
| Payload length | unsigned 32-bit | Bounded payload size |
| Payload | bytes | Versioned canonical NBT payload |
| Checksum | CRC32C | Covers envelope fields and payload |

Rules:
- Maximum payload size is 1 MiB in the initial implementation.
- Unknown mandatory format versions or record types quarantine the journal; do not guess.
- Sequence numbers must be contiguous. Duplicate operation IDs are allowed only when the phase and payload are identical; conflicting duplicates are corruption.
- Every record carries enough immutable policy/state to replay without reading mutable current configuration.
- Payload schemas have their own version and explicit migration functions.

## 4. Write protocol

1. Validate permission, record revision, current lifecycle state and configured policy on the server thread.
2. Allocate operation ID and next sequence.
3. Encode PREPARE with immutable before/after intent, generation, relevant owner UUID, policy snapshot and recovery data.
4. Append the complete record to the active segment using a single writer. Loop until the full ByteBuffer is written.
5. Call `FileChannel.force(true)`. A successful return is a flush acknowledgment for this process/OS path, not a universal power-loss guarantee.
6. Only after PREPARE flush succeeds may the coordinator perform the associated world side effect.
7. Revalidate operation ID, revision and policy at the commit boundary.
8. Append COMMIT (or ABORT) and force it.
9. Update the in-memory record and mark the SavedData snapshot dirty. Snapshot serialization is not the journal commit.

Failure behavior:
- PREPARE write/force failure: do not perform the side effect; keep the operation pending/error and report server diagnostics. Death special case: use the cancellable LivingDeathEvent pre-death hook to cancel death, restore a safe positive health value, pause Companion actions and retry only after persistence is healthy. If another listener interferes with cancellation, item/XP drop hooks must still fail closed and preserve the record-authoritative snapshot; never spawn a DropPlan without a durable PREPARE.
- Side effect fails: append ABORT if possible; otherwise leave PREPARE unresolved for reconciliation.
- COMMIT write/force failure after side effect: mark the operation AMBIGUOUS, stop subsequent conflicting operations and reconcile on restart. Never claim commit success.
- A successful PREPARE/COMMIT force does not create atomicity with entity/chunk writes. Recovery must still inspect world evidence.

## 5. Segment and torn-tail handling

- Segments rotate at a bounded size (initial target 8 MiB) and begin with a header containing format version and first sequence.
- Startup scans segments in sequence order and validates every record's framing, version, sequence and CRC32C.
- A partial final header or payload in the newest segment is treated as a torn tail. Preserve a byte-for-byte backup in quarantine before truncating to the last verified record boundary.
- A complete record with an invalid checksum, corruption in a non-final segment, sequence gap, or conflicting duplicate is not silently skipped. Quarantine the affected journal set and require administrator review.
- Never continue appending to a segment whose tail is not validated.
- A journal parse failure blocks Companion mutations that depend on the affected state. The server may still start with Companions parked/read-only if safe.

## 6. Replay and reconciliation

1. Load the last validated mod-owned snapshot, including its covered sequence.
2. Replay only complete, valid journal records with sequence greater than the snapshot sequence.
3. Rebuild records and pending operations deterministically. Replay must be idempotent by operation ID.
4. Reconcile runtime entity projections by stable Companion UUID and generation.
5. For a PREPARE without COMMIT, consult the operation-specific recovery policy:
   - creation: inspect matching UUID/generation entities; do not spawn a second entity blindly;
   - park/restore/dimension: inspect loaded entities and lifecycle record, then retire or restore through the single lifecycle service;
   - transfer: verify old/new owner and entity retirement; unresolved ownership becomes quarantined;
   - death/drop: preserve immutable snapshot in AMBIGUOUS escrow; no automatic replay.
6. A RECOVERY_RESOLUTION record is required for every administrator decision that changes an ambiguous outcome. Record actor UUID/console identity, timestamp/game-time, selected action and duplicate-risk acknowledgment.

No replay path may force-load chunks. Entity evidence in unloaded chunks is unknown, not proof of absence.

## 7. Snapshot and compaction

- The compaction snapshot is a separate mod-owned file, not the vanilla SavedData cache.
- Snapshot envelope includes magic, format/schema version, covered journal sequence, payload length and checksum.
- Write to a temporary file in the same directory; force the file; reopen and validate checksum/schema/sequence; then request atomic replacement.
- Keep the previous known-good snapshot until the new snapshot is validated after replacement.
- Retain journal segments until the snapshot covering their highest sequence is validated and directory metadata has been flushed where supported.
- If atomic move or required validation is unsupported/fails, skip compaction and retain journal segments. Never delete the only recoverable copy.
- File and directory durability varies by OS/filesystem/storage hardware. Report the actual guarantees; do not claim protection against every power-loss scenario.

## 8. Operation-specific minimum payloads

- CREATE: owner UUID, Companion UUID, policy snapshot, spawn request, generation, initial record revision.
- PARK/RESTORE/DIMENSION: source/destination dimension, entity UUID/generation, last known safe location, lifecycle state and expected revision.
- TRANSFER: old/new owner UUID, ownership policy snapshot, membership carryover decision, confirmation actor(s), old entity identity/generation.
- DEATH: deathTransactionState, applied drop policy, health/equipment/inventory snapshot, death cause category, death operation ID, drop plan ID, entity generation and escrow snapshot reference.
- DROP RESOLUTION: drop plan ID, admin actor, observed/replayed/unresolved choice, duplicate-risk acknowledgment and immutable snapshot reference.

## 9. Required tests before enabling production writes

- Append/force success and injected write/force failure before side effect.
- LivingDeathEvent PREPARE failure cancels death, restores safe positive health, pauses actions and produces no item/XP drops.
- Item and XP suppression are tested separately; XP path is verified to occur before LivingDropsEvent in the target source path.
- Foreign event listeners that cancel/uncancel death or inject drops cannot bypass the no-loss fallback.
- Crash after PREPARE force, before side effect.
- Crash after side effect, before COMMIT.
- Crash after COMMIT force, before SavedData snapshot.
- Partial header/payload at newest segment tail and backup-before-truncate.
- CRC mismatch, sequence gap, conflicting duplicate and unsupported schema quarantine.
- Idempotent replay of duplicate operation IDs.
- Snapshot temp-write, checksum failure, atomic-move unsupported, replacement success and compaction crash points.
- Journal read-only/quarantine mode prevents conflicting operations.
- Windows and Linux filesystem tests, including server shutdown and forced process termination.
- Dedicated-server startup and world migration with legacy entity NBT/SavedData fixtures.

Until these tests pass, lifecycle, transfer and death/drop transactions remain feature-gated. This specification is not authorization to implement the gameplay feature set.
