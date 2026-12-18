# Project Map

## Purpose
An agent-first toolset for Minecraft mod development that lets an agent interact with Minecraft as a simulated player to test mods.

## Requirements
- Let an agent interact with Minecraft by simulating one or multiple concurrent players to test mod behavior during development and test modpacks.
- Cover normal player actions that server commands cannot perform, such as using items, placing and interacting with blocks, and attacking or killing entities.
- Keep built-in tools mod-agnostic and scoped by role: Saddle owns simulated-player body, actions, structured JSON state reads, and a single generic `server.command` (permission level 4, for closed local dev environments) instead of duplicating individual vanilla commands. Leave mod-specific diagnostics to external `SaddleExtension` plugins.
- Support easy extension so other developers and their agents can add tools for their own mods or for third-party mods in a modpack (without modifying Saddle or the third-party mods).
- Optimize the tool interface and ergonomics specifically for agent use.
- Keep execution efficient and secure.

## Components
- `cli/` (`saddle-cli`) [implemented]: Go stdlib-only CLI (`cli/cmd/saddle/main.go`, `cli/internal/saddle/`) supporting `status`, `tools`, `call <tool> [--args '{...}']`, `wait <ready|stopped> [--interval 250ms]`, and `subset --from <dir> --to <dir> --include <ids> [--copy] [--clean]` (transitive NeoForge/Forge/Fabric dependency resolver via `archive/zip`), `--client` target flag (`SADDLE_CLIENT_SESSION` / `.saddle/client-session.json`), `session.json` discovery, loopback host validation, uniform JSON output, exit codes (`0`, `1`, `2`, `3`), and the loader-agnostic 26-tool live contract test suite (`TestAdapterContract` in `contract_test.go`).
- `mod/core` (`saddle-core`) [implemented]: pure-Java core (Java 17 bytecode baseline via `--release 17`, `mod/core/src/main/java/dev/saddle/core/`) with `SaddleTool` (including `SaddleTool.of`), `SaddleExtension`, `ExtensionContext`, `ExtensionLoadReport`, `ToolRegistry` (allowlist + isolated `ServiceLoader`), `BridgeActivation`, `SessionFile`, `BridgeServer`, `MainThreadRunner`, `StandardTools` (canonical tool/error IDs), `LogBuffer`/`LogCapture`/`LogsTool` (WARN+ Log4j capture with cursor, Log4j 2.17.0 `compileOnly`), `TickWaiter`/`WaitTicksTool` (non-blocking tick wait), `ToolArgs` (shared JSON/math/range validators), and `MessageBuffer`.
- `mod/common/1.21.1` & `mod/common/1.20.1` [implemented]: shared Mojang-mapped Minecraft tool implementations (`dev.saddle.mc` and `dev.saddle.mc.client`: `SaddleServerBridge`, `SaddleClientBridge`, `ServerThreadRunner`, `SimulatedPlayerLookup`, `SimulatedPlayerManager`, `SimulatedPlayerSerializer`, `ClientThreadRunner`, `ClientTools`, `ClientSessionTools`, `ClientInputTools`, `ClientScreenTools`, and all 39 tools: 26 server + 13 client) wired into each loader via `sourceSets.main.java.srcDir(...)`.
- `mod/neoforge/1.21.1`, `mod/fabric/1.21.1`, `mod/fabric/1.20.1`, `mod/forge/1.20.1` [implemented]: thin loader entrypoints (~25–65 lines each) compiling their matching `mod/common/<mcVersion>` and embedding `mod/core`. All four adapters verified live with `TestAdapterContract` and `runClient` (`connect`, `look`, `screen_action`, `disconnect`, `quit`).
- `.github/workflows/ci.yml` & `.github/workflows/release.yml` [implemented]: CI runs Go vet/tests and all four adapter builds on push/PR; Release triggers on `v*` tags, expands `-PsaddleVersion` into all four mod descriptors, builds `saddle-core`, all four adapter jars, five cross-compiled CLI binaries, and `SHA256SUMS.txt`, and publishes them to GitHub Releases.

## Main Flow
Agent -> Saddle Go CLI [implemented] -> HTTP+JSON on `127.0.0.1` with per-session Bearer token [implemented on CLI and `mod/core`] -> Saddle server mod [chosen] (lightweight fake players, server inspection) + optional Saddle client mod [chosen] (real Minecraft client, real networking)

## Data and Trust Boundaries
- Local-only transport [implemented in `mod/core`]: `BridgeServer` binds strictly to `127.0.0.1` and rejects non-localhost `Host` headers (`403`) to prevent DNS rebinding.
- Per-session authentication [implemented in `mod/core`]: 256-bit `SecureRandom` Bearer token checked in constant time (`MessageDigest.isEqual`) and stored in `session.json` with `0600` permissions, deleted on close.
- Disabled by default [implemented in `mod/core`]: `BridgeActivation` requires `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`.
- Tool allowlist [implemented in `mod/core`]: `ToolRegistry` enforces lowercase namespaced tool IDs and rejects unregistered tool calls (`404`); unexpected runtime exceptions return `500` without leaking internal details.

## Build and Deployment
- `cli/` uses Go standard library only (`cli/go.mod`). Verified commands: `cd cli && go test ./...` (3 test functions passing) and `cd cli && go build ./cmd/saddle`.
- The root `justfile` wraps the common commands (`just check`, `just build <adapter>`, `just server <adapter>`, `just contract <adapter>`, `just release <version>`).
- `mod/` uses Gradle 9.1.0 Wrapper (`mod/gradlew`) with Foojay toolchain resolver targeting Java 21.
- Verified commands: `cd mod && ./gradlew :core:test :neoforge:1.21.1:build :fabric:1.21.1:build :fabric:1.20.1:build :forge:1.20.1:build` and `cd cli && go test ./...`.

## Unknowns
- Dedicated server shutdown hang (known Minecraft 1.21.1 vanilla bug in `ChunkMap.java` lines 387, 490, 505–511): rapid despawn + respawn in the same area followed by immediate `stop` triggers a 100% CPU livelock when a stale `scheduleUnload` callback re-queues itself before checking `pendingUnloads`. User decided NOT to patch vanilla Minecraft (Option B): Saddle must only observe and interact with the game, never alter vanilla behavior. Workaround: allow a few seconds of normal ticks to drain `unloadQueue` before calling `stop`.
- Maven publishing per `<loader>-<mcVersion>` artifact is configured via GitHub Pages (`pages`, `https://luckjmg.github.io/saddle/maven`); Modrinth is excluded because of its policy on AI-assisted projects.
- Planned work: compatibility for additional popular Minecraft version + mod loader combinations, a legacy Saddle edition for older Minecraft versions, and pre-built extensions for popular mods.
