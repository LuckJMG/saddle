# Project Map

## Purpose
An agent-first harness and toolset for Minecraft mod development that lets an agent interact with Minecraft as a simulated player to test mods.

## Requirements
- Let an agent interact with Minecraft by simulating one or multiple concurrent players to test mod behavior during development and test modpacks.
- Cover normal player actions that server commands cannot perform, such as using items, placing and interacting with blocks, and attacking or killing entities.
- Keep built-in tools mod-agnostic and scoped by role: Saddle owns simulated-player body, actions, and structured JSON state reads, while the Minecraft server console owns world/environment setup commands (`/give`, `/summon`, `/setblock`, `/time`, `/gamerule`). Leave mod-specific diagnostics to external `SaddleExtension` plugins.
- Support easy extension so other developers and their agents can add tools for their own mods or for third-party mods in a modpack (without modifying Saddle or the third-party mods).
- Optimize the tool interface and ergonomics specifically for agent use.
- Keep execution efficient and secure.

## Components
- `cli/` (`saddle-cli`) [implemented]: Go stdlib-only CLI (`cli/cmd/saddle/main.go`, `cli/internal/saddle/`) supporting `status`, `tools`, and `call <tool> [--args '{...}']`, `session.json` discovery, loopback host validation, uniform JSON output, and exit codes (`0`, `1`, `2`, `3`).
- `mod/core` (`saddle-core`) [implemented]: pure-Java 21 core (`mod/core/src/main/java/dev/saddle/core/`) with `SaddleTool`, `SaddleExtension`, `ToolRegistry` (allowlist + `ServiceLoader`), `BridgeActivation`, `SessionFile`, and `BridgeServer`.
- `mod/neoforge-1.21.1` (`saddle-neoforge-1.21.1`) [implemented]: NeoForge 21.1.84 / Minecraft 1.21.1 adapter (`mod/neoforge-1.21.1/src/main/java/dev/saddle/neoforge/`) with `SaddleNeoForgeMod`, `ServerThreadRunner` (10s timeout), `ServerStatusTool` (`server.status`), `SimulatedPlayerConnection` (`EmbeddedChannel`), `SimulatedPlayerManager`, `PlayerTools` (`player.spawn`, `player.list`, `player.state`, `player.despawn`), `WorldActionTools` (`player.move`, `player.interact_block`, `player.use_item`, `world.nearby`), `InventoryCombatTools` (`player.select_slot`, `player.drop_item`, `player.attack_entity`, `player.interact_entity`, `player.break_block`), and `ContainerTools` (`container.state`, `container.click`, `container.close`). Verified with `cd mod && ./gradlew :core:test :neoforge-1.21.1:build`.

## Main Flow
Agent -> Saddle Go CLI [implemented] -> HTTP+JSON on `127.0.0.1` with per-session Bearer token [implemented on CLI and `mod/core`] -> Saddle server mod [chosen] (lightweight fake players, server inspection) + optional Saddle client mod [chosen] (real Minecraft client, real networking)

## Data and Trust Boundaries
- Local-only transport [implemented in `mod/core`]: `BridgeServer` binds strictly to `127.0.0.1` and rejects non-localhost `Host` headers (`403`) to prevent DNS rebinding.
- Per-session authentication [implemented in `mod/core`]: 256-bit `SecureRandom` Bearer token checked in constant time (`MessageDigest.isEqual`) and stored in `session.json` with `0600` permissions, deleted on close.
- Disabled by default [implemented in `mod/core`]: `BridgeActivation` requires `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`.
- Tool allowlist [implemented in `mod/core`]: `ToolRegistry` enforces lowercase namespaced tool IDs and rejects unregistered tool calls (`404`); unexpected runtime exceptions return `500` without leaking internal details.

## Build and Deployment
- `cli/` uses Go standard library only (`cli/go.mod`). Verified commands: `cd cli && go test ./...` (3 test functions passing) and `cd cli && go build ./cmd/saddle`.
- `mod/` uses Gradle 9.1.0 Wrapper (`mod/gradlew`) with Foojay toolchain resolver targeting Java 21.
- Verified commands: `cd mod && ./gradlew :core:test` (8 JUnit 5 tests passing) and `cd mod && ./gradlew :neoforge-1.21.1:build` (jar + jarJar built with Gson aligned to `2.10.1`).

## Unknowns
- Remaining server-side player gaps (sneaking + continuous item use, captured chat/actionbar messages), live verification of `ContainerTools`, example third-party `SaddleExtension` workflow, and optional real Minecraft client mod.
