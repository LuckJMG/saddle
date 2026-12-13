# Cobuild Progress

## Player simulation architecture
- Introduced: In-server fake players vs external headless protocol clients vs real Minecraft client with a client mod. Modded client-server handshake and registry sync requirements.
- Demonstrated understanding: User chose the mixed scheme (server-side fake players + optional real Minecraft client with a Saddle mod) to test both client-server networking and modpack behavior while keeping heavy client instances optional for efficiency. Confirmed in high-level Design checkpoint.
- Needs reinforcement: None recorded yet.

## Agent interface and transport security
- Introduced: Agent-facing interfaces (CLI vs MCP vs CLI core with optional MCP wrapper), Go vs Rust vs Java vs scripting tradeoffs for the CLI, HTTP+JSON on `127.0.0.1` vs Unix socket + NDJSON, and local transport security (localhost-only, DNS rebinding `Host` check, per-session Bearer token + `0600` session file, opt-in dev guard, tool allowlist).
- Demonstrated understanding: User chose a CLI-first interface in Go, HTTP+JSON on `127.0.0.1` for cross-platform simplicity, and all four security rules. Approved and completed `mod/core` implementation (`BridgeActivation`, `SessionFile`, `BridgeServer`, `ToolRegistry`, `SaddleTool`, `SaddleExtension`, and 8 JUnit 5 tests).
- Needs reinforcement: None recorded yet.

## Multi-loader and version compatibility
- Introduced: Separating a pure-Java core (protocol, security, tool registry) from thin Minecraft/loader adapters, plus why Minecraft modding clusters on 1.12.2, 1.20.1, and 1.21.1.
- Demonstrated understanding: User confirmed starting on Minecraft 1.21.1 + NeoForge and proposed keeping a shared core with interchangeable loader/version adapters. `mod/core` is now implemented with zero Minecraft or NeoForge dependencies.
- Needs reinforcement: Avoiding premature over-abstraction of Minecraft internals before a second loader/version exists.

## Extensibility model
- Introduced: Typed Java extension API (`SaddleExtension` discovered via `ServiceLoader`, dynamic CLI discovery via `GET /tools` and `POST /call`) vs declarative CLI workflows/macros, plus the security risk of arbitrary dynamic scripting inside the JVM.
- Demonstrated understanding: User clarified that agents also need to extend Saddle for third-party mods inside a modpack (such as Aeronautics or Cobblemon) without modifying those mods, and approved the Java extension API + dynamic CLI discovery model. Implemented in `mod/core`.
- Needs reinforcement: None recorded yet.
