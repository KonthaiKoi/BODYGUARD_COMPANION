# BODYGUARD_COMPANION Architecture

**Target:** Minecraft 1.20.1 · Forge 47.4.5 · Java 17  
**Mod ID:** `bodyguard_companion` · **Java namespace:** `com.konthaikoi.bodyguard`  
**Documentation contract revision:** `0.3.1` (GUI Hub design; not all described features are implemented)

## 1. Naming, compatibility and migration rules

- `bodyguard_companion` is the only mod/resource namespace for `@Mod`, registry IDs, ResourceLocations, assets, data, translations, configs and network channel.
- `com.konthaikoi.bodyguard` is only the Java package namespace. Never derive resource IDs from package names.
- Keep both identifiers stable. Renaming requires a migration plan.
- Packet IDs are append-only. Incompatible wire changes require a protocol increment.
- New SavedData/entity fields need defaults and backward-compatible migration tests.
- `gradle.properties:mod_version` is the single build version source. A documentation-only design revision does not imply that its JAR contains the proposed GUI features.

## 2. Authority boundaries (non-negotiable)

1. Server profile/lifecycle services own identity, owner, roles, modes, inventory persistence, waypoints, work orders, combat rules and integration settings.
2. `BodyguardEntity` is a server-authoritative runtime projection, never a Player/ServerPlayer.
3. AI Goals propose actions but cannot grant permissions or bypass policy.
4. GUI, radial wheel, HUD and renderer are presentation/input layers only.
5. A client request is an untrusted intention, never a state update. The server resolves the target profile, authenticates sender, checks role, validates values and performs the mutation.
6. The server sends a fresh snapshot after accepted mutations. Clients never optimistically persist authoritative settings.
7. Optional integrations must be isolated, absent-mod safe and disabled by default until tested.

## 3. Companion Hub GUI and Quick Action Wheel

### 3.1 Information architecture

Use one full-screen Hub with a persistent compact header (companion name, health, dimension, owner, connection/authority indicator), global search and a left-side category rail. Search filters settings/actions within permitted categories; it must not reveal hidden member data or bypass permissions.

| Tab | Main content | Scope |
|---|---|---|
| Overview | HP, armor, current mode/task, distance, dimension, effects, warnings, recall | Live snapshot |
| Orders | Follow/stay/come, work queue, area size, pause/resume/cancel | Action requests |
| Behavior & Combat | Stance, retreat threshold, target exceptions, formation, sneak/sprint/fall safety | Server profile |
| Gear & Storage | Equipment, storage, filters, loadouts, durability, sort/deposit | Server inventory |
| Waypoints | Saved POIs, labels, dimension, coordinates, guard/recall/travel actions | Server profile |
| Appearance | Existing name/skin controls, supported cosmetics, idle pose selection | Profile + client-local preview |
| Party | Members, invitations, roles, revoke, two-step ownership transfer | Owner/manager policy |
| Integrations | Detected server mods, support status, adapter capabilities and safe toggles | Server capability snapshot |
| Settings | Presets, notifications, permissions, per-feature safety defaults | Server profile |

Do not put a full map, entity registry browser or every per-mod option on the first screen. Use subpanels, pagination and progressive disclosure. Tooltips explain consequences, authority and whether a setting is experimental. Presets are named bundles of existing settings, not opaque hidden behavior.

### 3.2 Quick Action Wheel

One configurable key opens a small radial overlay; it must close immediately after a selection and never pause a multiplayer server. Default eight slots:

- Follow
- Stay / Guard position
- Come to owner
- Shield Me (defensive stance request; not a promise to taunt every modded mob)
- Crouch sync toggle
- Emergency Stop (stop work/exploration and clear queued orders)
- Recall (safe, server-validated recall)
- Open Companion Hub

Wheel slots are client keybind preferences; selected actions are ordinary authenticated C2S requests. No radial action is privileged merely because it came from a hotkey.

## 4. Server-owned data model

Use versioned, bounded profile data. UUIDs identify players and companions; ResourceLocation strings identify items, blocks, entities, dimensions and mods. Never persist display names as identity keys.

### 4.1 Proposed profile schema

The following is a logical schema, not a claim that these fields are already registered or serialized:

```json
{
  "schema_version": 2,
  "combat": {
    "stance": "DEFENSIVE",
    "retreat_health_percent": 30,
    "exceptions": {
      "minecraft:villager": "NEVER_ATTACK",
      "minecraft:iron_golem": "NEVER_ATTACK"
    }
  },
  "inventory": {
    "pickup_filter": { "mode": "BLACKLIST", "items": ["minecraft:rotten_flesh"] },
    "slot_locks": [],
    "loadouts": {
      "Mining": { "mainhand": "minecraft:iron_pickaxe", "offhand": "minecraft:torch" }
    }
  },
  "movement": {
    "formation": "BEHIND",
    "sync_sneak": false,
    "sync_sprint": true,
    "max_safe_drop_blocks": 3
  },
  "waypoints": [],
  "integration_overrides": {}
}
```

Migration: absent fields use safe defaults; unknown enum values fall back to the safest behavior; unknown item/entity/mod IDs remain inert data and must not crash load. Clamp all numeric fields on load and on packet receipt.

### 4.2 Loadout presets and inventory filters

- `LoadoutPreset`: stable preset ID, display name, equipment-slot map, optional preferred tool tags, schema version.
- Equipment slots are explicit allow-listed slots: main hand, offhand and four armor slots. A loadout may only draw from the Companion's own inventory, not the owner's inventory or nearby containers.
- Applying a loadout is one server transaction: validate role, resolve every item, validate slot compatibility, compute a complete plan, then apply. If a required item is missing, return a structured result; do not partially equip silently.
- `PickupFilter`: mode `ALLOWLIST` or `BLACKLIST`, bounded set of item registry IDs and optional tag rules. Default is current behavior/no additional filter.
- `slot_locks` are server-owned slot indices, bounded to actual Companion inventory slots. A locked slot cannot be changed by GUI, automation, sort or loadout unless the owner explicitly unlocks it.
- Smart deposit into chests is a later feature: require claim/build permission checks, bounded chest discovery, deterministic item routing and a dry-run preview. Never scan/load arbitrary chunks or move items into an untrusted container.

### 4.3 Waypoints

`Waypoint`: UUID, short label, dimension ResourceLocation, BlockPos, category (HOME/MINE/PORTAL/DEATH/CUSTOM), created-by UUID and optional color. Limit count per profile and label length. Validate world border and dimension availability.

Saving a waypoint is safe and immediate. Guard-at-waypoint is a local navigation task only after pathing tests. Cross-dimension travel, portal use and remote chunk loading are explicitly out of MVP. If dimension differs or the destination is unloaded/unreachable, report why and do not force-load.

### 4.4 Combat rules

Supported stance semantics:

- `PASSIVE`: never acquire a combat target.
- `DEFENSIVE`: retaliate only against eligible hostile mobs already targeting owner or Companion. This is the existing 0.3.0 baseline.
- `GUARD`: engage eligible threats inside a configured guard radius around the protected anchor. Requires a separate tested policy; not equivalent to defensive mode.
- `AGGRESSIVE`: only engage explicit Enemy entries and eligible threats. Never interpret “all entities nearby” as hostile.

`retreat_health_percent` is a bounded threshold (suggested 5–80). Retreat means stop pursuing, navigate toward owner/guard anchor and use only explicitly allowed recovery items. Do not guarantee healing or potion use until item classification and tests exist.

Target exceptions are tri-state with precedence: `NEVER_ATTACK` > `FORCE_HOSTILE` > `DEFAULT`. The UI registry search is a server-provided, paginated list of registered entity types, not arbitrary client text. Default unknown/custom entity types to `DEFAULT`; optional adapters may refine behavior but may not override NEVER_ATTACK. Owner, party members, tamed entities and allied entities remain protected by hard safety checks regardless of the exception list.

## 5. Mod Compatibility & Sync Center

### 5.1 Capability matrix

The server is authoritative for detected mods and capabilities. Show:
- `SUPPORTED`: exact mod/version adapter is installed and has passed its declared tests.
- `GENERIC`: Forge/Minecraft generic behavior only; special AI/item/claim behavior is not guaranteed.
- `DISABLED`: integration is unavailable, unsafe, incompatible or explicitly disabled.

Never label a mod Supported based only on `ModList.isLoaded`. Capability records include mod ID, detected version, adapter ID/version, capability flags, status, reason and whether the server operator disabled it.

### 5.2 Adapter boundaries

- `ModAggroBridge`: optional, server-side SPI for documented threat/aggro behavior. It cannot fabricate Player entities or bypass combat policy.
- `ModItemUseAdapter`: optional, allow-listed handler for a specific item family and supported action. It must return handled/not-handled and a bounded result; no arbitrary reflective invocation of item use.
- Claim/protection integration: fail closed. If permission is unknown, cancel Gather/Build/Light placement rather than assuming access.
- Dynamic lighting, shader and animation mods are primarily client presentation integrations. The server exposes capability/state; client adapters may render effects but cannot alter authoritative entity state.
- Every adapter checks mod presence before linking optional classes. Prefer separate integration packages/source sets and no hard dependency on optional mods.
- Per-mod toggles are server config/profile overrides. Client UI can request a change only if the role and server policy allow it.

## 6. Network contracts and permission enforcement

All packet handlers enqueue work onto the logical server thread. Every C2S handler must:
1. Resolve the sender from the network context; never accept a claimed sender UUID.
2. Resolve the Companion/profile from server-owned identity; never trust client-supplied owner or role.
3. Check that the sender is an authorized party member and that the requested action is allowed for their current role.
4. Validate distance where the action is local, dimension, alive/active state, payload size, enum/registry IDs, numeric bounds and request rate.
5. Apply mutation through a service; send an authoritative result/snapshot.
6. Log/reject malformed or unauthorized requests without mutating state.

The existing packet IDs remain unchanged: ID 0 `CompanionActionPacket` (C2S) and ID 1 `CompanionSearchResultPacket` (S2C). New IDs are append-only and reserved as follows in the next protocol revision; do not reuse IDs if a draft packet is later removed.

| Proposed ID | Packet | Direction | Purpose |
|---:|---|---|---|
| 2 | `HubSnapshotS2C` | S2C | Initial/full authoritative profile + live status |
| 3 | `HubActionRequestC2S` | C2S | Typed action enum + bounded typed payload |
| 4 | `HubActionResultS2C` | S2C | Accepted/rejected, reason code, request nonce |
| 5 | `HubSnapshotDeltaS2C` | S2C | Versioned changed sections only |
| 6 | `RegistryPageRequestC2S` | C2S | Search registered entity/item IDs |
| 7 | `RegistryPageS2C` | S2C | Bounded page + cursor + total/hasMore |
| 8 | `IntegrationMatrixS2C` | S2C | Detected mods and server-approved capabilities |
| 9 | `QuickActionRequestC2S` | C2S | Same server action service as Hub, wheel source is informational |
| 10 | `PartyActionRequestC2S` | C2S | Invite/revoke/role/transfer intent |
| 11 | `WaypointActionRequestC2S` | C2S | Add/update/delete/assign waypoint |
| 12 | `InventoryPolicyRequestC2S` | C2S | Filter/lock/loadout intent |

Protocol 2 should be introduced only when the first new packet is implemented. Keep protocol 1 handlers and IDs 0/1 compatible during migration if the channel can support it; otherwise bump protocol and document the required matching client/server update.

### 6.1 Permission matrix for proposed Hub actions

| Action | OWNER | MANAGER | MEMBER | VIEWER |
|---|---:|---:|---:|---:|
| View status and allowed snapshots | Yes | Yes | Yes | Yes |
| Follow/come/stay/quick actions | Yes | Yes | Limited | No |
| Start/stop assigned work | Yes | Yes | Limited | No |
| Edit loadouts, filters, slot locks | Yes | Yes | No | No |
| Edit combat rules / target exceptions | Yes | Yes | No | No |
| Add/edit/delete waypoints | Yes | Yes | Own-created only (optional policy) | No |
| Change appearance / presets | Yes | Yes | No | No |
| View party roster | Yes | Yes | Yes | Yes |
| Invite/revoke/change roles | Yes | No by default | No | No |
| Transfer ownership / disband | Yes (two-step confirm) | No | No | No |
| Change integration overrides | Owner only when server policy permits; server operator may lock all overrides | Same policy | No | No |

The existing `CompanionRole` enum exposes OWNER/MANAGER/MEMBER/VIEWER and coarse helpers; the fine-grained matrix above is the target policy for new Hub actions, not proof that every row is already enforced. Preserve stricter existing checks until each new permission is implemented and tested. Server operator config may further restrict all roles.

### 6.2 Snapshot model

A snapshot carries profile UUID, entity UUID, generation, monotonically increasing revision, server tick/time marker, viewer role and section payloads. Include only sections the viewer may see. Deltas apply only when their base revision matches; otherwise client requests a full snapshot. Never let a stale client delta overwrite newer server state.

## 7. Implementation sequence / MVP slices

### Slice 0 — Preserve current baseline (immediate)
- Keep current GUI, action packet, inventory menu, roles, lifecycle and combat behavior intact.
- Add contract docs and tests for defaults, role matrix and packet bounds.
- No new adapter dependency.

### Slice 1 — Hub shell + snapshot (Forge-native, first playable slice)
- Refactor current screen into tab navigation and a server-sent overview snapshot.
- Add global search over local known settings/actions only.
- Add Quick Action Wheel for existing actions only (follow/stay/come/passive/stop/open GUI).
- Add typed result feedback and revision numbers. Do not expose controls whose service is not implemented.
- Acceptance: single-player and dedicated-server UI open/close, reconnect snapshot, no client-authoritative mutation.

### Slice 2 — Basic profile controls (Forge-native)
- Stance PASSIVE/DEFENSIVE first; GUARD/AGGRESSIVE remain disabled until their policy exists.
- Retreat threshold UI may be hidden until retreat behavior exists.
- Formation, sneak/sprint sync and fall limit only after server movement consumer and playtests.
- Add profile migration and role matrix tests.

### Slice 3 — Inventory QoL (Forge-native, bounded)
- Pickup allow/deny filter; loadout presets; slot locks; durability warnings.
- Apply loadout transactionally from Companion inventory only.
- Smart chest deposit is separate and waits for claim checks and dry-run UX.
- No automatic repair unless a real repair material/recipe policy is implemented.

### Slice 4 — Waypoints and local navigation (Forge-native, limited)
- Persist waypoint CRUD, list/search, guard-at-loaded-position.
- Only same-dimension, already-loaded destinations for initial navigation.
- No cross-dimensional travel, force-load or minimap dependency.

### Slice 5 — Party UX (Forge-native)
- Party dashboard over existing role/invite model.
- Owner-only two-step transfer; nonce/expiry prevents stale confirmation.
- Fine-grained permissions are checked server-side for every packet.

### Slice 6 — Integration Center (generic Forge baseline)
- Enumerate server mods and show GENERIC/DISABLED accurately.
- Show adapter capability records only from registered adapters.
- Claim checks fail closed when no integration can confirm permission.

### Slice 7 — Optional adapter pilots (requires exact mod/version playtests)
- One MobAggro adapter and one ItemUse adapter at a time.
- Test absent/present mod, dedicated server, multiplayer, crash-free unload/start, and fallback behavior.
- Do not enable by default until tests pass.

### Deferred / research
- Full minimap, remote POI travel, cross-dimensional portals, automatic chest logistics, arbitrary entity threat forcing, mod-specific potion/gadget use, dynamic-lighting/animation bridges, blueprint rollback and broad world editing.
- These require additional UX, permission, grief-protection, performance and recovery design. Blueprint rollback is not promised unless every block change can be journaled and safely restored.

## 8. Existing implementation status (0.3.0 code baseline)

Implemented: existing management GUI tabs, server-authorized action handling, gear container, roles/invitations, owner transfer, work orders, bounded work radius, exploration search, inventory sort, and centralized defensive combat policy.

Not implemented by this design revision: new Hub shell/search, radial wheel, loadout/filter/slot locks, waypoints, four combat stances, retreat, target exception registry, mod matrix/adapters, new packet IDs, blueprint preview/undo and advanced rescue behaviors.

## 9. Validation gates

A compile is not a gameplay pass. Run Gradle build/harnesses and dedicated-server smoke test; then test GUI state, role spoofing, stale snapshots, reconnect, multiplayer sync, inventory rollback, world upgrade and optional-mod absence/presence. For every packet test malformed IDs, oversized strings/lists, invalid enums, replayed nonce, wrong dimension, unauthorized role and rapid requests.
