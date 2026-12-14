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
- Demonstrated understanding: User confirmed starting on Minecraft 1.21.1 + NeoForge and set Java 17 as the bytecode baseline for `mod/core` (`--release 17`) so the same core runs on Minecraft 1.18–1.20.4 (Java 17), 1.21.x (Java 21), and 26.1+ (Java 25), while each adapter declares its own Minecraft JDK via Gradle toolchain. `mod/core` has zero Minecraft or NeoForge dependencies, holding `StandardTools`, `ToolArgs`, `MessageBuffer`, and `ExtensionContext`, paired with the CLI-driven `TestAdapterContract` suite. User reorganized adapters under `mod/<loader>/<mcVersion>` and completed the 4-adapter base (`neoforge/1.21.1`, `fabric/1.21.1`, `fabric/1.20.1`, `forge/1.20.1`), all verified live with `TestAdapterContract` and `runClient`.
- Needs reinforcement: Avoiding premature over-abstraction of Minecraft internals before a second loader/version exists.

## Extensibility model
- Introduced: Typed Java extension API (`SaddleExtension` discovered via `ServiceLoader`, dynamic CLI discovery via `GET /tools` and `POST /call`) vs declarative CLI workflows/macros, plus the security risk of arbitrary dynamic scripting inside the JVM.
- Demonstrated understanding: User clarified that agents also need to extend Saddle for third-party mods inside a modpack (such as Aeronautics or Cobblemon) without modifying those mods, and approved the Java extension API + dynamic CLI discovery model. Implemented in `mod/core` and `cli/`.
- Needs reinforcement: None recorded yet.


## Session file lifecycle
- Introduced: JVM shutdown hooks run on SIGTERM and normal exit, not on SIGKILL. A stale `session.json` makes the CLI dial a dead port.
- Demonstrated understanding: User chose to keep the `SessionFile` shutdown hook (commit `3be9529`) and to add a concise CLI message for a refused connection, with the `connection_error` code and exit code `3` unchanged. User rejected `client.quit` as the fix for this problem, then approved `client.quit` as a separate clean shutdown tool: it replies `{"stopping": true}`, calls `Minecraft.stop()` after 500 ms, and the agent confirms by polling `saddle --client status` until `session_not_found` (option A, chosen to keep the CLI free of per-tool special cases).
- Needs reinforcement: None recorded yet.

## Saddle scope for the modding loop
- Introduced: Gaps around the interaction tools: mod errors only in `latest.log`, polling-only waits, no client camera control, mod-specific state, process lifecycle, and NeoForge GameTests.
- Demonstrated understanding: User agreed that Saddle covers mod errors (1), waits (2), and client camera (3), covers lifecycle (5) only as readiness waits without launching Gradle, and leaves mod-specific state (4) to `SaddleExtension` and regression suites (6) to NeoForge GameTests. User chose to start with mod errors.
- Mod errors design: user agreed on WARN+ capture with a Log4j appender, a cursor (`sinceSeq`/`lastSeq`), a `logger` prefix filter, and a bounded buffer with a `dropped` count, in both bridges. User reasoned that Log4j 2 ships with every Minecraft version and loader, so `LogCapture` lives in `mod/core` with Log4j as `compileOnly`, instead of the agent's proposal to keep the appender in the adapter. Implemented as `server.logs` and `client.logs`.
- Needs reinforcement: None recorded yet.
