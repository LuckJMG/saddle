# Changelog

This file lists the notable changes of each Saddle release, with the newest release first. Saddle uses [Semantic Versioning](https://semver.org/).

## 1.0.0 - 2026-12-14

### Release highlights

* Four adapters: Saddle runs on NeoForge 1.21.1, Fabric 1.21.1, Fabric 1.20.1, and Forge 1.20.1 from one shared code base for each Minecraft version.
* Simulated players: a coding agent spawns players that mods treat as real players, and uses them to interact with blocks, items, entities, and containers within vanilla reach.
* Realistic player actions: `player.walk` and `player.break_block` move and mine with vanilla physics and destroy speed, so tests can check collision, fall damage, sneaking edge stops, and mining progress.
* Compact, consistent tool catalog: the server bridge has 26 tools with unified JSON output schemas. Teleports, NBT reads, and hotbar drops use `server.command` (`tp`, `data get`) and `container.click` (`clickType: "throw"`).
* Optional client bridge: a local client exposes 13 `client.*` tools for the camera, keybinds, screens, screenshots, and resource reloads.
* Extensions and Maven publishing: other mods add their own tools via `SaddleExtension` and `SaddleTool.of`, and Gradle builds can resolve `saddle-core` and adapter jars from the GitHub Pages Maven repository.

### Added

* Added the core bridge (`mod/core`), a local HTTP and JSON server that stays disabled unless enabled, binds only to `127.0.0.1` with Host validation, and requires a per-session Bearer token in a `0600` session file.
* Added the Go standard-library CLI (`cli/`) with `status`, `tools`, `call`, `wait <ready|stopped>`, and `subset` commands, `--client` targeting, JSON output, and structured exit codes.
* Added the four loader adapters: NeoForge 1.21.1, Fabric 1.21.1, Fabric 1.20.1, and Forge 1.20.1, with the Saddle mod icon configured across all loaders.
* Added simulated player lifecycle and inspection tools: `player.spawn` (with optional `viewDistance` on 1.21.1), `player.list` (`count` and `players`), `player.state` (position, health, food, inventory, held items, experience, effects, and `lookingAt` with `type: "block"` or `"miss"`), `player.messages`, `player.despawn`, `player.respawn`, `player.command`, and `player.chat`.
* Added world, block, item, entity, and container tools: `player.interact_block`, `player.use_item`, `player.select_slot`, `player.attack_entity`, `player.interact_entity`, `world.nearby`, `world.entity_count`, `container.state`, `container.click`, and `container.close`, with vanilla reach checks and optional `ignoreReach` on interaction tools.
* Added tick-driven player actions: `player.walk` (with gravity, collision, 1-block jumps, fall damage, and optional `sneaking`), `player.break_block` (gradual mining by default with the 5-tick client destroy delay, or `instant: true`), `player.wait_action`, and `player.cancel_action`.
* Added server utilities: `server.status`, `server.command`, `server.logs` (WARN and ERROR Log4j capture), and `server.wait_ticks`.
* Added the optional client bridge with 13 `client.*` tools (`client.status`, `client.connect`, `client.disconnect`, `client.screenshot`, `client.keybinds`, `client.key`, `client.screen_state`, `client.screen_action`, `client.quit`, `client.logs`, `client.wait_ticks`, `client.look`, and `client.reload_resources`).
* Added the `SaddleExtension` SPI with failure isolation, `SaddleTool.of`, `MainThreadRunner`, and the extension guide in `docs/extensions.md`.
* Added the live adapter contract test suite (`TestAdapterContract`), GitHub Actions CI and Release workflows, automated release notes, adaptive SVG logos, and GitHub Pages Maven publishing (`https://luckjmg.github.io/saddle/maven`).
