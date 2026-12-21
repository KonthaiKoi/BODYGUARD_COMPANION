# Reference Research and Feature Direction

This document records public design patterns reviewed during development. It is an original design synthesis for BODYGUARD_COMPANION, not a copy of another mod's implementation or assets.

## Reference patterns reviewed

### Companion workers and task feedback

- [Cubi Friend](https://www.curseforge.com/minecraft/mc-mods/cubi-friend) presents a useful companion-work pattern: task assignments, equipment/supply requirements, a storage limit, and clear reports when the helper needs owner attention.
- [Support Steve](https://www.curseforge.com/minecraft/mc-mods/support-steve) demonstrates the broader value of treating companions as independent workers with their own inventory, equipment, navigation, job assignments, and work areas.
- [Player2NPC](https://www.curseforge.com/minecraft/mc-mods/player2npc) highlights a central management hub that brings companion status, inventory, recent activity, settings, and access control into one place.
- [MineColonies](https://www.curseforge.com/minecraft/mc-mods/minecolonies) is a useful reference for job-oriented automation, worker responsibilities, and longer-lived work management.

These are reference points for user experience and feature discovery only. BODYGUARD_COMPANION keeps its own identity, data model, UI, and server-authoritative action flow.

### Source-level review: worker food and inventory patterns

- [MineColonies ItemStackUtils.java](https://github.com/ldtteam/minecolonies/blob/7fdcb90252a0b57af149a88deb3b83a9bc992573/src/main/java/com/minecolonies/api/util/ItemStackUtils.java) and [EntityAIEatTask.java](https://github.com/ldtteam/minecolonies/blob/7fdcb90252a0b57af149a88deb3b83a9bc992573/src/main/java/com/minecolonies/core/entity/ai/minimal/EntityAIEatTask.java) were reviewed for worker food selection and staged task design. The useful design ideas are to evaluate the actual ItemStack food properties, separate deciding that food is needed from selecting a suitable stack, and keep eating behavior as a bounded AI task rather than an unbounded inventory scan every tick.
- The reviewed MineColonies repository is GPL-3.0. No MineColonies source was copied into this project. Its implementation is treated as a design reference only; BODYGUARD_COMPANION keeps an independent implementation and data model.
- BODYGUARD_COMPANION currently uses the vanilla item-stack food properties available to its entity, skips effect-bearing food, consumes only from its own inventory, and applies a cooldown. Because the Companion is not a player and has no vanilla hunger bar, this is explicitly a health self-care behavior rather than a simulated player hunger system.
- Tool selection also compares the destroy speed of every suitable utility tool in storage against the currently held tool, then swaps stacks without duplication. This preserves item metadata and avoids choosing a slower tool just because the held item was already technically valid.

## What this project adopts

1. **Explainable work, not silent work.** A player should be able to see whether the Companion is searching, moving, working, waiting for supplies, blocked by a server rule, unable to reach a target, or unable to store an item. The current Work Status system implements this first layer.
2. **A Companion has its own resources.** Its inventory and equipment remain its own. A task must not silently take items from the owner's inventory. If an order needs tools or seeds, the UI should say so.
3. **A central management experience.** Work assignment, behavior, inventory, equipment, appearance, and future party permissions belong in the in-world management interface. Commands remain optional convenience/debug interfaces rather than the only way to operate features.
4. **Bounded, respectful automation.** Scans and pathfinding must have defined limits, must not force-load distant chunks, and must abandon unreachable targets rather than loop forever.
5. **Server-authoritative multiplayer.** The server validates ownership, roles, distance, task parameters, and persistent mutations. Client GUI state is a view, never proof of permission.
6. **Distinct identity and personality.** Small gestures, contextual dialogue, status callouts, and configurable presentation should make the Companion feel present without obstructing the player's activity.

## Forge implementation references

- [Forge 1.20.1 entity data synchronization](https://docs.minecraftforge.net/en/1.20.1/networking/entities/) explains the entity data parameters used for changing runtime state that must be synchronized to tracking clients.
- [Forge 1.20.1 Saved Data](https://docs.minecraftforge.net/en/1.20.1/datastorage/saveddata/) describes persistent world data and the requirement to mark changed data dirty.
- [Forge 1.20.1 SimpleImpl networking](https://docs.minecraftforge.net/en/1.20.1/networking/simpleimpl/) is the reference for bounded client/server messages.
- [Forge 1.20.1 Menus](https://docs.minecraftforge.net/en/1.20.1/gui/menus/) describes separating a GUI view from the server-side data holder and synchronizing the values the player needs.

The project uses synchronized entity data for live task status, SavedData/journal-backed profiles for persistent identity and settings, and allow-listed packets for owner requests. These mechanisms are intentionally separate: transient runtime feedback should not create unnecessary permanent profile mutations.

## Project-specific feature direction

The following are design targets, not claims that the features already exist:

- **Implemented:** Owner-configurable work-area radius (4–16 blocks), persisted in the profile and versioned lifecycle snapshots, synchronized to the client, and used by bounded task scans.
- **Implemented:** Context-aware Talk responses that use the current task status, with offline Thai and English localization. Idle responses retain their short varied dialogue.
- **Implemented:** Task-aware utility-tool selection from the Companion's own inventory for assigned gathering/mining work; the selected tool is swapped with the displaced hand item rather than duplicated. A low-health self-care routine consumes ordinary effect-free food from the Companion's own storage with a cooldown. The UI exposes the setting in Thai and English.
- A task ledger showing the selected order, current state, recent result, and reason for interruption.
- Explicit pause, resume, stop, and return-to-owner actions with predictable priority.
- Storage policies: keep, collect, and optionally deliver items only to an owner-authorized destination.
- Party access roles (owner, manager, member, viewer), with explicit invitation acceptance, immediate revocation, and an audit trail for sensitive changes.
- A non-graphic recovery flow for a lost Companion, with clear owner consent controls before another player can interact with recovered belongings.
- Optional AI as a planner/translator only: it may propose typed, allow-listed actions; the server must revalidate permissions and parameters, and consequential actions require confirmation. No arbitrary code execution or privilege escalation.
- Contextual personality details (short status lines, acknowledgements, idle gestures) that never override owner commands or task cancellation.

## Non-goals and safety boundaries

- No proactive mob hunting or attacks against unrelated entities. Defensive combat is reactive and limited to hostile Monster entities already targeting the owner or Companion; PASSIVE disables it.
- No hidden access to the owner's inventory or credentials.
- No remote chunk forcing, unbounded world scans, or automatic destructive work without a clearly assigned task.
- No AI-controlled command execution outside a strict allow-list and server authorization.
- No copying another mod's assets, text, code, or proprietary visual identity.

## Validation standard

A source-level check and CI build are necessary but not sufficient. New systems should include regression harnesses for data formats, permissions, task cancellation, and network validation. They must also be checked in a real client/server world before the project is described as fully play-tested.
