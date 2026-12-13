# Cobuild Progress

## Pending decision
- Decision: Verify `mod/neoforge-1.21.1` build and review Implementation report on the stronger machine.
- Stage: awaiting verification
- Proposed approach: `mod/neoforge-1.21.1` files were written after user approval (`SaddleNeoForgeMod`, `ServerThreadRunner`, `ServerStatusTool`), but `./gradlew :neoforge-1.21.1:build` was canceled because the previous laptop overheated.
- Awaiting: Run `cd mod && ./gradlew :core:test :neoforge-1.21.1:build` on the stronger machine, fix any build issues if present, update `AGENTS.md`, and continue to fake players.

## Player simulation architecture
- Introduced: In-server fake players vs external headless protocol clients vs real Minecraft client with a client mod. Modded client-server handshake and registry sync requirements.
- Demonstrated understanding: User chose the mixed scheme (server-side fake players + optional real Minecraft client with a Saddle mod) to test both client-server networking and modpack behavior while keeping heavy client instances optional for efficiency. Confirmed in high-level Design checkpoint.
- Needs reinforcement: None recorded yet.

## Agent interface and transport security
- Introduced: Agent-facing interfaces (CLI vs MCP vs CLI core with optional MCP wrapper), Go vs Rust vs Java vs scripting tradeoffs for the CLI, HTTP+JSON on `127.0.0.1` vs Unix socket + NDJSON, local transport security, `session.json` discovery, and log levels vs CLI exit codes + JSON error codes.
- Demonstrated understanding: User chose a CLI-first interface in Go, HTTP+JSON on `127.0.0.1`, all four security rules, standard `session.json` discovery priority, and uniform JSON output on `stdout`. Approved and completed both `mod/core` (8 JUnit 5 tests) and `cli/` (3 Go test functions).
- Needs reinforcement: None recorded yet.

## Multi-loader and version compatibility
- Introduced: Separating a pure-Java core (protocol, security, tool registry) from thin Minecraft/loader adapters, why Minecraft modding clusters on 1.12.2, 1.20.1, and 1.21.1, and JVM forward bytecode compatibility (Java 17 vs Java 21 vs Java 25).
- Demonstrated understanding: User confirmed starting on Minecraft 1.21.1 + NeoForge and keeping `mod/core` on Java 21 for now before tackling multi-version Java/loader compatibility. `mod/core` is implemented with zero Minecraft or NeoForge dependencies.
- Needs reinforcement: Avoiding premature over-abstraction of Minecraft internals before a second loader/version exists.

## Extensibility model
- Introduced: Typed Java extension API (`SaddleExtension` discovered via `ServiceLoader`, dynamic CLI discovery via `GET /tools` and `POST /call`) vs declarative CLI workflows/macros, plus the security risk of arbitrary dynamic scripting inside the JVM.
- Demonstrated understanding: User clarified that agents also need to extend Saddle for third-party mods inside a modpack (such as Aeronautics or Cobblemon) without modifying those mods, and approved the Java extension API + dynamic CLI discovery model. Implemented in `mod/core` and `cli/`.
- Needs reinforcement: None recorded yet.
