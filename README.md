# Saddle

> [!WARNING]
> Work in progress. The Go CLI and loader-agnostic Java core are implemented, while Minecraft loader adapters, simulated player tools, and the optional client mod are under active development.

Saddle is an agent-first harness and toolset for Minecraft mod development and modpack testing. It lets coding agents interact with a local Minecraft instance as simulated players, run real gameplay actions beyond server commands, inspect server and world state, and load custom tools for any mod.

## Architecture

```mermaid
---
title: How an agent interacts with Minecraft through Saddle
config:
  layout: dagre
  theme: neutral
---
flowchart LR
  accTitle: Saddle architecture overview
  accDescr: A coding agent invokes the Go CLI, which sends authenticated local HTTP requests to the Java core bridge inside Minecraft. The bridge connects to the server adapter, optional client mod, and third-party extensions.

  agent["Coding Agent"] --> cli["Saddle CLI (Go)"]
  cli -- "127.0.0.1 HTTP+JSON" --> core["Bridge Core (mod/core)"]
  core --> server["Minecraft Server Adapter (WIP)"]
  core -. "Optional" .-> client["Minecraft Client Mod (Planned)"]
  ext["Mod Addons (SaddleExtension)"] -- "ServiceLoader" --> core

  classDef implemented fill:#e8f5e9,stroke:#2e7d32,color:#000
  classDef planned fill:#f5f5f5,stroke:#757575,color:#000
  class cli,core implemented
  class server,client planned
```

Server-side fake players handle fast gameplay and inspection tests inside the server process, while the optional client mod controls a real Minecraft client when tests require real client-server networking.

## Status

| Component | Status | Scope |
| --- | --- | --- |
| `cli` (`dev.saddle/cli`) | Implemented | Zero-dependency Go CLI (`status`, `tools`, `call`), `session.json` discovery, JSON output, and exit codes. |
| `mod/core` (`dev.saddle.core`) | Implemented | Pure-Java 21 bridge server, allowlisted tool registry, opt-in guard, session file, and extension API. |
| Server adapter (NeoForge 1.21.1) | Work in progress | Server lifecycle integration, state inspection, and lightweight server-side fake players. |
| Client mod | Planned | Real Minecraft client control for client-server networking tests. |

## Security defaults

The bridge enforces four guardrails so it never exposes a production server:

* Disabled by default unless you set `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`.
* Bound strictly to `127.0.0.1` with `Host` header protection against DNS rebinding.
* Authenticated with a per-session 256-bit Bearer token stored in `session.json` with `0600` permissions.
* Restricted to an explicit allowlist of lowercase namespaced tool identifiers.

## Quickstart

Requires Go 1.22 or newer for `cli`, and Java 21 for `mod/core` (the Gradle wrapper can download Java 21 if needed).

1. Build the CLI binary and run both test suites.

    ```sh
    cd cli && go build ./cmd/saddle && go test ./...
    cd ../mod && ./gradlew :core:test
    ```

2. Start a host process that embeds `mod/core` with `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`.

3. Query the local bridge with the CLI. If `session.json` is outside `.saddle/session.json` or `run/.saddle/session.json`, pass `--session` or set `SADDLE_SESSION`.

    ```sh
    ./cli/saddle status
    ./cli/saddle tools
    ./cli/saddle call <tool_name> --args '{"key":"value"}'
    ```

4. Read the exit code in scripts and agent loops: `0` means success, `1` means a tool or bridge error, `2` means invalid arguments, and `3` means a missing session, connection failure, or authentication failure.

## Extending Saddle

Implement `dev.saddle.core.SaddleTool` and `dev.saddle.core.SaddleExtension`, then register your class in `META-INF/services/dev.saddle.core.SaddleExtension`. The bridge loads extensions through `ServiceLoader`, so new tools appear automatically in `saddle tools` without modifying Saddle or third-party mods.

## Contributing

Keep changes small, follow Conventional Commits, and run `cd cli && go test ./...` and `cd mod && ./gradlew :core:test` before you commit.

## License

Saddle is licensed under the [MIT License](LICENSE).
