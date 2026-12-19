# BODYGUARD_COMPANION

Minecraft Forge 1.20.1 companion/bodyguard mod.

## Status
Phase 1 — owner identity and lifecycle foundation. The server-side entity/profile foundation is implemented, the Forge dedicated server startup smoke test passes, and a temporary vanilla player-model renderer is being added for client visibility.

This repository is separate from THE_LAST_TUTOR.

## Target environment
- Minecraft 1.20.1
- Forge 47.4.5
- Java 17
- ForgeGradle 6

GitHub Actions compiles the mod, launches a Forge dedicated server smoke test, and uploads the built JAR. The in-game player interaction still needs a client-side manual test. See `docs/ARCHITECTURE.md` for project boundaries.
