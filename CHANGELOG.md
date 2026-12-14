# Changelog

This file lists the notable changes of each Saddle release, with the newest release first. Saddle uses [Semantic Versioning](https://semver.org/).

## Unreleased

### Breaking changes

* Merged `player.mine` into `player.break_block`, which now mines with progress by default and accepts `instant: true` for instant breaking. Reach is checked at call time on the server thread for both modes. ([ad04f91](https://github.com/LuckJMG/saddle/commit/ad04f91))
* Removed `player.drop_item`. Drop hotbar items with `container.click` using `clickType: "throw"` (`button: 0` for one item, `button: 1` for the full stack). ([27b062b](https://github.com/LuckJMG/saddle/commit/27b062b))
* Unified JSON output schemas across server and client tools: `player.break_block` returns `name`, `action`, `status`, optional `reason`, `ticks`, `x`, `y`, `z`, `previousBlock`, and `block` in both modes (removing `destroyed` and `minedBlock`), `player.list` returns an object with `count` and `players`, `world.nearby`, `player.attack_entity`, and `player.interact_entity` use `entityType`, `container.state` uses `slot` instead of `index`, `player.state` always includes `lookingAt` with `type: "block"` or `type: "miss"`, and `client.look` returns `lookingAt` instead of `target`. ([bb3b129](https://github.com/LuckJMG/saddle/commit/bb3b129))

### Added

* Added `SaddleTool.of` so extensions and adapters can register stateless tools without anonymous subclasses. ([91bc02b](https://github.com/LuckJMG/saddle/commit/91bc02b))
* Configured the Saddle mod icon across all four loaders and added adaptive SVG wordmark logos to the README. ([dbd8e4f](https://github.com/LuckJMG/saddle/commit/dbd8e4f), [c8eaa86](https://github.com/LuckJMG/saddle/commit/c8eaa86))

### Fixed

* Preserved `horizontalCollision` across server ticks in `player.walk` so simulated players reliably jump 1-block steps instead of stalling. ([c8553fc](https://github.com/LuckJMG/saddle/commit/c8553fc))
* Hardened `SessionFile` atomic writes, `BridgeServer` request limits, buffer bounds, extension loading, `MainThreadRunner` task cancellation on timeout or interruption, common tool validation and cleanup, CLI `subset` jar and TOML parsing, and `release-notes.sh` tag validation. ([0bb4e52](https://github.com/LuckJMG/saddle/commit/0bb4e52), [fb22af3](https://github.com/LuckJMG/saddle/commit/fb22af3), [c738f19](https://github.com/LuckJMG/saddle/commit/c738f19), [d188863](https://github.com/LuckJMG/saddle/commit/d188863), [7f88d6d](https://github.com/LuckJMG/saddle/commit/7f88d6d))

## 1.0.0 - 2026-12-14

### Release highlights

* Four adapters: Saddle runs on NeoForge 1.21.1, Fabric 1.21.1, Fabric 1.20.1, and Forge 1.20.1 from one shared code base for each Minecraft version.
* Simulated players: a coding agent spawns players that mods treat as real players, and uses them to interact with blocks, items, entities, and containers within vanilla reach.
* Realistic player actions: `player.walk` and `player.mine` move and mine with the vanilla physics and destroy speed, so tests can check collision, fall damage, and mining progress.
* Small tool catalog: the server bridge has 28 tools. For teleports and NBT reads, an agent runs the vanilla `tp` and `data get` commands through `server.command`.
* Optional client bridge: a local client exposes the camera, keybinds, screens, screenshots, and resource reloads for tests that need the client.
* Extensions: other mods add their own tools to the bridge without a change to Saddle.

### Added

* Added the core bridge, a local HTTP and JSON server that is disabled unless the user enables it, accepts only local connections, and requires a token for each session. ([05089cb](https://github.com/LuckJMG/saddle/commit/05089cb))
* Added the Saddle CLI with the `status`, `tools`, and `call` commands, JSON output, and structured exit codes. ([d610bf3](https://github.com/LuckJMG/saddle/commit/d610bf3))
* Added the NeoForge 1.21.1 adapter. ([d9e39b1](https://github.com/LuckJMG/saddle/commit/d9e39b1))
* Added the Fabric 1.20.1 adapter. ([a762cdf](https://github.com/LuckJMG/saddle/commit/a762cdf))
* Added the Fabric 1.21.1 adapter. ([75391e4](https://github.com/LuckJMG/saddle/commit/75391e4))
* Added the Forge 1.20.1 adapter. ([5af83f8](https://github.com/LuckJMG/saddle/commit/5af83f8))
* Added the simulated player tools for spawn, list, state, and despawn. ([1aff693](https://github.com/LuckJMG/saddle/commit/1aff693))
* Added `player.interact_block`, `player.use_item`, and `world.nearby`. ([159f225](https://github.com/LuckJMG/saddle/commit/159f225))
* Added the inventory, entity, and block break tools. ([7de183c](https://github.com/LuckJMG/saddle/commit/7de183c))
* Added `player.respawn`, which respawns a dead simulated player through the vanilla respawn request, so the respawn events of the loader fire. ([d3ed3ad](https://github.com/LuckJMG/saddle/commit/d3ed3ad))
* Added `player.command`, which runs a command with the simulated player as the source and the permission level of that player. ([e77e7f0](https://github.com/LuckJMG/saddle/commit/e77e7f0))
* Added `player.chat`, which sends an unsigned chat message through the vanilla chat handler. The tool rejects servers that enforce secure chat profiles, because a simulated player cannot sign chat. ([0991331](https://github.com/LuckJMG/saddle/commit/0991331))
* Added `player.walk`, which walks a simulated player in a straight line to a target with vanilla gravity, collision, fall damage, and 1-block jumps. With the optional `sneaking` argument, the player walks slower and does not fall off edges. ([a163221](https://github.com/LuckJMG/saddle/commit/a163221), [97b7ed9](https://github.com/LuckJMG/saddle/commit/97b7ed9))
* Added `player.mine`, which mines a block with the held item at the real destroy speed and ends after the 5-tick destroy delay of the client. Each player runs one action at a time, and `player.wait_action` and `player.cancel_action` wait for or cancel the action. ([69c011b](https://github.com/LuckJMG/saddle/commit/69c011b))
* Added vanilla reach checks to `player.interact_block`, `player.break_block`, `player.attack_entity`, and `player.interact_entity`. The optional `ignoreReach` argument skips the check. ([3f1945c](https://github.com/LuckJMG/saddle/commit/3f1945c))
* Added `world.entity_count`, which counts the loaded entities by type in one dimension or in all dimensions. ([7801c04](https://github.com/LuckJMG/saddle/commit/7801c04))
* Added the held items, the experience, the active effects, and the block in view to `player.state`. ([fc072c6](https://github.com/LuckJMG/saddle/commit/fc072c6))
* Added the optional `viewDistance` argument to `player.spawn` on Minecraft 1.21.1. The default is the server view distance. The Minecraft 1.20.1 adapters reject the argument, because that version has no view distance for each player. ([84a3608](https://github.com/LuckJMG/saddle/commit/84a3608))
* Added the container tools `container.state`, `container.click`, and `container.close`. ([e0d6c6e](https://github.com/LuckJMG/saddle/commit/e0d6c6e))
* Added a temporary sneak state for `player.interact_block` and `player.use_item`, and continuous item use for simulated players. ([5c6a4a1](https://github.com/LuckJMG/saddle/commit/5c6a4a1))
* Added `player.messages`, which returns the chat and action bar messages that a simulated player received. ([035eaab](https://github.com/LuckJMG/saddle/commit/035eaab))
* Added `server.command`, which runs a command as the server at permission level 4. ([f253397](https://github.com/LuckJMG/saddle/commit/f253397))
* Added the extension API with failure isolation, and a guide to write extensions. ([f6a6fbb](https://github.com/LuckJMG/saddle/commit/f6a6fbb))
* Added the optional client bridge and the `--client` flag of the CLI. ([1685e6d](https://github.com/LuckJMG/saddle/commit/1685e6d))
* Added the client tools for keybinds, key holds, and screens. ([12d20c5](https://github.com/LuckJMG/saddle/commit/12d20c5))
* Added `client.quit`, which shuts the client down cleanly. ([6ddd7ea](https://github.com/LuckJMG/saddle/commit/6ddd7ea))
* Added `server.logs` and `client.logs`, which return the captured WARN and ERROR log entries. ([e6c9c63](https://github.com/LuckJMG/saddle/commit/e6c9c63))
* Added `server.wait_ticks`, `client.wait_ticks`, and the `wait ready` and `wait stopped` commands of the CLI. ([c9205e8](https://github.com/LuckJMG/saddle/commit/c9205e8))
* Added `client.look`, which turns the camera and returns the target in view. ([04a4b79](https://github.com/LuckJMG/saddle/commit/04a4b79))
* Added `client.reload_resources`. ([714355d](https://github.com/LuckJMG/saddle/commit/714355d))
* Added the `subset` command of the CLI, which builds a test `mods/` folder with only the selected mods and their dependencies. ([aaa8f2d](https://github.com/LuckJMG/saddle/commit/aaa8f2d))
* Added the live adapter contract suite, which checks each adapter against the same tool contract. ([a79aba4](https://github.com/LuckJMG/saddle/commit/a79aba4))
* Added the GitHub Actions workflows for CI and for releases from version tags. ([16ffd2a](https://github.com/LuckJMG/saddle/commit/16ffd2a))
* Added the release notes of each GitHub release, which the release workflow writes from the Conventional Commit subjects. ([1dad025](https://github.com/LuckJMG/saddle/commit/1dad025))
