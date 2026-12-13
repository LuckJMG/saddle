# Project Map

## Purpose
An agent-first harness and toolset for Minecraft mod development that lets an agent interact with Minecraft as a simulated player to test mods.

## Requirements
- Let an agent interact with Minecraft by simulating one or multiple concurrent players to test mod behavior during development and test modpacks.
- Cover normal player actions that server commands cannot perform, such as using items, placing and interacting with blocks, and attacking or killing entities.
- Allow inspecting server and world state (such as entity distribution per player and mob caps) in addition to player actions.
- Support easy extension so other developers can add tools for their own mods and custom interactions.
- Optimize the tool interface and ergonomics specifically for agent use.
- Keep execution efficient and secure.

## Components
- `cli/` (`saddle-cli`) [chosen; monorepo path agent-proposed]: Go CLI with zero external dependencies for core IPC/JSON, structured JSON output, and dynamic tool discovery.
- `mod/core` (`saddle-core`) [chosen; monorepo path agent-proposed]: loader-agnostic and version-agnostic pure-Java core (protocol, security guards, tool registry, extension contracts).
- `mod/neoforge-1.21.1` (`saddle-neoforge-1.21.1`) [chosen; monorepo path agent-proposed]: first Minecraft adapter implementing server-side fake players, server inspection, and optional client-side control for Minecraft 1.21.1 on NeoForge.

## Main Flow
Agent -> Saddle Go CLI [chosen] -> local secure channel [?] -> Saddle server mod [chosen] (lightweight fake players, server inspection) + optional Saddle client mod [chosen] (real Minecraft client, real networking)

## Data and Trust Boundaries
- Local-only transport [chosen]: bind only to `127.0.0.1` or a user-scoped local socket; no remote network exposure.
- Per-session authentication [chosen]: require a random per-session token stored in a user-private file or environment variable.
- Disabled by default [chosen]: require an explicit startup flag (opt-in) so Saddle never activates accidentally on production servers.
- Tool allowlist [chosen]: allow only explicitly registered and validated tools; no arbitrary OS command execution from the mod.

## Build and Deployment
Not configured yet. Planned toolchains: Go (`cli/`) and Gradle (`mod/`).

## Unknowns
- Extension API design for third-party mod developers.
- Local transport choice (loopback TCP `127.0.0.1` vs Unix domain socket / named pipe).
- Wire protocol schema and error format.
- First vertical slice scope and build/test setup.
