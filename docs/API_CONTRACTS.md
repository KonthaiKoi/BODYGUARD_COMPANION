# BODYGUARD_COMPANION API Contracts

**Target:** Forge 1.20.1 / Java 17 · **Version:** 0.3.0 · **Network protocol:** 1

## Stable identifiers
| Purpose | Canonical value |
|---|---|
| Mod/resource namespace | `bodyguard_companion` |
| Java package | `com.konthaikoi.bodyguard` |
| Main channel | `bodyguard_companion:main` |
| Version source | `gradle.properties:mod_version` |

## CombatTargetPolicy — Implemented
Package: `com.konthaikoi.bodyguard.combat`

`evaluateDefensiveTarget(BodyguardEntity, LivingEntity)` is the only goal-side decision point. It permits a live, non-allied Mob in the same ServerLevel only when that Mob already targets the owner or Companion and mode is not PASSIVE. Players and non-Mob targets are rejected.

`findDefenderFor(ServerPlayer, Mob)` is the event-side redirect check. Forge supplies the proposed owner target before the mob necessarily commits it; therefore this method validates owner identity, level, distance, line of sight, alliance and mode without relying on `Mob#getTarget()` already being updated.

No persisted enemy/ignore list exists in 0.3.0. Do not claim Owner > Friends/Ignore > Enemies > Hostiles until those lists, persistence, GUI, packet authorization and migration tests exist.

## ModAggroBridge — Planned
Suggested SPI: `supports(Mob)` and `onThreatRedirect(Mob, ServerPlayer, BodyguardEntity)`. Register only after checking optional mod ID and use documented public APIs. No optional adapter ships in 0.3.0. Unsupported mobs keep native behavior.

## LocomotionIntent / pose sync — Planned
Suggested immutable intent: `LocomotionIntent(boolean sprint, boolean crouch, double stopDistance, boolean allowSwim, boolean faceTarget)`. Apply on server only. Prefer vanilla `setSprinting`, `setPose(Pose.CROUCHING)`, navigation, look control and swing. Vanilla-synchronized state must not be duplicated in custom packets. Add typed intent only with a real consumer and client playtests.

## ModItemUseAdapter / Item Lock Check — Planned
Suggested SPI: `canHandle(ItemStack)` and `tryUse(LivingEntity, InteractionHand, ItemStack)`. Validate server/permission/slot/stack/lock; classify standard equipment or food; dispatch only to one allow-listed adapter; if unsupported, keep item inert. Never call arbitrary `ItemStack#use`. Slot lock persistence and adapter registry are not implemented in 0.3.0.

## Lifecycle generation lock
Identity tuple: profile UUID, active entity UUID, generation, owner UUID. All mutation goes through lifecycle service on server thread. Same-owner reentrant creation must share/reject one in-flight transaction. Reconcile only the recorded chunk; unknown dimension/chunk means fail closed. Future implementation should use per-owner in-flight state with `finally` cleanup, not a global lock around chunk loading or I/O.

## Existing packet IDs
| ID | Packet | Direction |
|---:|---|---|
| 0 | `CompanionActionPacket` | client → server |
| 1 | `CompanionSearchResultPacket` | server → client |

IDs remain unchanged in 0.3.0. Append new IDs; never recycle. Increment protocol for incompatible encoding/semantics.

## Planned config keys (not registered in 0.3.0)
- `combat.enable_owner_defense` (true)
- `combat.redirect_owner_target` (true)
- `combat.defense_radius` (12; bounded 4..32)
- `items.allow_modded_adapters` (false)
- `items.allow_status_effect_food` (false)

Do not read these keys until a Forge config spec is registered.

## Implementation tasks and acceptance
### P0 Combat policy unification — implemented
- [x] Shared policy used by target acquisition, melee retention and owner-threat redirect.
- [x] Reject passive, allied, unsupported and unrelated targets.
- [x] Add source regression harness.

### P1 Lifecycle concurrency hardening
- [ ] Add per-owner in-flight generation guard and server-thread assertions.
- Acceptance: 50 repeated summon/login requests yield exactly one entity UUID/generation; two owners initialize independently; failed creation always releases the guard.

### P2 Locomotion
- [ ] Typed intent consumer; crouch only for a defined gameplay case.
- [ ] Verify vanilla water navigation, swim pose, head/body yaw interpolation and swing animation.
- Acceptance: follow/work/combat/water playtest has no pose mismatch, head jitter or stuck animation.

### P3 Item lock and adapters
- [ ] Persist server-owned slot locks and expose owner-authorized GUI controls.
- [ ] Standard classifier; adapter registry; safe fallback.
- Acceptance: locked slots reject forged requests; unsupported modded weapons/staves neither crash nor consume; vanilla tools continue working.

### P4 Optional mod aggro
- [ ] ModList-gated adapter registration and exact-version tests.
- Acceptance: base-only server loads cleanly; optional adapter absent is harmless; compatibility claims match tested mob versions.

### P5 Release pipeline
- [x] Bump next artifact to 0.3.0.
- [ ] CI artifact naming and embedded version verification.
- Acceptance: unique filename per version, manifest/mods.toml match project version.
