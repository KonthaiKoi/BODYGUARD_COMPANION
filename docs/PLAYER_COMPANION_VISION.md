# Player Companion Vision (Draft)

Status: product direction draft; awaiting Gemini gameplay/UX proposal and Claude Forge feasibility review.
Target: Minecraft Java 1.20.1, Forge 47.4.5, Java 17.

## Product goal

The bodyguard should feel like a persistent companion character who lives in the world, not a disposable mob that must be summoned for every session. It remains a server-authoritative LivingEntity with player-like capabilities; it is not assumed to be a real Minecraft Player connection.

## 1. Ownership and multiplayer identity

Use a stable Companion UUID separate from the Minecraft entity UUID.

Each companion record should contain:
- Primary owner UUID.
- Optional authorized-member entries keyed by player UUID.
- Permission role/capability set.
- Active entity UUID and generation.
- Companion profile, settings and persistent state.

Required operations:
- Create one personal companion automatically for each player on their first eligible join to a world.
- Prevent duplicate companions during reconnects, respawns, dimension changes and simultaneous joins.
- Allow the primary owner to invite another player to share access.
- Allow the owner to revoke an invitation or change a member's role.
- Allow explicit ownership transfer, requiring confirmation from the current owner and acceptance by the recipient.
- Keep ownership transfer separate from sharing; sharing must never silently change the primary owner.
- Recover the companion after entity death or removal according to a configurable policy without duplicating its inventory.

Suggested permission roles:
- OWNER: all settings, invites, transfer and recovery.
- MANAGER: behavior modes, tasks, equipment and companion settings, but cannot transfer ownership.
- MEMBER: everyday commands and approved inventory interactions.
- VIEWER: inspect status and profile only.

Every server-side action must validate the sender UUID, current ownership or permission, target companion, dimension/range where relevant, and request parameters. The client must never grant itself permissions.

## 2. Player-like movement and presence

Design a locomotion controller with explicit states:
- IDLE
- WALK
- RUN
- CROUCH
- SWIM
- CLIMB / FALL / JUMP as supported by the selected implementation

Behavior requirements:
- Follow the selected owner or an authorized follow target.
- Navigate around terrain instead of teleporting as a normal follow behavior.
- Enter swimming behavior when traversing water and return to land navigation safely.
- Crouch when explicitly commanded and release crouch on command.
- Use walk/run speed policies, stop distance and formation spacing.
- Look toward the speaker or nearby points of interest when idle.
- Avoid jitter, oscillation, repeated state switching and path recalculation every tick.
- Use client-side animation/rendering that matches server-authoritative movement state.

The design must clearly distinguish real locomotion capability from visual animation. Do not claim full player control unless the implementation actually provides it.

## 3. Inventory, needs and equipment

- Persistent inventory with a clear capacity and slot model.
- Dedicated equipment slots, including armor slots.
- Server-authoritative item movement and validation.
- Companion can select suitable equipment from its own inventory under a configurable policy.
- A food/energy need system that can consume food from its own inventory when appropriate.
- Food policy should let the owner decide whether the companion may consume any available food, only designated food, or ask first.
- Never consume items from the owner's inventory without an explicit transfer.
- Preserve inventory across save/load, death/recovery and ownership transfer.
- Provide an inspectable inventory screen and clear feedback when storage is full.

## 4. Commands and interaction UX

Provide multiple command paths:
- Quick interaction menu for common actions.
- Full companion management GUI.
- Text commands for exact, repeatable actions.
- Optional natural-language chat provider for flexible requests.

Natural-language requests must resolve to a small, typed, allowlisted action schema. The AI may propose a task, but the server validates and executes only supported actions. No arbitrary commands, scripts, Java, filesystem access or unrestricted world editing. Show the interpreted action and ask for confirmation when the request has significant or irreversible world impact.

Common command groups:
- Follow / stay / wander / return.
- Follow a selected authorized player.
- Walk / run / crouch / swim preferences.
- Come here / wait / regroup.
- Inventory / equipment / food policy.
- Share access / revoke access / transfer ownership.
- Status / rename / personality / interaction preferences.

## 5. Life-like behavior and relationship

- Persistent name, personality profile and relationship values.
- Context-aware greetings and reactions to owner/member actions.
- Small idle behaviors that do not interrupt tasks.
- Remember approved facts and preferences only.
- Make relationship changes understandable and inspectable.
- Ensure idle behavior never overrides an explicit owner command or emergency stop.

## 6. Technical architecture proposal

Keep a strict separation:
- CompanionRecord: persistent identity, owner, permissions and profile.
- CompanionEntity: world presence, navigation, pose and equipment rendering.
- CompanionInventory: persistent item storage and equipment slots.
- CompanionNeeds: food/energy state and consumption policy.
- CompanionCommandService: permission-checked typed actions.
- CompanionTaskController: current task, cancellation and priority.
- CompanionInteractionMenu: client UI only; all changes validated server-side.
- Optional AI provider: planning and dialogue only; never direct access to Minecraft internals.

Use server-authoritative state and bounded task execution. Every long-running task needs cancellation, timeout, progress reporting and safe failure behavior.

## 7. Research reference: PlayerEngine

PlayerEngine demonstrates a useful architectural direction: player-like capabilities can be attached to a custom LivingEntity instead of pretending the entity is a connected Player. Its README describes persistent inventory, world interaction and navigation through a task engine.

However, the inspected PlayerEngine repository currently uses Fabric Loom, Fabric Loader and Fabric API, while this project targets Forge 1.20.1. It is therefore a research reference, not a drop-in dependency. Its repository declares LGPL-3.0; any code reuse or linking requires a deliberate compatibility and license review. Prefer learning the interfaces and capability boundaries, then implementing a Forge-native equivalent unless a compatible port is proven.

Reference:
- https://github.com/Goodbird-git/PlayerEngine
- https://github.com/Goodbird-git/Player2NPC

## 8. Review workflow

1. Gemini (Gameplay/UX Designer): propose concrete player-facing behavior, default settings, edge cases and menu flows. Do not write Java.
2. Claude (Senior Forge Engineer): after the Gemini proposal, assess Forge 1.20.1 feasibility, identify APIs/events/networking and persistence changes, and propose tests.
3. ChatGPT (Lead Architect): reconcile the design and technical review, update architecture/API contracts, identify migration risks, then approve implementation slices.

No new feature code should be started from this draft alone. Each slice needs a reviewed design, acceptance criteria and tests before implementation.
