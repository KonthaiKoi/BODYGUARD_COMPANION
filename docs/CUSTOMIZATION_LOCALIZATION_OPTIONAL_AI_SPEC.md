# Customization, Localization, and Optional AI Feature Contract

Status: Product requirements draft for implementation planning
Target: Minecraft 1.20.1 / Forge 47.4.5 / Java 17
Branch: feature/customization-localization-optional-ai

This document records the requested player-facing requirements. It does not
claim that any of these features are implemented.

## 1. Product requirements

### 1.1 Companion name
- Every Companion has a player-editable display name.
- The name is data, not identity: companionUuid remains the permanent identity.
- Names must be validated server-side, length-bounded, and safe to render.
- Rename requests must pass the same owner/role authorization path as other
  Companion actions.
- Renaming must persist across logout, restart, dimension changes, and transfer.
- A reset-to-default action must be available.

### 1.2 Companion skin
- Players can choose a built-in appearance and apply a custom skin.
- A custom skin must be visible consistently to all clients on a multiplayer
  server, not only to the player who selected it.
- Skin data must be validated (PNG format, dimensions, file-size limit) before
  it is accepted. Invalid files must not crash the client or server.
- The server owns the selected skin reference and permission decision.
  Clients receive only the approved appearance data needed to render it.
- Skin changes must not change Companion identity, permissions, inventory,
  or behavior.
- The initial implementation should prefer a small documented skin format
  and safe preset fallback. Do not accept arbitrary executable/resource data.
- A missing or rejected custom skin must fall back to the default appearance.

### 1.3 Thai and English localization
- Ship complete Thai (th_th) and English (en_us) translations for all
  player-visible strings: GUI, commands, status, errors, permissions,
  notifications, and configuration labels.
- Language selection is client-side and must not require a server restart.
- Server-originated messages should use translation keys/components so each
  connected player sees the language selected by their own client.
- Never use language as an authorization or feature gate.
- Both locales must expose the same commands, settings, workflows, and
  gameplay capabilities. Thai and international players receive feature parity.
- Unknown/missing translation keys must fall back to English without crashing.

### 1.4 Optional AI and no-API operation
- The mod must remain fully usable when no AI provider is configured, offline,
  rate-limited, or unavailable.
- Core gameplay, ownership, permissions, movement modes, persistence,
  customization, and administration must never depend on an AI API.
- Provide built-in authored dialogue and deterministic local responses as
  the no-API baseline.
- AI is an optional server-side dialogue/intent adapter only. It may suggest
  text or typed intents but cannot directly mutate Companion records, issue
  privileged commands, choose arbitrary targets, or bypass authorization.
- Provider failure must degrade gracefully to built-in behavior with a clear
  status; no repeated blocking calls or game-thread network requests.
- API credentials remain server-only and follow the existing secret-isolation
  rules in Architecture V3. Never send credentials to clients or commit them.

## 2. Data and compatibility requirements

- Add versioned fields to the authoritative CompanionRecord for display name
  and skin selection/reference. Do not make entity NBT a second source of truth.
- Existing worlds with no custom name or skin must migrate to safe defaults.
- Migration must be backward-compatible and covered by snapshot codec tests.
- Locale is a client preference; it must not be stored as authoritative
  Companion world state.
- AI provider configuration is server administration state, not per-Companion
  client state. Provider secrets must remain outside SavedData and synced config.
- Any custom skin storage/synchronization format must have explicit bounds,
  validation, cache behavior, and disconnect/error handling before release.

## 3. Authorization and multiplayer requirements

- Owner/Manager permissions govern rename and skin changes through the
  central server-side command/action service.
- Members/Viewers may see the current name and skin but cannot change them
  unless a later permission matrix explicitly grants that capability.
- OP-only provider settings remain separate from the ordinary Companion GUI.
- A client must never be able to claim another player's Companion or upload
  appearance data on another player's behalf.
- Server validation is mandatory; hiding a client button is not security.

## 4. Implementation sequence

1. **Localization foundation:** establish translation-key conventions, add
   English and Thai locale files, and convert existing visible strings.
2. **Display name:** add validated name data, persistence migration, authorized
   rename/reset actions, and tests.
3. **Skin selection:** add presets and custom-skin validation/storage/sync,
   then test with multiple clients and missing/invalid skin data.
4. **No-AI baseline:** add authored dialogue/local responses and an explicit
   no-provider state; verify every core feature works with network access
   disabled and no credentials configured.
5. **Optional provider adapter:** integrate only after the offline path passes;
   test timeout, provider error, rate limit, cancellation, and secret isolation.
6. **Parity audit:** verify Thai and English expose identical feature sets and
   equivalent actionable error messages.

## 5. Acceptance criteria

- A player can rename their own Companion, restart the server, and see the
  same name after reconnecting.
- Unauthorized players cannot rename or change another Companion's skin,
  including by sending a forged packet or command request.
- A selected custom skin appears consistently to authorized multiplayer
  clients; malformed/oversized files are rejected safely.
- A player can switch between Thai and English without restarting Minecraft.
- Every player-facing feature has both Thai and English text, and neither
  locale hides functionality.
- With no API key and no internet connection, the Companion still spawns,
  follows/obeys its configured non-combat modes, persists, and uses built-in
  dialogue.
- AI provider errors never block the server thread or alter authoritative
  game state.
- Existing persistence, lifecycle, non-combat, and dedicated-server checks
  continue to pass.

## 6. Explicit non-goals for this feature set

- AI is not required for normal play.
- AI does not control combat or autonomous target selection.
- Language choice does not affect gameplay balance or access.
- A Companion's display name is not its UUID or ownership credential.
