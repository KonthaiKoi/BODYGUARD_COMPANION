# BODYGUARD_COMPANION Architecture

**Target:** Minecraft 1.20.1 · Forge 47.4.5 · Java 17  
**Mod ID:** `bodyguard_companion` · **Java namespace:** `com.konthaikoi.bodyguard`  
**Current version:** `0.3.0`

## Naming rules
- `bodyguard_companion` is the only mod/resource namespace for `@Mod`, registry IDs, ResourceLocations, assets, data, translations, configs and network channel.
- `com.konthaikoi.bodyguard` is only the Java package namespace. Never derive resource IDs from package names.
- Keep both identifiers stable; renaming requires a migration plan.
- Packet IDs are append-only. Incompatible wire changes require a protocol increment.
- New SavedData/entity fields need defaults and backward-compatible migration tests.

## Authority boundaries
1. Server profile/lifecycle services own identity, owner, roles, modes, inventory persistence and lifecycle state.
2. `BodyguardEntity` is a server-authoritative runtime projection, never a Player/ServerPlayer.
3. AI Goals propose actions but cannot grant permissions or bypass policy.
4. `CombatTargetPolicy` is the single authority for defensive target acquisition, retention and redirection.
5. GUI/renderer are presentation layers; requests are validated on the server.
6. Optional integrations must be isolated and absent-mod safe.

## Combat (0.3.0)
- `CombatTargetPolicy` centralizes defensive eligibility.
- Only a live Mob already targeting the owner or Companion can be acquired. Nearby mobs do not become targets merely due to proximity.
- Players, allies, passive mode, dead entities, cross-level targets, and mobs no longer targeting the owner/Companion are rejected.
- `OwnerDefenseTargetGoal`, `CompanionMeleeAttackGoal`, and Forge `LivingChangeTargetEvent` redirection share this policy.
- This is a Forge-native baseline, not universal player-aggro compatibility. Mods that hard-code Player-only targeting require a dedicated tested adapter; never fake/subclass ServerPlayer.

## Optional mod compatibility
- Base compatibility uses public Forge/Minecraft Mob, LivingEntity, attribute, damage and target-change APIs.
- A mod-specific adapter must check `ModList.get().isLoaded(modid)` before referencing optional classes.
- Never globally scan or rewrite every entity's private AI goals.
- Unsupported custom mobs retain native behavior. Do not claim compatibility until tested with the exact mod/version.

## Locomotion and animation
- Server entity state is authoritative. Prefer vanilla synchronized pose, sprint, navigation, look and swing APIs when semantics match.
- Crouching must use a real server pose if hitbox/eye height changes; renderer-only crouch is cosmetic.
- Swimming uses vanilla water navigation/pose; never teleport out of water to simulate swimming.
- Head/body yaw updates must avoid jitter; attack animation uses the server-side swing API.
- Add typed locomotion intent only with a real consumer and tests for follow/work/combat/water. Do not add unused state or duplicate vanilla packets.

## Equipment and modded item safety
- Existing supported tools/armor remain on the validated equipment path.
- Never invoke `ItemStack#use` indiscriminately.
- Before automated use, validate server side, permission, slot bounds, stack state, lock state and behavior classification.
- Standard equipment/food use public Forge/Minecraft APIs. Status-effect foods require explicit opt-in.
- Unsupported modded weapons/gadgets stay inert; no adapter means no consumption and no crash.
- Optional adapters must be allow-listed and isolated.

## Lifecycle / anti-duplicate generation
- Identity is the profile UUID + active entity UUID + generation + owner UUID tuple.
- Create/restore runs on the logical server thread through lifecycle authority.
- Never create a second entity while a valid active UUID/generation exists in any loaded level.
- Only the recorded FULL chunk may be loaded for missing-entity reconciliation; do not radius-scan or force-load arbitrary regions.
- Recreate only after that exact chunk is loaded and the active UUID is confirmed absent. Unknown dimension/chunk means fail closed.
- Add a per-owner in-flight creation guard with cleanup in `finally`; never hold a global lock during chunk loads or disk I/O.
- Journal PREPARE/COMMIT ordering remains inside lifecycle service.

## Networking and threading
- Packet handlers enqueue work onto the server main thread.
- Validate sender, owner, role, distance, lifecycle state, payload length, enum values and request rate on the server.
- Keep packet IDs stable; increment protocol for incompatible wire changes.
- No blocking API calls, unbounded scans or disk work in packet handlers/server tick.
- Client-only classes must not load on dedicated servers.

## Version and artifact policy
- `gradle.properties:mod_version` is the single source of truth.
- The JAR filename is `bodyguard_companion-<mod_version>.jar`.
- Patch: bug fixes (0.3.1); minor: compatible features (0.4.0); major: breaking save/network changes (1.0.0) with migration notes.
- Never overwrite an older release. Verify JAR filename, manifest and embedded `mods.toml` version before sharing.
- CI artifact names must include version and commit SHA.

## Validation gates
A compile is not a gameplay pass. Run Gradle build/harnesses and dedicated-server smoke test; then test combat policy, client pose/yaw/swing/water, multiplayer sync, world upgrade and optional-mod absence/presence before claiming those features complete.
