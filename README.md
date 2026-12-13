# Saddle

> [!WARNING]
> Saddle is a work in progress. The Go command-line interface (CLI) and the loader-agnostic Java core bridge are implemented, while the Minecraft loader adapters, simulated player tools, and optional client mod are under active development.

## Project description

Saddle is an agent-first harness and toolset for Minecraft mod development and modpack testing. With Saddle, coding agents interact with a local Minecraft instance as one or multiple concurrent simulated players, so developers can test mod behavior without manual playtesting. Beyond normal server commands, Saddle aims to cover real player actions such as using items, placing and interacting with blocks, and attacking entities, while also letting agents inspect server and world state such as entity distribution per player and mob caps.

To balance speed with fidelity, Saddle uses a hybrid simulation architecture. Lightweight server-side fake players and server inspection tools handle fast iteration inside the server process, while an optional Saddle client mod controls a real Minecraft client when tests require real client-server networking. A loader-agnostic Java core separates the bridge protocol, security guards, and tool registry from thin Minecraft loader adapters, starting with Minecraft 1.21.1 on NeoForge. Agents interact with the running game through a zero-dependency Go CLI that discovers registered tools dynamically over a local HTTP and JSON bridge.

Saddle is designed to be extensible, because mod developers and modpack authors often need actions specific to their own mods or to third-party mods. Developers can implement `SaddleTool` and `SaddleExtension` in a separate addon and register the extension with Java `ServiceLoader`, so new tools become available to the CLI without modifying Saddle or the third-party mods.

Security and isolation shape the bridge, since an agent harness must never expose a production server. The bridge stays disabled by default until you opt in with a system property or an environment variable, binds strictly to `127.0.0.1`, makes sure that the `Host` header targets localhost to prevent DNS rebinding, and authenticates each session with a 256-bit Bearer token stored in a `session.json` file with owner-only permissions. In addition, the tool registry enforces an explicit allowlist of lowercase namespaced tool identifiers, so unregistered calls fail with HTTP `404`.

The table below summarizes the current development status of each component:

| Component | Status | Scope |
| --- | --- | --- |
| `cli` (`dev.saddle/cli`) | Implemented | Zero-dependency Go CLI with `status`, `tools`, and `call` commands, `session.json` discovery, loopback validation, uniform JSON output, and structured exit codes. |
| `mod/core` (`dev.saddle.core`) | Implemented | Pure-Java 21 core with `SaddleTool`, `SaddleExtension`, allowlisted `ToolRegistry`, opt-in `BridgeActivation`, `SessionFile`, and loopback `BridgeServer`. |
| Minecraft server adapter (NeoForge 1.21.1) | Work in progress | Server lifecycle integration, thread-safe tool execution, server inspection tools, and lightweight server-side fake players. |
| Optional Minecraft client mod | Planned | Real Minecraft client control for end-to-end client-server networking tests. |

## Who this project is for

Saddle is intended for Minecraft mod developers and modpack authors who want coding agents to test gameplay interactions and server state in a local Minecraft session. It also serves developers who want to expose custom agent tools for their own mods or for third-party mods inside a modpack through the `SaddleExtension` interface.

## Project dependencies

Before you build or test Saddle, make sure that you have Go 1.22 or newer for the `cli` module and Java 21 for the `mod/core` module. If Java 21 is not installed locally, the Gradle wrapper can download a Java 21 toolchain over the network.

## Instructions for using Saddle

Start with Saddle by building the CLI binary and running the test suites for the implemented modules.

### Install Saddle

1. Clone the repository to your local machine and open the repository root directory.

2. Build the `saddle` CLI binary from the `cli` directory.

    ```sh
    cd cli && go build ./cmd/saddle
    ```

3. Run the Go test suite to make sure that the CLI passes all tests.

    ```sh
    cd cli && go test ./...
    ```

4. Run the Gradle test suite from the `mod` directory to make sure that `mod/core` builds and passes all tests.

    ```sh
    cd mod && ./gradlew :core:test
    ```

### Configure Saddle

1. Set `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true` before you start a host process that embeds `mod/core`. If you do not set either flag to `true`, `BridgeActivation` keeps the bridge disabled.

2. If your `session.json` file is outside the default search paths, set the `SADDLE_SESSION` environment variable to its file path. Otherwise, the CLI searches upward from the current working directory for `.saddle/session.json` and `run/.saddle/session.json`.

### Run Saddle

1. Query the health of a running local bridge.

    ```sh
    ./cli/saddle status
    ```

2. List all allowlisted tools registered on the active bridge.

    ```sh
    ./cli/saddle tools
    ```

3. Call a registered tool with a JSON object of arguments.

    ```sh
    ./cli/saddle call <tool_name> --args '{"key":"value"}'
    ```

4. If you want to override session discovery or the default 15-second HTTP timeout, pass global flags before the subcommand.

    ```sh
    ./cli/saddle --session /path/to/session.json --timeout 30s status
    ```

5. Read the CLI exit code in scripts and agent loops to classify each result:

| Exit code | Meaning |
| --- | --- |
| `0` | The command succeeded with a 2xx HTTP response. |
| `1` | The bridge returned a tool error or a non-auth HTTP error. |
| `2` | The command arguments or JSON payload are invalid. |
| `3` | The CLI cannot find `session.json`, connect to the bridge, or authenticate. |

6. Implement `dev.saddle.core.SaddleTool` and `dev.saddle.core.SaddleExtension` to add custom tools from another mod or addon. Register your extension class in `META-INF/services/dev.saddle.core.SaddleExtension`.

### Troubleshoot Saddle

| Issue | Solution |
| --- | --- |
| The CLI exits with code `3` and `session_not_found`. | Start the host process with `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`, or pass `--session` with the path to `session.json`. |
| The CLI exits with code `3` and `invalid_session`. | Make sure that `session.json` contains a valid JSON object with `host` set to `127.0.0.1` or `localhost`, a valid `port`, and a non-empty `token`. |
| The bridge returns HTTP `401` or `403`. | Restart the session to regenerate `session.json`, and make sure that requests target `127.0.0.1` or `localhost`. |
| The CLI exits with code `2` and `invalid_args`. | Place `--session` and `--timeout` before the subcommand, and pass a valid JSON object to `--args`. |

## Contributing guidelines

Contributions must stay small, scoped to a single logical change, and follow Conventional Commits. Before you commit a change, run `cd cli && go test ./...` and `cd mod && ./gradlew :core:test` to make sure that all tests pass.

## Terms of use

Saddle is licensed under the [MIT License](LICENSE).
