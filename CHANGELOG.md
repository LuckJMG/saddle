# Changelog

This file lists the notable changes of each Saddle release, with the newest release first. Saddle uses [Semantic Versioning](https://semver.org/).

## 1.1.0 - 2026-12-13

### Release highlights

* Realistic player actions: `player.walk` and `player.mine` move and mine with the vanilla physics and destroy speed, so tests can check collision, fall damage, and mining progress.
* Player as command and chat source: `player.command` and `player.chat` run commands and send chat as the simulated player, so the permission level and the chat events of the player apply.
* Small world queries: `world.entity_count`, `world.block_entity`, and `world.entity` read entity counts and entity or block entity data without the radius limit of `world.nearby`.

### Added

* Added `player.walk`, which walks a simulated player in a straight line to a target with vanilla gravity, collision, fall damage, and 1-block jumps. ([a163221](https://github.com/LuckJMG/saddle/commit/a163221))
* Added `player.mine`, which mines a block with the held item at the real destroy speed and ends after the 5-tick destroy delay of the client. Each player runs one action at a time, and `player.wait_action` and `player.cancel_action` wait for or cancel the action. ([69c011b](https://github.com/LuckJMG/saddle/commit/69c011b))
* Added `player.respawn`, which respawns a dead simulated player through the vanilla respawn request, so the respawn events of the loader fire. ([d3ed3ad](https://github.com/LuckJMG/saddle/commit/d3ed3ad))
* Added `player.command`, which runs a command with the simulated player as the source and the permission level of that player. ([e77e7f0](https://github.com/LuckJMG/saddle/commit/e77e7f0))
* Added `player.chat`, which sends an unsigned chat message through the vanilla chat handler. The tool rejects servers that enforce secure chat profiles, because a simulated player cannot sign chat. ([0991331](https://github.com/LuckJMG/saddle/commit/0991331))
* Added `world.entity_count` and `world.block_entity`, which count the loaded entities by type and return the block entity data of one block as SNBT with a length limit. ([7801c04](https://github.com/LuckJMG/saddle/commit/7801c04))
* Added `world.entity`, which returns the position, vehicle, passengers, health, effects, and SNBT data of one entity by UUID. ([c43e5fd](https://github.com/LuckJMG/saddle/commit/c43e5fd))
* Added the optional `viewDistance` argument to `player.spawn` on Minecraft 1.21.1. The Minecraft 1.20.1 adapters reject the argument, because that version has no view distance for each player. ([84a3608](https://github.com/LuckJMG/saddle/commit/84a3608))

### Changed

* Changed the default view distance of a simulated player on Minecraft 1.21.1 from 2 chunks to the server view distance, because the low value limited entity tracking to the area close to the player. ([84a3608](https://github.com/LuckJMG/saddle/commit/84a3608))
* Changed `player.state` to also return the held items, the experience, the active effects, and the block in view. The earlier fields stay the same. ([fc072c6](https://github.com/LuckJMG/saddle/commit/fc072c6))
* Changed the live contract suite to reset its bots to a known state before each run, so a failed run no longer breaks the next run. ([0d009f6](https://github.com/LuckJMG/saddle/commit/0d009f6))

### Fixed

* Fixed a simulated player that stayed out of every level after it used the End exit portal. The simulated connection now answers the credits with a respawn request, as a real client does. ([8c0c53a](https://github.com/LuckJMG/saddle/commit/8c0c53a))
* Fixed a simulated player that could not use portals after a teleport to another dimension. The simulated connection now confirms each server teleport, so the server ends the dimension change and the portal cooldown counts down. ([a3507bb](https://github.com/LuckJMG/saddle/commit/a3507bb))

## 1.0.0 - 2026-12-13

### Release highlights

* Four adapters: Saddle runs on NeoForge 1.21.1, Fabric 1.21.1, Fabric 1.20.1, and Forge 1.20.1 from one shared code base for each Minecraft version.
* Simulated players: a coding agent spawns players that mods treat as real players, and uses them to interact with blocks, items, entities, and containers.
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
* Added `player.move`, `player.interact_block`, `player.use_item`, and `world.nearby`. ([159f225](https://github.com/LuckJMG/saddle/commit/159f225))
* Added the inventory, entity, and block break tools. ([7de183c](https://github.com/LuckJMG/saddle/commit/7de183c))
* Added the container tools `container.state`, `container.click`, and `container.close`. ([e0d6c6e](https://github.com/LuckJMG/saddle/commit/e0d6c6e))
* Added sneaking and continuous item use for simulated players. ([5c6a4a1](https://github.com/LuckJMG/saddle/commit/5c6a4a1))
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
