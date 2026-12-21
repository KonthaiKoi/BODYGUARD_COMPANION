# BODYGUARD_COMPANION API Contracts

**Target:** Forge 1.20.1 / Java 17 · **Documentation revision:** 0.3.1 · **Current network protocol:** 1

> This document separates existing contracts from proposed Hub contracts. A proposal is not implemented merely because it appears here.

## Stable identifiers

| Purpose | Canonical value |
|---|---|
| Mod/resource namespace | `bodyguard_companion` |
| Java package | `com.konthaikoi.bodyguard` |
| Main channel | `bodyguard_companion:main` |
| Version source | `gradle.properties:mod_version` |

## Existing contracts

### CombatTargetPolicy — Implemented in 0.3.0

Package: `com.konthaikoi.bodyguard.combat`

`evaluateDefensiveTarget(BodyguardEntity, LivingEntity)` permits a live, non-allied Mob in the same ServerLevel only when that Mob already targets the owner or Companion and mode is not PASSIVE. Players and non-Mob targets are rejected.

`findDefenderFor(ServerPlayer, Mob)` is the event-side redirect check. Forge supplies the proposed owner target before the mob necessarily commits it; therefore this method validates owner identity, level, distance, line of sight, alliance and mode without relying on `Mob#getTarget()` already being updated.

No persisted enemy/ignore list exists in 0.3.0.

### Existing roles

`com.konthaikoi.bodyguard.data.CompanionRole` defines OWNER, MANAGER, MEMBER and VIEWER. Existing helper methods are coarse-grained; new Hub actions must use explicit per-action authorization and must not assume the enum alone implements the full matrix.

### Existing packets

| ID | Packet | Direction |
|---:|---|---|
| 0 | `CompanionActionPacket` | C2S |
| 1 | `CompanionSearchResultPacket` | S2C |

ID 0 currently carries a bounded action string (32 chars) and value string (128 chars), then resolves a live entity and delegates authorization to lifecycle service. New Hub contracts should migrate to typed payloads; do not silently reinterpret existing action strings.

## Proposed GUI Hub API (not implemented)

### Screen and view models

- `HubSnapshot`: profileId, entityId, generation, revision, viewerRole, health, maxHealth, armor, dimensionId, ownerDistance, currentMode, currentWorkOrder, workStatus, activeEffectsSummary, warnings and section data.
- `HubSection`: OVERVIEW, ORDERS, BEHAVIOR_COMBAT, GEAR_STORAGE, WAYPOINTS, APPEARANCE, PARTY, INTEGRATIONS, SETTINGS.
- `QuickAction`: FOLLOW, STAY, COME, SHIELD_ME, SNEAK_SYNC, EMERGENCY_STOP, RECALL, OPEN_HUB.
- Search is local filtering of server-provided allowed setting metadata; it is not a command interpreter.

### Logical profile records

#### Loadouts and pickup filters

```text
LoadoutPreset {
  UUID presetId;
  String displayName;                 // <= 32 chars
  Map<EquipmentSlot, ItemStackRef> equipment;
  Map<String, ResourceLocation> preferredTools; // optional tag preference
  int schemaVersion;
}
PickupFilter {
  FilterMode mode;                    // ALLOWLIST | BLACKLIST
  Set<ResourceLocation> itemIds;      // bounded, deduplicated
  Set<TagKey<Item>> itemTags;         // optional; serialize tag IDs, not Java objects
}
InventoryPolicy {
  BitSet lockedSlots;                 // indices bounded to Companion inventory
  Map<UUID, LoadoutPreset> presets;
  PickupFilter pickupFilter;
}
```

Rules: only Companion-owned inventory is a source; no silent partial loadout application; slot locks apply to GUI, automation, sort and loadout. The server validates every item/slot and commits a fully validated plan.

#### Waypoints

```text
Waypoint {
  UUID id;
  String label;                       // <= 32 chars
  ResourceLocation dimension;
  BlockPos position;
  WaypointKind kind;                  // HOME | MINE | PORTAL | DEATH | CUSTOM
  UUID createdBy;
}
```

Bound waypoint count and validate world border/dimension. Initial version supports CRUD and same-dimension loaded-area navigation only. No forced chunk loads or cross-dimension travel.

#### Combat

```text
CombatSettings {
  CombatStance stance;                // PASSIVE | DEFENSIVE | GUARD | AGGRESSIVE
  int retreatHealthPercent;           // clamp 5..80
  int guardRadius;                    // clamp to server-defined range
  Map<ResourceLocation, TargetRule> targetRules;
}
TargetRule = NEVER_ATTACK | FORCE_HOSTILE | DEFAULT;
```

Precedence: hard safety checks (owner/party/allies/tamed protections) and NEVER_ATTACK cannot be overridden; then explicit rule; then stance-specific default policy. Unknown IDs default to DEFAULT. GUARD and AGGRESSIVE must remain unavailable until their policy is implemented and tested. Retreat threshold is display-only until an actual retreat/recovery consumer exists.

#### Integration matrix

```text
IntegrationCapability {
  ResourceLocation modId;
  String detectedVersion;
  String adapterId;                   // absent for generic
  String adapterVersion;
  Set<Capability> capabilities;       // AGGRO_BRIDGE, ITEM_USE, CLAIM_CHECK,
                                      // DYNAMIC_LIGHT, POSE_SYNC
  IntegrationStatus status;           // SUPPORTED | GENERIC | DISABLED
  String reason;
  boolean serverOperatorLocked;
}
IntegrationOverride {
  ResourceLocation modId;
  Set<Capability> enabledCapabilities;
  Set<ResourceLocation> allowedItemIds;
  Set<ResourceLocation> neverAttackEntityIds;
}
```

SUPPORTED requires an exact tested adapter/version. GENERIC means vanilla/Forge behavior only. DISABLED means absent, unsafe, incompatible or operator-disabled. Unknown claim permission fails closed.

## Proposed packet contracts (reserved; not registered)

Existing IDs 0 and 1 are immutable. Proposed append-only IDs for the next protocol revision:

| ID | Packet | Direction | Payload outline |
|---:|---|---|---|
| 2 | HubSnapshotS2C | S2C | profile/entity UUID, generation, revision, viewer role, allowed sections |
| 3 | HubActionRequestC2S | C2S | request nonce, action enum, typed bounded payload |
| 4 | HubActionResultS2C | S2C | nonce, accepted flag, reason enum, resulting revision |
| 5 | HubSnapshotDeltaS2C | S2C | base revision, new revision, changed allowed sections |
| 6 | RegistryPageRequestC2S | C2S | registry kind, query <= 64 chars, cursor/page size |
| 7 | RegistryPageS2C | S2C | entries <= 64, next cursor, hasMore |
| 8 | IntegrationMatrixS2C | S2C | server-detected mod IDs/versions/capabilities/status |
| 9 | QuickActionRequestC2S | C2S | action enum + nonce; same action service as Hub |
| 10 | PartyActionRequestC2S | C2S | invite/revoke/role/transfer intent + nonce |
| 11 | WaypointActionRequestC2S | C2S | CRUD/assign intent + bounded waypoint payload |
| 12 | InventoryPolicyRequestC2S | C2S | filter/lock/loadout intent + bounded payload |

Protocol 2 is not active until packet implementation begins. Increment the channel protocol when adding incompatible packet encoding/semantics. Do not register placeholder packets simply to reserve numeric IDs.

### Snapshot and replay rules

- Server owns monotonically increasing profile revision.
- Client applies a delta only when `baseRevision == localRevision`; otherwise it requests a full snapshot.
- Every mutating request carries a random request nonce. Server deduplicates recent nonces per sender/profile for a bounded time window.
- Result packets echo nonce and reason code. Never accept client-supplied role, owner UUID, entity UUID as sole authority or revision.
- Snapshot payloads include only sections visible to that viewer.

## Permission matrix (target for new Hub actions)

| Capability | OWNER | MANAGER | MEMBER | VIEWER |
|---|---:|---:|---:|---:|
| View permitted status/party roster | Yes | Yes | Yes | Yes |
| Follow/come/stay/quick actions | Yes | Yes | Limited | No |
| Start/stop assigned work | Yes | Yes | Limited | No |
| Loadouts, filters, slot locks | Yes | Yes | No | No |
| Combat rules and target exceptions | Yes | Yes | No | No |
| Waypoint CRUD | Yes | Yes | Own-created only if enabled | No |
| Appearance/presets | Yes | Yes | No | No |
| Invite/revoke/change roles | Yes | No | No | No |
| Transfer ownership/disband | Yes, two-step | No | No | No |
| Integration overrides | Owner only if server policy permits | Same policy | No | No |

The server operator can restrict these further. The current code's existing role checks remain authoritative until each new action is implemented with this explicit matrix. Every packet rechecks role at execution time.

## Optional integration SPIs (planned)

### ModAggroBridge

Suggested methods: `supports(Mob)`, `describeThreat(Mob)`, `redirectThreat(Mob, ServerPlayer, BodyguardEntity)`. Adapter may only provide documented integration behavior; central CombatTargetPolicy still decides. Never create/fake ServerPlayer or globally rewrite private AI goals.

### ModItemUseAdapter

Suggested methods: `supports(ItemStack)`, `classify(ItemStack)`, `tryUse(BodyguardEntity, InteractionHand, ItemStack)`. Only registered allow-listed adapters run. Validate server, role, slot, stack, lock, cooldown and result. Unsupported items remain inert and are not consumed. Never call arbitrary `ItemStack#use`.

### ClaimProtectionBridge

Suggested method: `Optional<Boolean> canModify(ServerPlayer owner, Level level, BlockPos pos, ActionKind action)`. TRUE permits, FALSE denies, EMPTY means unknown and fails closed for world modification.

## Config schema (proposed; not registered)

Separate server-authoritative config from per-world profile data and client presentation preferences.

- Server config: feature kill-switches, max waypoint count, maximum list sizes, request rate limits, supported adapter allow-list, operator locks, safe default stance.
- Profile data: player-selected stance, retreat threshold, target rules, filters, loadouts, waypoints and per-mod overrides.
- Client config: keybind, wheel slot order, HUD visibility, local search text and cosmetic preview only.

Suggested server defaults:

```toml
[hub]
enabled = true
max_waypoints = 32
max_filter_entries = 128
max_loadouts = 8
max_registry_page_size = 64
request_cooldown_ticks = 4

[combat]
default_stance = "DEFENSIVE"
allow_guard_stance = false
allow_aggressive_stance = false
default_retreat_health_percent = 30
max_guard_radius = 24

[integrations]
allow_optional_adapters = false
unknown_claim_permission = "DENY"
allow_modded_item_use = false
```

Do not read these values until a Forge config spec is actually registered. Enforce bounds in both config loading and request validation.

## Existing implementation roadmap

### P0 — Existing baseline / preserve
- [x] Existing management GUI, bounded action packet, gear container and role model.
- [x] Shared defensive CombatTargetPolicy used by acquisition, melee retention and owner-threat redirect.

### P1 — Hub shell and snapshot
- [ ] Screen tab refactor and snapshot/revision model.
- [ ] Search over visible settings and Quick Action Wheel using existing safe actions.
- Acceptance: dedicated server, reconnect, no optimistic authoritative mutation.

### P2 — Combat/movement settings
- [ ] PASSIVE/DEFENSIVE UI; GUARD/AGGRESSIVE gated off.
- [ ] Retreat consumer and target exception registry.
- [ ] Formation/sneak/sprint/fall-safe movement consumers.

### P3 — Inventory policy
- [ ] Pickup filters, loadout presets, slot locks, durability alerts.
- [ ] Transactional apply and rollback on invalid/missing items.

### P4 — Waypoints and party dashboard
- [ ] Waypoint persistence and same-dimension loaded-area navigation.
- [ ] Explicit permission checks and two-step ownership transfer UX.

### P5 — Integration Center and optional adapters
- [ ] Server mod matrix with truthful GENERIC/DISABLED/SUPPORTED states.
- [ ] ModAggroBridge, ModItemUseAdapter, ClaimProtectionBridge pilots with exact-version tests.

### P6 — Lifecycle concurrency hardening
- [ ] Per-owner in-flight generation guard and server-thread assertions.
- Acceptance: repeated summon/login requests yield one active entity UUID/generation; owners initialize independently; failure releases guard.

### P7 — Locomotion and release validation
- [ ] Pose/swing/water/navigation playtests, protocol tests, artifact version verification.
- Acceptance: compile + harness + dedicated server smoke + real client playtest before release claims.

## Acceptance checklist for every C2S request

- [ ] Sender obtained only from network context.
- [ ] Profile/entity resolved from server-owned mapping.
- [ ] Role checked at execution time for the exact action.
- [ ] Payload lengths, list counts, enum and registry IDs validated.
- [ ] Numeric bounds, dimension, distance and lifecycle state validated.
- [ ] Request rate/nonce replay checked.
- [ ] No arbitrary chunk loads, reflection or optional-class linkage.
- [ ] Accepted/rejected result returned with authoritative revision.
- [ ] Unauthorized/malformed requests have no side effects.
