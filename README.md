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
- Persistent behavior modes: `FOLLOW_OWNER`, `FOLLOW_PLAYER`, `STAY_GUARD`, `WANDER`, and `PASSIVE`.
- Server-authoritative mode commands:
  - `/bodyguard summon`
  - `/bodyguard mode follow`
  - `/bodyguard mode follow_player <player>`
  - `/bodyguard mode stay`
  - `/bodyguard mode wander`
  - `/bodyguard mode passive`
  - `/bodyguard status`
- Profile-to-entity mode reconciliation when a companion entity is loaded.

## Validation
GitHub Actions runs all seven test-only verification harnesses and a Forge dedicated-server startup smoke test on both Ubuntu and Windows. The Ubuntu job also compiles and reobfuscates the mod JAR and uploads the artifact. These checks do not replace a manual Minecraft client test of rendering, commands, navigation, and mode changes; no full lifecycle GameTest suite exists yet.

## Development status
This is an early playable foundation, not the finished companion experience. Autonomous attack/target goals are currently disabled and are not registered. Any future target behavior remains gated on a reviewed server-side TargetPolicy. Relationship, inventory, needs, death/revival, AI chat, approval-based memory, constrained tasks, and the full GUI remain future work.

See `docs/ARCHITECTURE.md` for system boundaries and planned phases. This repository is separate from THE_LAST_TUTOR.
