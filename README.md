# Saddle

> [!WARNING]
> Work in progress. The Go command-line interface (CLI) and the loader-agnostic Java core are implemented, while Minecraft loader adapters, simulated player tools, and the optional client mod are under active development.

## Project description

Saddle is an agent-first harness and toolset for Minecraft mod development and modpack testing. With Saddle, coding agents interact with a local Minecraft instance as simulated players, run real gameplay actions beyond server commands, inspect server and world state, and load custom tools for any mod.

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

Server-side fake players handle fast gameplay and inspection tests inside the server process, while the optional client mod controls a real Minecraft client when tests require real client-server networking. To protect local development environments and prevent accidental exposure on production servers, the bridge enforces four guardrails:

* Disabled by default unless you set `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`.
* Bound strictly to `127.0.0.1` with `Host` header protection against DNS rebinding.
* Authenticated with a per-session 256-bit Bearer token stored in `session.json` with `0600` permissions.
* Restricted to an explicit allowlist of lowercase namespaced tool identifiers.

| Component | Status | Scope |
| --- | --- | --- |
| `cli` (`dev.saddle/cli`) | Implemented | Zero-dependency Go CLI (`status`, `tools`, `call`), `session.json` discovery, JSON output, and exit codes. |
| `mod/core` (`dev.saddle.core`) | Implemented | Pure-Java 21 bridge server, allowlisted tool registry, opt-in guard, session file, and extension API. |
| Server adapter (NeoForge 1.21.1) | Work in progress | Server lifecycle integration, state inspection, and lightweight server-side fake players. |
| Client mod | Planned | Real Minecraft client control for client-server networking tests. |

## Who this project is for

Saddle is intended for Minecraft mod developers and modpack authors who want coding agents to test gameplay interactions and server state in a local Minecraft session. It also serves developers who want to expose custom agent tools for their own mods or for third-party mods through `SaddleExtension`.

## Project dependencies

Before you use Saddle, make sure that you have Go 1.22 or newer for the `cli` module and Java 21 for the `mod/core` module. If Java 21 is not installed locally, the Gradle wrapper can download a Java 21 toolchain over the network.

## Instructions for using Saddle

Start with Saddle by building the CLI binary and running both test suites.

### Install Saddle

1. Clone the repository and open the repository root directory.

2. Build the CLI binary and run the Go and Gradle test suites.

    ```sh
    cd cli && go build ./cmd/saddle && go test ./...
    cd ../mod && ./gradlew :core:test
    ```

### Configure Saddle

1. Set `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true` before you start a host process that embeds `mod/core`. If you do not set either flag to `true`, `BridgeActivation` keeps the bridge disabled.

2. If `session.json` is outside `.saddle/session.json` or `run/.saddle/session.json`, set `SADDLE_SESSION` to its path or pass `--session`.

### Run Saddle

1. Query the local bridge with the CLI.

    ```sh
    ./cli/saddle status
    ./cli/saddle tools
    ./cli/saddle call <tool_name> --args '{"key":"value"}'
    ```

2. Read the exit code in scripts and agent loops: `0` means success, `1` means a tool or bridge error, `2` means invalid arguments, and `3` means a missing session, connection failure, or authentication failure.

3. Implement `dev.saddle.core.SaddleTool` and `dev.saddle.core.SaddleExtension`, then register your class in `META-INF/services/dev.saddle.core.SaddleExtension` to add tools from another mod or addon.

### Troubleshoot Saddle

| Issue | Solution |
| --- | --- |
| Exit code `3` with `session_not_found`. | Start the host process with `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`, or pass `--session`. |
| Exit code `3` with `invalid_session` or HTTP `401`/`403`. | Restart the session to regenerate `session.json`, and make sure that `host` is `127.0.0.1` or `localhost`. |
| Exit code `2` with `invalid_args`. | Place `--session` and `--timeout` before the subcommand, and pass a valid JSON object to `--args`. |

## Contributing guidelines

Keep changes small, follow Conventional Commits, and run `cd cli && go test ./...` and `cd mod && ./gradlew :core:test` before you commit.

## Terms of use

Saddle is licensed under the [MIT License](LICENSE).
