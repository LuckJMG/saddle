# Project Map

## Purpose
An agent-first harness and toolset for Minecraft mod development that lets an agent interact with Minecraft as a simulated player to test mods.

## Requirements
- Let an agent interact with Minecraft by simulating one or multiple concurrent players to test mod behavior during development and test modpacks.
- Cover normal player actions that server commands cannot perform, such as using items, placing and interacting with blocks, and attacking or killing entities.
- Keep built-in tools mod-agnostic and scoped by role: Saddle owns simulated-player body, actions, structured JSON state reads, and a single generic `server.command` (permission level 4, for closed local dev environments) instead of duplicating individual vanilla commands. Leave mod-specific diagnostics to external `SaddleExtension` plugins.
- Support easy extension so other developers and their agents can add tools for their own mods or for third-party mods in a modpack (without modifying Saddle or the third-party mods).
- Optimize the tool interface and ergonomics specifically for agent use.
- Keep execution efficient and secure.

## Components
- `cli/` (`saddle-cli`) [implemented]: Go stdlib-only CLI (`cli/cmd/saddle/main.go`, `cli/internal/saddle/`) supporting `status`, `tools`, and `call <tool> [--args '{...}']`, `--client` target flag (`SADDLE_CLIENT_SESSION` / `.saddle/client-session.json`), `session.json` discovery, loopback host validation, uniform JSON output, exit codes (`0`, `1`, `2`, `3`), and the loader-agnostic 20-tool live contract test suite (`TestAdapterContract` in `contract_test.go`).
- `mod/core` (`saddle-core`) [implemented]: pure-Java core (Java 17 bytecode baseline via `--release 17`, `mod/core/src/main/java/dev/saddle/core/`) with `SaddleTool`, `SaddleExtension`, `ExtensionContext`, `ExtensionLoadReport`, `ToolRegistry` (allowlist + isolated `ServiceLoader`), `BridgeActivation`, `SessionFile`, `BridgeServer`, `StandardTools` (canonical tool/error IDs), `LogBuffer`/`LogCapture`/`LogsTool` (WARN+ Log4j capture with cursor, Log4j 2.17.0 `compileOnly`), `ToolArgs` (shared JSON/math/range validators), and `MessageBuffer`.
- `mod/neoforge-1.21.1` (`saddle-neoforge-1.21.1`) [implemented]: thin NeoForge 21.1.84 / Minecraft 1.21.1 adapter (`mod/neoforge-1.21.1/src/main/java/dev/saddle/neoforge/`) with server bridge (`SaddleNeoForgeMod`, `ServerThreadRunner`, `SimulatedPlayerLookup`, 20 server/player tools including `server.logs`) and optional client bridge (`dev.saddle.neoforge.client`: `SaddleNeoForgeClientMod` on `Dist.CLIENT`, `ClientThreadRunner`, `ClientTools` with 10 client tools: `client.status`, `client.connect`, `client.disconnect`, `client.screenshot`, `client.keybinds`, `client.key`, `client.screen_state`, `client.screen_action`, `client.quit`, `client.logs` writing `.saddle/client-session.json`). Server side verified with 20-tool `TestAdapterContract`; all 9 client tools verified live (GUI-driven direct connect through `screen_action` click/type, `key` hold movement and jump, inventory open/close, `client.quit` clean shutdown). `SessionFile` deletes session files through a JVM shutdown hook, so SIGTERM leaves no stale file. SIGKILL still can. Documented third-party extension workflow in `docs/extensions.md`.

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
- Dedicated server shutdown hang root cause (proven in Minecraft 1.21.1 `ChunkMap.java` lines 387, 490, 505–511): Vanilla Minecraft bug triggered by rapid despawn + respawn in the same area followed by immediate `stop`. `ChunkMap.updateChunkScheduling` (line 387) pulls a `ChunkHolder` back out of `pendingUnloads` into `updatingChunkMap` without canceling its in-flight `scheduleUnload` callback in `unloadQueue`. When `stopServer` calls `processUnloads(() -> true)`, the stale callback checks `!isReadyForSaving()` (line 507, true while `generationRefCount > 0`) before checking `pendingUnloads.remove(...)` (line 511), and because `saveSync.isDone()` is true, `thenRunAsync(..., unloadQueue::add)` synchronously re-queues itself forever in a 100% CPU livelock. Verified experimentally: 3 rapid `TestAdapterContract` runs + waiting a few seconds of normal ticks before `stop` exited cleanly in <1s with code 0. Decision pending on whether to patch via a small Mixin in `mod/neoforge-1.21.1` or leave vanilla untouched.
- Maven/release publishing per `<loader>-<mcVersion>` artifact, and README refresh.
