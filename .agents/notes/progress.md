# Cobuild Progress

## Pending decision
- Decision: Extension model for third-party mod developers.
- Stage: awaiting reasoning
- Proposed approach: None yet.
- Awaiting: User approach for how another mod developer should register custom tools/interactions in Saddle and how an agent should discover and invoke them via the CLI.

## Player simulation architecture
- Introduced: In-server fake players vs external headless protocol clients vs real Minecraft client with a client mod. Modded client-server handshake and registry sync requirements.
- Demonstrated understanding: User chose the mixed scheme (server-side fake players + optional real Minecraft client with a Saddle mod) to test both client-server networking and modpack behavior while keeping heavy client instances optional for efficiency. Confirmed in high-level Design checkpoint.
- Needs reinforcement: None recorded yet.

## Agent interface and transport security
- Introduced: Agent-facing interfaces (CLI vs MCP vs CLI core with optional MCP wrapper), Go vs Rust vs Java vs scripting tradeoffs for the CLI, and local IPC/loopback transport security (localhost-only or Unix socket, per-session token, opt-in dev guard, tool allowlist).
- Demonstrated understanding: User chose a CLI-first interface in Go for simplicity, fast startup, and minimal dependencies, and adopted all four security rules (local-only transport, per-session token, disabled by default with explicit opt-in flag, explicit tool allowlist). Confirmed in high-level Design checkpoint.
- Needs reinforcement: None recorded yet.

## Multi-loader and version compatibility
- Introduced: Separating a pure-Java core (protocol, security, tool registry) from thin Minecraft/loader adapters, plus why Minecraft modding clusters on 1.12.2, 1.20.1, and 1.21.1.
- Demonstrated understanding: User confirmed starting on Minecraft 1.21.1 + NeoForge and proposed keeping a shared core with interchangeable loader/version adapters so the design stays compatible across loaders and versions. Confirmed in high-level Design checkpoint (including agent-proposed `cli/` and `mod/` monorepo layout).
- Needs reinforcement: Avoiding premature over-abstraction of Minecraft internals before a second loader/version exists.
