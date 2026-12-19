# Architecture Boundaries

## Identity and persistence
- Companion profile data is authoritative persistent server data.
- Entity UUID identifies a spawned Minecraft entity, not the companion profile.
- A stable companion ID and entity generation prevent duplicate/stale active entities.

## Authority and networking
- The logical server validates all state-changing requests.
- Clients are presentation and input layers only.
- Packets validate sender, ownership, permissions, parameters and rate limits.
- Emergency stop remains available while AI work is pending.

## AI boundary
- Groq requests run asynchronously outside the server tick thread.
- Responses are structured data validated against an allowlist.
- No arbitrary command, script, Java, filesystem or unrestricted world-edit execution.
- API keys remain server-side and are never committed.

## Planned phases
0. Foundation: registration, entity shell, profile model and saved data. **Implemented and CI-validated.**
1. Core companion lifecycle and owner binding. **Initial server-side implementation present; in-game interaction test pending.**
2. Target policy, combat and relationship.
3. Inventory, needs, death and revival.
4. Groq chat provider with bounded asynchronous execution.
5. Approval-based memory.
6. Constrained gather, lighting and build-assist tasks.
7. Compatibility and polish.

The current CI validates compilation and dedicated-server startup. It does not replace a manual Minecraft client test of entity rendering and player interactions.
