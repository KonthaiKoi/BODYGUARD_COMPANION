# BODYGUARD_COMPANION

Minecraft Forge 1.20.1 companion/bodyguard mod.

## Target environment
- Minecraft 1.20.1
- Forge 47.4.5
- Java 17
- ForgeGradle 6

## Current implementation
- Server-side companion creation and persistent owner identity.
- Persistent companion profile and entity generation metadata.
- Temporary vanilla humanoid renderer.
- Owner-follow behavior.
- Persistent behavior modes: `FOLLOW_OWNER` and `STAY_GUARD`.
- Server-authoritative mode commands:
  - `/bodyguard summon`
  - `/bodyguard mode follow`
  - `/bodyguard mode stay`
  - `/bodyguard status`
- Profile-to-entity mode reconciliation when a companion entity is loaded.

## Validation
GitHub Actions compiles and reobfuscates the mod JAR, then launches a Forge dedicated server smoke test and uploads the artifact. This verifies compilation and server startup; it does not replace a manual Minecraft client test of rendering, commands, navigation, and mode changes.

## Development status
This is an early playable foundation, not the finished companion experience. Combat/target policy, relationship, inventory, needs, death/revival, AI chat, approval-based memory, constrained tasks, and the full GUI remain future work.

See `docs/ARCHITECTURE.md` for system boundaries and planned phases. This repository is separate from THE_LAST_TUTOR.
