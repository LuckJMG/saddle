# Cobuild Progress

## Player simulation architecture
- Introduced: In-server fake players vs external headless protocol clients vs real Minecraft client with a client mod. Modded client-server handshake and registry sync requirements. NeoForge `FakePlayer` (for machines, skips `PlayerList`/chunks/ticks, filtered by mods) vs full `ServerPlayer` registered in `PlayerList` with a simulated connection.
- Demonstrated understanding: User chose the mixed scheme (server-side fake players + optional real Minecraft client with a Saddle mod) to test both client-server networking and modpack behavior while keeping heavy client instances optional for efficiency. Confirmed in high-level Design checkpoint. User identified that `FakePlayer` is primarily for mod automation/machines and chose full `ServerPlayer` in `PlayerList` for Saddle's simulated players. User clarified that Saddle targets closed local development environments where agents already have server console access, so built-in tools stay mod-agnostic and avoid duplicating server console commands like `/give`.
- Needs reinforcement: None recorded yet.

## Agent interface and transport security
- Introduced: Agent-facing interfaces (CLI vs MCP vs CLI core with optional MCP wrapper), Go vs Rust vs Java vs scripting tradeoffs for the CLI, HTTP+JSON on `127.0.0.1` vs Unix socket + NDJSON, local transport security, `session.json` discovery, and log levels vs CLI exit codes + JSON error codes.
- Demonstrated understanding: User chose a CLI-first interface in Go, HTTP+JSON on `127.0.0.1`, all four security rules, standard `session.json` discovery priority, and uniform JSON output on `stdout`. Approved and completed both `mod/core` (8 JUnit 5 tests) and `cli/` (3 Go test functions).
- Needs reinforcement: None recorded yet.

## Multi-loader and version compatibility
- Introduced: Separating a pure-Java core (protocol, security, tool registry) from thin Minecraft/loader adapters, why Minecraft modding clusters on 1.12.2, 1.20.1, and 1.21.1, and JVM forward bytecode compatibility (Java 17 vs Java 21 vs Java 25).
- Demonstrated understanding: User confirmed starting on Minecraft 1.21.1 + NeoForge and keeping `mod/core` on Java 21 for now before tackling multi-version Java/loader compatibility. `mod/core` is implemented with zero Minecraft or NeoForge dependencies, now holding `StandardTools`, `ToolArgs`, and `MessageBuffer`, paired with the CLI-driven `TestAdapterContract` suite. User chose an incremental multi-version strategy: keep `mod/core` on Java 21 now, let each adapter use its own Minecraft JDK via Gradle toolchain, and lower `mod/core`'s target Java version only when adding an older Minecraft adapter (e.g. 1.20.1 on Java 17 or 1.12.2 on Java 8).
- Needs reinforcement: Avoiding premature over-abstraction of Minecraft internals before a second loader/version exists.

## Extensibility model
- Introduced: Typed Java extension API (`SaddleExtension` discovered via `ServiceLoader`, dynamic CLI discovery via `GET /tools` and `POST /call`) vs declarative CLI workflows/macros, plus the security risk of arbitrary dynamic scripting inside the JVM.
- Demonstrated understanding: User clarified that agents also need to extend Saddle for third-party mods inside a modpack (such as Aeronautics or Cobblemon) without modifying those mods, and approved the Java extension API + dynamic CLI discovery model. Implemented in `mod/core` and `cli/`.
- Needs reinforcement: None recorded yet.
