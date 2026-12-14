<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/logo/saddle-wordmark-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="docs/logo/saddle-wordmark-light.svg">
    <img alt="Saddle" src="docs/logo/saddle-wordmark-dark.svg" width="420">
  </picture>
</h1>

## Project description

When you develop a Minecraft mod or modpack with a coding agent, the agent can edit code and read console output, yet it cannot test how the game behaves during play. With Saddle, a coding agent joins your local Minecraft session as a simulated player, interacts with blocks, items, entities, and containers, inspects warnings and errors from the game, and verifies changes directly.

[![Saddle demo: the CLI drives a simulated player in a live Minecraft session](docs/saddle-demo.gif)](docs/saddle-demo.mp4)

In the demo, the Saddle CLI spawns a simulated player in a live NeoForge 1.21.1 session. The player walks to an ore, mines it at the real destroy speed, and takes items from a chest. The real Minecraft client shows each action.

```mermaid
---
title: How a coding agent tests Minecraft with Saddle
config:
  layout: dagre
  theme: neutral
---
flowchart LR
  accTitle: Saddle workflow overview
  accDescr: A coding agent sends commands through the Saddle CLI over a loopback connection to the Saddle bridge in a local Minecraft server or client. The server bridge drives simulated players and exposes game state and logs, and extensions add custom tools. The client bridge controls the camera, screens, and screenshots.

  agent["Coding Agent"] --> cli["Saddle CLI"] --> bridge["Saddle Bridge<br>Loopback HTTP and JSON"]

  subgraph server_side["Server testing"]
    server["Local Minecraft Server"]
    players["Simulated Players"]
    logs["Game State and Logs"]
  end

  subgraph client_side["Client testing"]
    client["Local Minecraft Client"]
    visual["Camera, Screens, and Screenshots"]
  end

  bridge --> server
  bridge --> client
  ext["Saddle Extensions"] --> bridge
  server --> players
  server --> logs
  client --> visual

  classDef focus fill:#dae8fc,stroke:#6c8ebf,color:#000
  classDef context fill:#f5f5f5,stroke:#666666,color:#000
  class cli,server,players,logs,client,visual focus
  class agent,ext,bridge context
```

Saddle helps you test both server logic and client behavior without changing how Minecraft works. Most tests run fast inside the server process through simulated players that mods treat as real players. When a test needs screens, keybinds, resource reloads, or screenshots, the same Saddle jar also drives a real Minecraft client through its client bridge, with the same CLI. For large modpacks, Saddle includes a subset command that builds a minimal test `mods/` folder with only the mods and dependencies needed for the current test.

If your mod introduces custom mechanics, you can expose your own tools through a Saddle extension without modifying Saddle or third-party mods. Saddle is built strictly for local development and testing, so it stays disabled by default, accepts connections only from the local machine, and requires a per-session authentication token. It focuses on in-game testing and leaves building, launching, and downloading mods to Gradle, your launcher, or your modpack manager.

## Who this project is for

Saddle is intended for Minecraft mod developers and modpack authors who work with coding agents and want those agents to test gameplay in a real local Minecraft session. It is also for developers who want to expose custom agent tools for their own mods or for third-party mods in a modpack.

## Project dependencies

Before you use Saddle, make sure that you have these tools installed:

* Go 1.22 or newer to build the Saddle command-line interface (CLI).
* Java 21 for Minecraft 1.21.1 mods (NeoForge or Fabric) or Java 17 for Minecraft 1.20.1 mods (Fabric or Forge). If the matching JDK is not installed locally, the Gradle wrapper downloads it automatically.
* A local Minecraft server, a client, or both, running NeoForge 1.21.1, Fabric 1.21.1, Fabric 1.20.1, or Forge 1.20.1.

## Instructions for using Saddle

Start with Saddle by building the CLI and the NeoForge mod, enabling Saddle on your local test server, and running your first tool call.

### Install Saddle

1. Clone this repository and open the repository root directory.

2. Build the Saddle CLI binary.

    ```sh
    cd cli && go build ./cmd/saddle
    ```

3. Build the mod jar for your loader and Minecraft version.

    ```sh
    cd ../mod && ./gradlew :neoforge:1.21.1:build
    # Other supported adapters:
    # ./gradlew :fabric:1.21.1:build
    # ./gradlew :fabric:1.20.1:build
    # ./gradlew :forge:1.20.1:build
    ```

4. Copy the built jar from `mod/<loader>/<version>/build/libs/` into the `mods/` directory of your test server or client.

Alternatively, add the Saddle Maven repository on GitHub Pages in Gradle to consume `saddle-core` (for extensions) or any adapter jar without building from source:

```kotlin
repositories {
    maven("https://luckjmg.github.io/saddle/maven")
}

dependencies {
    compileOnly("dev.saddle:saddle-core:1.0.0")
    // Adapter artifacts:
    // dev.saddle:saddle-neoforge-1.21.1:1.0.0
    // dev.saddle:saddle-fabric-1.21.1:1.0.0
    // dev.saddle:saddle-fabric-1.20.1:1.0.0
    // dev.saddle:saddle-forge-1.20.1:1.0.0
}
```

### Configure Saddle

1. Set `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true` before you start your local test server or client. If neither flag is `true`, Saddle stays disabled.

2. If your server session file is not in `.saddle/session.json` or `run/.saddle/session.json`, pass `--session` or set `SADDLE_SESSION`.

3. To test the client, start a Minecraft client with the same jar and the same enable flag, and pass `--client` before the subcommand to target the client session.

### Run Saddle

1. Wait until your running server is ready to accept commands.

    ```sh
    ./cli/saddle --timeout 120s wait ready
    ```

2. List all available tools, including any loaded mod extensions.

    ```sh
    ./cli/saddle tools
    ```

3. Spawn a simulated player and inspect its state.

    ```sh
    ./cli/saddle call player.spawn --args '{"name":"Bot1"}'
    ./cli/saddle call player.state --args '{"name":"Bot1"}'
    ```

4. If you work with a large modpack, create a smaller test `mods/` directory with transitive dependencies before you start Minecraft.

    ```sh
    ./cli/saddle subset --from ./pack/mods --to ./test-run/mods --include saddle,mymod --clean
    ```

### Server tools

The server bridge registers these tools on every supported adapter. Run `saddle tools` to see the arguments of each tool. A simulated player runs at most one action at a time, and a new action cancels the current one.

| Tool | Description |
| --- | --- |
| `server.status` | Returns the Minecraft version, the players, the dimensions, and the tick time. |
| `server.command` | Runs a command as the server at permission level 4. |
| `server.logs` | Returns captured WARN and ERROR log entries after a cursor. |
| `server.wait_ticks` | Waits for a number of server ticks. |
| `player.spawn` | Spawns a simulated player. On Minecraft 1.21.1, the optional `viewDistance` (2 to 32 chunks, default: the server view distance) sets the entity tracking range. |
| `player.list` | Lists the simulated players. |
| `player.state` | Returns the position, health, food, inventory, held items, experience, effects, and the block in view of a simulated player. The `lookingAt` field has `type: "miss"` when no block is within reach. |
| `player.chat` | Sends a chat message as a simulated player through the vanilla chat handler, so the chat events of the loader fire. The server must not enforce secure chat profiles. |
| `player.messages` | Returns the chat and action bar messages that a simulated player received. |
| `player.despawn` | Disconnects a simulated player. |
| `player.respawn` | Respawns a dead simulated player at its spawn point. |
| `player.command` | Runs a command with a simulated player as the source and the permission level of that player. Use `server.command` with `op` to change the level. |
| `player.walk` | Starts to walk a simulated player in a straight line to a target with vanilla gravity, collision, fall damage, and 1-block jumps. If `sneaking` is true, the player walks slower and does not fall off edges. The action fails if the player rides an entity, gets stuck, or does not arrive within `maxTicks`. |
| `player.interact_block` | Uses the held item on a block face. The tool rejects a block out of vanilla reach with `invalid_args`, unless `ignoreReach` is true. |
| `player.use_item` | Uses the held item, optionally for a number of ticks. |
| `player.select_slot` | Selects a hotbar slot. |
| `player.attack_entity` | Attacks an entity. The tool rejects an entity out of vanilla reach with `invalid_args`, unless `ignoreReach` is true. |
| `player.interact_entity` | Interacts with an entity. The tool rejects an entity out of vanilla reach with `invalid_args`, unless `ignoreReach` is true. |
| `player.break_block` | Mines a block through the vanilla destroy actions with the held item at the real destroy speed. The default mode returns `running`, and `player.wait_action` returns the result after the block breaks and the 5-tick destroy delay of the client. With `instant: true`, the block breaks at once in the same call. The tool rejects a block out of vanilla reach with `invalid_args`, unless `ignoreReach` is true. `face` and `maxTicks` apply only to the default mode. |
| `player.wait_action` | Waits until the current or last action (`player.walk` or `player.break_block`) of a simulated player ends, and returns its status: `completed`, `failed`, or `canceled`. |
| `player.cancel_action` | Cancels the running action of a simulated player. |
| `world.nearby` | Lists blocks and entities within 16 blocks of a point. |
| `world.entity_count` | Counts the loaded entities by type in one dimension or in all dimensions. |
| `container.state` | Returns the slots of the open container. |
| `container.click` | Clicks a container slot. |
| `container.close` | Closes the open container. |

To teleport or aim a simulated player, run the vanilla `tp` command with `server.command`, for example `execute in minecraft:the_nether run tp Bot1 10 64 10 90 0` or `tp Bot1 ~ ~ ~ facing 5 64 5`. Use `player.walk` for movement with physics.

To read the NBT of a block entity or an entity, run the vanilla `data get` command with `server.command`, for example `data get block x y z Items[0]` or `data get entity <uuid> Health`.

To drop an item from hotbar slot `n` (`0` to `8`) while the inventory menu is open, call `player.select_slot` with `slot: n` and `container.click` with `slot: 36+n` and `clickType: "throw"` (`button: 0` drops one item, and `button: 1` drops the whole stack).

The client bridge is part of the same Saddle jar. When you enable Saddle in a Minecraft client, it registers the `client.*` tools for the camera, keybinds, screens, screenshots, and resource reloads. Use `--client` to call them.

### Troubleshoot Saddle

| Issue | Solution |
| --- | --- |
| The CLI reports `session_not_found`. | Start the server or client with `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`, or pass `--session`. |
| The CLI reports `connection_error`. | Make sure that Minecraft is running. A forced process kill can leave an old `session.json` file behind. |
| The CLI reports `invalid_args`. | Place `--client`, `--session`, and `--timeout` before the subcommand, and pass a valid JSON object to `--args`. |
| A custom extension tool does not appear in `saddle tools`. | Check `server.logs` or `latest.log` for extension load errors, and follow [Write a Saddle extension](docs/extensions.md). |
| A Minecraft 1.21.1 server hangs when stopping after rapid player respawn. | Wait about 40 ticks with `server.wait_ticks` before running `stop`, because vanilla Minecraft 1.21.1 can livelock during chunk unload. |

## Contributing guidelines

Keep changes small, follow Conventional Commits, and follow the tool design principles in [AGENTS.md](AGENTS.md) (do not duplicate vanilla commands or existing tools, keep built-in tools mod-agnostic, enforce vanilla reach checks, keep JSON output schemas consistent, and never patch vanilla Minecraft behavior). Run the Go and Gradle test suites before you commit.

```sh
cd cli && go test ./...
cd ../mod && ./gradlew :core:test :neoforge:1.21.1:build :fabric:1.21.1:build :fabric:1.20.1:build :forge:1.20.1:build
```

## Planned work

- Support additional popular Minecraft version and mod loader combinations.
- Add a legacy Saddle edition for older Minecraft versions.
- Publish pre-built extensions for popular mods.

## Additional documentation

* [Changelog](CHANGELOG.md) lists the notable changes of each release.
* [Write a Saddle extension](docs/extensions.md) explains how to add custom tools for any mod.
* [AGENTS.md](AGENTS.md) documents the repository layout, build commands, and test suites for contributors and coding agents.

## Terms of use

Saddle is licensed under the [MIT License](LICENSE).
