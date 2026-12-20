# BODYGUARD_COMPANION

A persistent player companion mod for Minecraft Forge 1.20.1.

## Tested environment

- Minecraft 1.20.1
- Forge 47.4.5
- Java 17
- ForgeGradle 6

## Available in 0.1.1

- Automatically creates one Companion profile when an eligible player first joins.
- Parks the loaded Companion entity when its owner disconnects and restores it when the owner joins again.
- Recreates the Companion projection after an owner dimension change while retaining the stable Companion UUID and advancing the entity generation.
- Searches for a safe nearby spawn position in already-loaded chunks. It does not intentionally force-load chunks for the spawn search.
- Supports FOLLOW_OWNER, FOLLOW_PLAYER, STAY_GUARD, WANDER, and PASSIVE modes.
- Stores the authoritative profile and behavior mode in server-side Overworld SavedData.
- Uses a server-side transaction journal and validated snapshot store for the current create/park/recreate lifecycle path.
- Uses entity NBT only for the stable Companion UUID and entity generation; mutable owner and behavior values are restored from the server-side profile.
- Includes a temporary vanilla humanoid renderer.

## Commands

```text
/bodyguard summon
/bodyguard mode follow
/bodyguard mode follow_player <player>
/bodyguard mode stay
/bodyguard mode wander
/bodyguard mode passive
/bodyguard status
```

The first eligible login creates the Companion automatically. /bodyguard summon is retained as a manual recovery/creation entry point when the player does not already have a profile.

## Install

1. Use Minecraft 1.20.1 with Forge 47.x. The CI build is tested against Forge 47.4.5.
2. Use Java 17.
3. Put bodyguard_companion-0.1.1.jar in the mods folder.
4. For a multiplayer server, install the mod on the server and on each client that joins it.
5. Test in a copied world first and keep a backup of any world with important builds.

## Validation

GitHub Actions runs the Gradle verification suite on Ubuntu and Windows, then launches a Forge Dedicated Server smoke test on both operating systems. The Ubuntu job builds and reobfuscates the JAR and uploads it as an artifact.

The CI checks cover the persistence primitives, snapshot codecs, selected Forge API surfaces, client/server source boundaries, and server startup. They are not a substitute for a full Minecraft client playtest or a dedicated lifecycle GameTest suite. Rendering, navigation, login/logout, and dimension travel should still receive an in-game test before using this mod in an important world.

## Development status

**This is an early playable baseline, not the complete planned companion experience.**

Not yet implemented: the full Companion GUI/Quick Menu, access roles and invitations, ownership transfer, inventory/equipment and food policies, death/drop recovery, personality and approved memory, relationship settings, and optional AI chat/provider configuration.

Autonomous attack and target-selection behavior is intentionally disabled. This build focuses on non-combat companionship and movement.

The production journal and snapshot store are currently integrated with a limited lifecycle path. Journal segments are retained; automated journal compaction and administrator resolution UI for ambiguous records are not yet implemented. File-channel force and atomic moves do not provide an absolute power-loss guarantee across Minecraft's separate world/entity files.

See [docs/ARCHITECTURE_V3_DRAFT.txt](docs/ARCHITECTURE_V3_DRAFT.txt), [docs/CUSTOMIZATION_LOCALIZATION_OPTIONAL_AI_SPEC.md](docs/CUSTOMIZATION_LOCALIZATION_OPTIONAL_AI_SPEC.md), and the verification documents in docs/ for the remaining architecture and test requirements. This repository is separate from THE_LAST_TUTOR and BotChat Studio.
