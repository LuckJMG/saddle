# Saddle

## Project description

Saddle is a local test harness and toolset for Minecraft mod development and modpack testing. With Saddle, coding agents control simulated players inside a Minecraft server, execute gameplay actions beyond console commands, inspect world and container state, read structured warning and error logs, and load custom tools for any mod. When a test needs real client rendering, keybinds, screens, or client-server networking, Saddle also provides an optional bridge inside the Minecraft client process.

```mermaid
---
title: How a coding agent interacts with Minecraft through Saddle
config:
  layout: dagre
  theme: neutral
---
flowchart LR
  accTitle: Saddle architecture overview
  accDescr: A coding agent invokes the Go CLI, which sends authenticated local HTTP requests to the server bridge or the optional client bridge inside Minecraft. The server bridge loads the NeoForge adapter and third-party SaddleExtension jars.

  agent["Coding Agent"] --> cli["Saddle CLI (Go)"]
  cli -- "127.0.0.1 HTTP" --> server_bridge["Bridge Core (mod/core)"]
  cli -. "--client HTTP" .-> client_bridge["Bridge Core (mod/core)"]

  subgraph server_jvm ["Minecraft Server"]
    server_bridge --> server_adapter["NeoForge Adapter (21 tools)"]
    ext["Extensions (SaddleExtension)"] -- "ServiceLoader" --> server_bridge
  end

  subgraph client_jvm ["Minecraft Client (Optional)"]
    client_bridge --> client_adapter["Client Adapter (13 tools)"]
  end

  classDef focus fill:#dae8fc,stroke:#6c8ebf,color:#000
  classDef context fill:#f5f5f5,stroke:#666666,color:#000
  class cli,server_bridge,server_adapter focus
  class agent,ext,client_bridge,client_adapter context
```

Saddle runs server-side simulated players as full `ServerPlayer` instances registered in `PlayerList`, so mods interact with them as normal players while tests avoid the cost of launching a graphical client. For visual checks, resource reloads, and real networking, the same NeoForge jar registers a client bridge on `Dist.CLIENT`.

Saddle is designed only for closed local development and testing environments, so it must never be enabled on production servers. To prevent accidental exposure, the bridge enforces four guardrails:

* Disabled by default unless you set `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`.
* Bound strictly to `127.0.0.1` with `Host` header validation against Domain Name System (DNS) rebinding.
* Authenticated with a per-session 256-bit Bearer token stored in `session.json` or `client-session.json` with `0600` permissions.
* Restricted to an allowlist of lowercase namespaced tool names.

Saddle keeps its scope focused on in-game interaction and test preparation, because existing tools already handle build and download tasks well. Saddle does not patch vanilla Minecraft behavior, launch Gradle or Minecraft processes, or download mods, loaders, or Minecraft versions from Modrinth or CurseForge. You manage project setup with Gradle, a launcher, or `packwiz`, and Saddle takes over from test subset creation through live interaction.

Table 1. Saddle repository modules by runtime and scope

| Module | Runtime | Scope |
| --- | --- | --- |
| `cli` (`dev.saddle/cli`) | Go 1.22+ (standard library only) | Command-line interface (CLI) with `status`, `tools`, `call`, `wait`, `subset`, `--client`, session discovery, and exit codes. |
| `mod/core` (`dev.saddle.core`) | Java 17 bytecode baseline | Loopback HTTP+JSON bridge server, allowlisted tool registry, opt-in guard, session file, Log4j log capture, tick waiter, and `SaddleExtension` API. |
| `mod/neoforge-1.21.1` | Java 21, NeoForge 21.1.84, Minecraft 1.21.1 | Server bridge with 21 tools and optional `Dist.CLIENT` bridge with 13 tools, packaged in one mod jar with `mod/core` embedded. |

## Who this project is for

Saddle is intended for Minecraft mod developers and modpack authors who use coding agents to test gameplay, server state, client screens, and mod interactions in a local Minecraft session. It also serves developers who want to expose mod-specific inspection or action tools through `SaddleExtension` without modifying Saddle or third-party mods.

## Project dependencies

Before you build or run Saddle, make sure that your environment has these tools:

* Go 1.22 or newer to build and test the `cli` module.
* Java 21 to build and run `mod/neoforge-1.21.1`. If Java 21 is not installed locally, the Gradle wrapper downloads a Java 21 toolchain over the network.
* A local Minecraft development workspace or NeoForge 1.21.1 server or client instance when you run live tests.

The `mod/core` module compiles to Java 17 bytecode with `--release 17`, so the same core artifact runs across Java Virtual Machine (JVM) versions used by Minecraft 1.18 through 26.1+.

## Instructions for using Saddle

Start with Saddle by building the CLI binary, running the offline tests, and building the NeoForge mod jar.

### Install Saddle

1. Clone the repository and open the repository root directory.

2. Build the CLI binary and run the Go unit tests.

    ```sh
    cd cli && go build ./cmd/saddle && go test ./...
    ```

3. Run the core Java unit tests and build the NeoForge 1.21.1 mod jar.

    ```sh
    cd ../mod && ./gradlew :core:test :neoforge-1.21.1:build
    ```

4. Copy the built jar from `mod/neoforge-1.21.1/build/libs/` into the `mods/` directory of your test server or client.

### Configure Saddle

1. Set `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true` before you start the test server or client. If neither flag is `true`, `BridgeActivation` keeps both bridges disabled.

2. If your server `session.json` is outside `.saddle/session.json` or `run/.saddle/session.json`, set `SADDLE_SESSION` or pass `--session`.

3. If you target the client bridge, pass `--client` before the subcommand. If `client-session.json` is outside `.saddle/client-session.json` or `run/.saddle/client-session.json`, set `SADDLE_CLIENT_SESSION` or pass `--session`.

### Run Saddle

1. Wait until the server or client bridge accepts requests.

    ```sh
    ./cli/saddle --timeout 120s wait ready
    ./cli/saddle --client --timeout 120s wait ready
    ```

2. Check bridge health and list all registered tools, including loaded extensions.

    ```sh
    ./cli/saddle status
    ./cli/saddle tools
    ./cli/saddle --client tools
    ```

3. Call a built-in or extension tool with a JSON object in `--args`.

    ```sh
    ./cli/saddle call player.spawn --args '{"name":"Bot1"}'
    ./cli/saddle call server.wait_ticks --args '{"ticks":20}'
    ./cli/saddle --client call client.screenshot --args '{"name":"hud"}'
    ```

4. If you test a large modpack, create a minimal test `mods/` directory with transitive dependencies before you launch Minecraft.

    ```sh
    ./cli/saddle subset --from ./pack/mods --to ./test-run/mods --include saddle,mymod --clean
    ```

    Pass `--copy` if your filesystem does not support symbolic links.

5. Read the CLI exit code in scripts and agent loops. Exit code `0` means success, `1` means a tool or bridge error, `2` means invalid arguments, and `3` means a missing session, connection failure, timeout, or authentication failure.

Table 2. Built-in tools in `mod/neoforge-1.21.1` by bridge and group

| Bridge and group | Count | Tools |
| --- | ---: | --- |
| All built-in tools | 34 | Server bridge (21) and optional client bridge (13) |
| Server bridge | 21 | Registered when the server starts |
|   Server control | 4 | `server.status`, `server.command`, `server.logs`, `server.wait_ticks` |
|   Player lifecycle | 5 | `player.spawn`, `player.list`, `player.state`, `player.messages`, `player.despawn` |
|   World interaction | 9 | `player.move`, `player.interact_block`, `player.use_item`, `player.break_block`, `player.select_slot`, `player.drop_item`, `player.attack_entity`, `player.interact_entity`, `world.nearby` |
|   Containers | 3 | `container.state`, `container.click`, `container.close` |
| Client bridge (`--client`) | 13 | Registered on `Dist.CLIENT` |
|   Session and lifecycle | 6 | `client.status`, `client.connect`, `client.disconnect`, `client.reload_resources`, `client.quit`, `client.logs` |
|   Input and camera | 4 | `client.keybinds`, `client.key`, `client.look`, `client.wait_ticks` |
|   Screens and capture | 3 | `client.screen_state`, `client.screen_action`, `client.screenshot` |

#### Iterate faster during development

Restarting Minecraft is the slowest part of mod development, so choose the lightest reload path that matches your change.

Table 3. Development iteration paths by type of change

| Change type | Fastest path | Restart required |
| --- | --- | --- |
| Datapacks, recipes, tags, loot tables | Call `server.command` with `reload` | No |
| Textures, models, blockstates, language files | Call `client.reload_resources` on the client bridge | No |
| Java method bodies | Run unit tests first, or attach a Java Debug Wire Protocol (JDWP) debugger for HotSwap | No |
| Registries, classes, mixins, network packets | Stop with `server.command` (`stop`) or `client.quit`, wait with `saddle wait stopped`, rebuild, and wait with `saddle wait ready` | Yes |

### Troubleshoot Saddle

Table 4. Common Saddle issues and solutions

| Issue | Solution |
| --- | --- |
| Exit code `3` with `session_not_found`. | Start the server or client with `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`, or pass `--session`. |
| Exit code `3` with `connection_error`. | Make sure that the Minecraft process is running. A `SIGKILL` leaves a stale `session.json` file that Saddle removes on normal shutdown. |
| Exit code `3` with `invalid_session` or HTTP `401`/`403`. | Restart the session to regenerate `session.json`, and make sure that `host` is `127.0.0.1` or `localhost`. |
| Exit code `2` with `invalid_args`. | Place `--client`, `--session`, and `--timeout` before the subcommand, and pass a valid JSON object to `--args`. |
| Extension tool does not appear in `saddle tools`. | Check `server.logs` or `latest.log` for `Failed to load Saddle extension`, and make sure that `META-INF/services/dev.saddle.core.SaddleExtension` and `META-INF/neoforge.mods.toml` exist. |

#### Known limitation in Minecraft 1.21.1

In vanilla Minecraft 1.21.1, calling `stop` immediately after despawning and respawning a player in the same area can trigger a shutdown livelock in `ChunkMap.processUnloads`. Saddle does not patch vanilla Minecraft code, so wait a short tick window before stopping the server when a test despawns and respawns players rapidly.

```sh
./cli/saddle call server.wait_ticks --args '{"ticks":40}'
./cli/saddle call server.command --args '{"command":"stop"}'
./cli/saddle --timeout 60s wait stopped
```

## Contributing guidelines

Keep changes small and scoped, follow Conventional Commits, and run the offline test suites before you commit.

```sh
cd cli && go vet ./... && go test ./...
cd ../mod && ./gradlew :core:test :neoforge-1.21.1:build
```

When you change server adapter tools, also run the live contract test suite against a running NeoForge 1.21.1 server.

```sh
cd cli && SADDLE_CONTRACT_SESSION=/path/to/.saddle/session.json go test -v -count=1 -run TestAdapterContract ./internal/saddle
```

## Additional documentation

* [Write a Saddle extension](docs/extensions.md) explains how to implement, package, and verify custom `SaddleExtension` tools.
* [AGENTS.md](AGENTS.md) summarizes repository layout, build commands, and working conventions for coding agents.

## Terms of use

Saddle is licensed under the [MIT License](LICENSE).
