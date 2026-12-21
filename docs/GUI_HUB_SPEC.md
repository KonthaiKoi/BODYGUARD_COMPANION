# GUI Hub & Mod Sync — Implementation Handoff

**For:** Claude / implementation engineer  
**Target:** Forge 1.20.1 · Java 17 · Bodyguard Companion  
**Status:** Design specification only (0.3.1 docs revision)

## Build order

Implement one vertical slice at a time. Each slice must compile, pass existing harnesses and dedicated-server smoke tests before the next begins. Do not replace the existing GUI wholesale in one risky commit.

### Slice A — Hub shell
1. Keep existing action services and current screen functional.
2. Add tab model and navigation shell: Overview, Orders, Behavior & Combat, Gear & Storage, Waypoints, Appearance, Party, Integrations, Settings.
3. Populate Overview from a server snapshot. Until snapshot exists, show only existing synchronized values and label unavailable fields as unavailable.
4. Add a global search that filters visible controls; it must not create arbitrary command strings.
5. Preserve keyboard focus behavior and existing inventory menu.

**Done when:** screen opens/closes on integrated and dedicated server, no client-only class loads on server, and all existing controls still work.

### Slice B — Typed action and result
1. Introduce typed action enum and bounded payload records without changing the semantics of packet ID 0.
2. Route old and new actions into the same lifecycle/service authorization methods.
3. Add nonce + result reason + profile revision for new requests.
4. Reject invalid enum, registry ID, oversize list, stale generation and duplicate nonce.
5. Add a full snapshot refresh path when client revision is stale.

**Done when:** forged sender/owner/role values cannot mutate state and every accepted request results in server-authoritative UI state.

### Slice C — Quick Action Wheel
Use the existing safe actions first: Follow, Stay, Come, Passive, Emergency Stop, Open Hub. Add Shield Me only as a friendly alias for the implemented defensive action; do not claim guaranteed taunt/aggro redirection. Hotkey and radial layout are client preferences; action execution remains server-authorized.

### Slice D — Inventory policies
Implement PickupFilter, then SlotLocks, then LoadoutPreset. Each is a separate migration and test. Loadouts must be planned and validated completely before changing slots. Sort, automation and GUI must all respect slot locks. Smart chest deposit is not part of this slice.

### Slice E — Waypoints
Start with save/list/rename/delete. Add guard-at-waypoint only for same-dimension loaded positions. No cross-dimensional travel or force-loading.

### Slice F — Integration Center
First list server mod IDs and versions with GENERIC/DISABLED status. Add SUPPORTED only after an exact-version adapter has automated tests and manual playtest. Claim permission unknown = deny world-changing work.

## Explicit non-goals for first delivery

- No full minimap or radar scanning of arbitrary world regions.
- No scanning hidden chests/ores/loot through walls.
- No arbitrary mod item activation.
- No guaranteed aggro/taunt for custom mobs.
- No auto-repair without a defined repair recipe/material policy.
- No blueprint rollback until every edit has a reversible journal.
- No cross-dimensional portal navigation.
- No force-loaded chunks.
- No pretending planned settings are functional toggles.

## Test matrix

| Test | Expected |
|---|---|
| Owner / Manager / Member / Viewer | Each action follows explicit permission matrix |
| Packet with forged owner UUID | Rejected; no mutation |
| Packet with invalid enum / long string / huge list | Rejected safely |
| Replay same nonce | Applied at most once |
| Client reconnect / stale revision | Full snapshot replaces stale local state |
| Dedicated server | No client class linkage crash |
| Optional mod absent | Base mod loads normally |
| Optional mod present but unsupported version | Status GENERIC or DISABLED, never SUPPORTED |
| Claim integration returns unknown | Gather/Build/Light placement denied |
| Loadout missing one requested item | No partial equipment mutation |
| Locked inventory slot | GUI, sort and automation all preserve it |
| Destination in unloaded chunk / other dimension | No forced load; explain unavailable |

## Handoff rule

Before starting a slice, inspect the actual source files and current packet registration. Update API_CONTRACTS.md when the contract changes. Mark a feature implemented only after code, tests and the acceptance criteria pass. Keep old saves readable and bump the mod version for every new downloadable artifact.
