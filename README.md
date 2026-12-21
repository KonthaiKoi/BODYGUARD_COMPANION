# BODYGUARD_COMPANION

A persistent, customizable player companion mod for Minecraft Java Edition 1.20.1 with Forge 47.4.5 and Java 17.

## Current playable feature set

Documentation/contract revision: **0.3.1** adds the proposed GUI Hub and Mod Sync architecture. The new Hub shell, radial wheel, filters, loadouts, waypoints and optional adapters are design work, not yet part of the playable feature set. See `docs/GUI_HUB_SPEC.md`.

Current development version: **0.3.1**. The artifact name follows `bodyguard_companion-<version>.jar`; bump `mod_version` for every new downloadable build.

- Creates exactly one owner-bound Companion profile automatically when each eligible player first joins; one player's Companion is never shared as another player's Companion.
- Keeps the Companion active while its owner is online; parks it on logout and restores it on login.
- Recreates the Companion after dimension changes while retaining its persistent identity.
- A Companion death is permanent for that generation. It creates a permanent corpse record and physical world handle; right-clicking the body opens an owner-only recovery GUI and never revives the dead generation. If the physical handle cannot be placed or used, the owner can use `/bodyguard corpse list` and `/bodyguard corpse recover <corpse_uuid>`.
- A player can craft one Bodyguard Hiring Contract (2 paper, 1 iron ingot, 1 emerald) and use it after their Companion dies to hire exactly one replacement. The contract is not consumed if the player already has a living Companion or has no dead Companion profile.
- Automatically creates the owner's Companion when the owner first joins a world. Initial spawn and whistle recall place the Companion directly at the owner's current position without scanning terrain or waiting for a nearby safe spot.
- Supports FOLLOW_OWNER, FOLLOW_PLAYER, STAY_GUARD, WANDER, and PASSIVE movement modes. Owners can adjust follow distance from 3 to 12 blocks in the GUI. In every non-PASSIVE mode, the Companion defends its owner and itself against hostile Monster entities only when those creatures are already targeting the owner or Companion. It ignores neutral/passive creatures, hostile mobs targeting unrelated entities, and all players. A dedicated melee goal takes priority over following and work while defending; `CombatTargetPolicy` centrally gates target acquisition, melee retention, and owner-threat redirection; PASSIVE disables combat.
- Uses low-priority idle gaze goals so the Companion looks toward nearby players and occasionally looks around when no higher-priority task is controlling its attention; follow behavior still looks toward its current follow target.
- Work tasks are managed from the in-game GUI: gather wood, mine stone, mine ores, harvest mature vanilla crops, Forge-tagged compatible modded crops, and the upper segments of sugar cane, cactus, and bamboo. Compatible modded crops with an integer `age`, `growth`, or `stage` property are harvested only at their maximum value. The Companion can replant supported vanilla or modded `IPlantable` crops when a matching seed is in its own storage and the soil accepts it. Work respects the `mobGriefing` game rule.
- Persists the Companion display name and skin-source profile in server-owned profile data and lifecycle snapshots.
- Lets the owner rename the Companion, reset its name, copy the owner's own online skin, select another online player's skin, or use a local 64×64 PNG skin. Local skins are stored per client under `config/bodyguard_companion/skins` and are never uploaded to the server.
- Lets the owner heal an injured Companion by right-clicking it with an edible item; the item is consumed only when health is actually restored. Creative players do not consume food.
- Supports confirmed ownership transfer to an online player in the same dimension who does not already have a Companion profile. The sender receives a new personal Companion after the transfer; the transferred Companion keeps its identity and customization.
- Lets the primary owner invite up to 24 players with explicit Manager, Member, or Viewer roles. Invitations are bound to player UUIDs, expire, require recipient acceptance, and can be revoked or changed by the primary owner. Inventory access is restricted to the Owner and Managers; Members have a small allow-listed set of everyday actions and Viewers are read-only.
- Adds a server-authorized inventory sort action in the Gear tab. It groups building blocks, food, durable gear, and other items, merges only stacks with matching item data, respects per-item stack limits, and touches only the Companion's 27 storage slots.
- Synchronizes the selected skin-source UUID to clients. Clients cache the selected player skin texture; if that player has not been seen by a client, that client falls back to the default Companion skin until the source player is online/visible.
- Provides built-in local dialogue through /bodyguard talk. No AI key, network connection, or AI provider is needed for normal Companion behavior.
- Includes English (en_us) and Thai (th_th) language catalogs. The mod follows each players Minecraft client language setting, so players on the same server can use different languages.
- Keeps server-side profile, lifecycle journal, and snapshot state authoritative. Owner authorization is keyed to the stable player UUID in the persistent profile, not a cached username; the owner UUID and display name are synchronized to clients and revalidated server-side after updates.
- Supports persistent work orders: gather wood, mine stone, mine ores, harvest mature crops, and plant supported vanilla crops. Work orders survive profile snapshots and logout/login. The Companion searches a limited area around its work position, respects the `mobGriefing` gamerule, collects nearby drops into its persistent storage, and replants supported crops when matching seeds are available. Renewable sugar cane, cactus, and bamboo are harvested from the top down while their bottom segment is preserved.
- Owners equip supported tools, armor, and compatible main-hand equipment through the Gear and Inventory GUI. Modded tools can participate through Forge `ToolActions`/block tags; compatible modded main-hand gear can be recognized through standard attack-damage attributes. Wood work uses the vanilla log tag; stone and ore work use vanilla and Forge tags, so compatible modded blocks can participate when their mods register the expected tags. Mining still requires an appropriate equipped tool and respects Minecraft tool-tier rules.
- The Explore tab can locate a nearby biome by resource ID and a nearby structure by structure tag, then report coordinates. These searches are bounded and do not force-load chunks or move the Companion across the world.
- The Explore tab can also request collection of all nearby dropped items or filter pickup to one registered item ID (for example `minecraft:diamond`). Filtered collection affects dropped item entities only; it does not make the Companion mine blocks or obtain items from containers.

## In-game management GUI

Right-click your Bodyguard Companion to open the management screen. The GUI provides Overview, Behavior, Work, Gear, Name, Skin, Settings, Owner, and Explore tabs. Press the configured inventory key (E by default) to close it, as long as a text field is not focused; when typing in a text field, E is handled as text. Gear opens a real server-authoritative container screen with 27 persistent storage slots, separate main-hand/off-hand slots, and all four armor slots; items can be moved by mouse like a vanilla inventory. Equipment changes are performed through the GUI, not by right-clicking with items. It is the primary way to configure the Companion; chat commands remain available as an optional fallback. GUI actions are sent to the server and checked against the Companion owner before changes are applied. Each client uses its own Minecraft language setting (Thai or English).

The current GUI can change behavior modes, follow an online player, adjust follow distance, view current health and selected behavior in the Overview tab, rename/reset the Companion, copy the owner's or another online player's skin, apply/reset a local PNG skin, use built-in dialogue, set work orders, search nearby biomes/structures, request collection of all dropped items or one chosen item type, and transfer ownership through the confirmed Owner tab. The Work tab shows the active task, explains how to equip tools, and notes where drops are collected or left. The Settings tab lets the owner set a bounded work-area radius from 4 to 16 blocks; this preference is saved with the Companion profile and restored on relog. For assigned gathering and mining tasks, the Companion can inspect its own inventory and swap to the most effective matching utility tool, preserving the displaced item and its data. When its health is low, the Companion can consume ordinary food from its own inventory to recover a small amount of health; it avoids food with extra status effects and observes a cooldown. Press Talk for a short response that reflects the current task state; idle dialogue remains varied, and task replies work offline in both supported languages. The Overview and Work tabs both show the live server-synchronized task state: searching, moving, working, waiting for supplies, no target, blocked by the server mob-griefing rule, unreachable, or storage full. Task state is runtime feedback and is intentionally not persisted as a permanent profile setting. Transfers are limited to online players in the same dimension who do not already have a Companion; the sender receives a new personal Companion. The Companion can defend itself and its owner against hostile mobs implementing Forge's `Enemy` interface or included in the datapack-extensible `bodyguard_companion:hostile` entity-type tag. When a hostile mob already selects its owner and a visible Companion is close by, Forge target-change handling can redirect that target to the Companion. The Companion also retaliates against hostile mobs already targeting itself or its owner. Unrelated/passive creatures and player targets are not selected, and PASSIVE disables the redirection and defensive target acquisition. Skin selection is limited to a currently online player's Minecraft skin; arbitrary PNG upload is not included. After death, right-click the permanent corpse to recover items. This does not revive the old generation; a replacement is hired separately. Corpse records do not expire and remain owner-recoverable after restarts and chunk unloads.

## Commands

/bodyguard summon
/bodyguard corpse list
/bodyguard corpse recover <corpse_uuid>
/bodyguard mode follow
/bodyguard mode follow_player <player>
/bodyguard mode stay
/bodyguard mode wander
/bodyguard mode passive
/bodyguard come
/bodyguard guard
/bodyguard work wood
/bodyguard work stone
/bodyguard work ore
/bodyguard work farm
/bodyguard work plant
/bodyguard work collect
/bodyguard work collect <item_id>
/bodyguard find biome <biome_id>
/bodyguard find structure <structure_tag>
/bodyguard rename <name>
/bodyguard rename reset
/bodyguard skin <online-player>
/bodyguard skin self
/bodyguard skin reset
/bodyguard talk
/bodyguard language
/bodyguard ai status
/bodyguard status

/bodyguard skin <online-player> copies the Minecraft skin of a player who is currently online. `/bodyguard skin self` copies your own current skin. `/bodyguard skin reset` returns to the default skin. The GUI also supports per-client local PNG skins (64×64, maximum 1 MiB) placed in `config/bodyguard_companion/skins`; these files are not sent to the server.

/bodyguard language explains the setting: open Minecraft Options > Language and select Thai or English. The mod uses the normal per-client language selection.

`/bodyguard find biome <biome_id>` and `/bodyguard find structure <structure_tag>` report nearby coordinates in the current dimension. `/bodyguard work collect` gathers nearby dropped items; adding an item ID limits collection to that item type. Collection only works on dropped item entities near the Companion, not every item in the world.

`/bodyguard ai status` reports that no AI provider is configured. Built-in movement and dialogue continue to work normally.

## Install

1. Install Minecraft Java Edition 1.20.1.
2. Install Minecraft Forge 47.4.5 (Forge 47.x may work, but 47.4.5 is the tested target).
3. Use Java 17.
4. Put bodyguard_companion-0.3.1.jar in the mods folder.
5. For multiplayer, install the mod on the server and on each client that joins it.
6. Back up important worlds before testing a new mod build.

## Validation and limits

The CI workflow runs Gradle verification on Ubuntu and Windows and launches a Forge Dedicated Server smoke test. The Ubuntu job produces the reobfuscated JAR artifact.

A successful server smoke test is not a replacement for a full client playtest. Rendering, online skin-source visibility, navigation, login/logout, and dimension travel should be tested in-game before using the build in an important world.

Local skin PNG files are client-local overrides. Other multiplayer clients will not automatically receive those PNG files; each client may install its own local copy.

The AI integration is intentionally optional and is not included in this baseline. There is no AI provider dependency or API credential requirement; local dialogue is the offline fallback and the core mod works without AI.

Features still outside this implementation include AI provider/model configuration, API-key storage/rotation and AI dialogue/intent handling; invite/friend roles and permission-based sharing; cross-world/pathing trips to remote search results; a full needs/hunger system; a non-graphic recovery marker with friend-looting consent workflow; broader modded-crop integration; and configurable work-radius/task queues. Corpse recovery is currently owner-only; role-based friend recovery is not implemented. Modded hostile entities are supported through the Forge `Enemy` interface or the `bodyguard_companion:hostile` entity-type tag, which modpacks can extend through datapacks. Modded items are preserved through ItemStack NBT. Modded tools can use Forge ToolActions/block tags; modded melee gear can use standard attack attributes; unusual main-hand/offhand items can be allowlisted with `bodyguard_companion:equipment/main_hand` and `bodyguard_companion:equipment/off_hand` item tags. Specialized mod behavior still requires a compatible Forge capability or adapter.

See `docs/ARCHITECTURE.md`, `docs/API_CONTRACTS.md`, `docs/ARCHITECTURE_V3_DRAFT.txt`, and the verification documents in `docs/` for implementation decisions and remaining work.
