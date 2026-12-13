# Write a Saddle extension

A Saddle extension adds custom tools to the Saddle bridge without modifying Saddle or third-party mods. The Saddle CLI discovers registered extension tools automatically through `saddle tools` and invokes them through `saddle call`.

## Prerequisites

- Java 21
- A NeoForge 1.21.1 mod or addon project
- Access to `saddle-core` (and `saddle-neoforge-1.21.1` when the tool accesses Minecraft server state or simulated players)

## Create an extension class

Implement `dev.saddle.core.SaddleExtension`. Read `ServerThreadRunner` and `SimulatedPlayerLookup` from `ExtensionContext` so your tool runs on the Minecraft server thread.

```java
package com.example.myextension;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.ExtensionContext;
import dev.saddle.core.SaddleExtension;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import dev.saddle.neoforge.ServerThreadRunner;
import dev.saddle.neoforge.SimulatedPlayerLookup;
import net.minecraft.server.level.ServerPlayer;

public final class ExampleSaddleExtension implements SaddleExtension {
    @Override
    public String id() {
        return "example-extension";
    }

    @Override
    public void register(ExtensionContext context) {
        ServerThreadRunner runner = context.requireService(ServerThreadRunner.class);
        SimulatedPlayerLookup players = context.requireService(SimulatedPlayerLookup.class);

        context.registry().register(new SaddleTool() {
            @Override
            public String name() {
                return "example.player_xp";
            }

            @Override
            public String description() {
                return "Returns experience level and progress for a simulated player (args: name)";
            }

            @Override
            public JsonElement execute(JsonObject args) throws ToolException {
                String name = ToolArgs.requireString(args, "name");
                return runner.run(server -> {
                    ServerPlayer player = players.requirePlayer(name);
                    JsonObject result = new JsonObject();
                    result.addProperty("name", player.getGameProfile().getName());
                    result.addProperty("level", player.experienceLevel);
                    result.addProperty("progress", player.experienceProgress);
                    return result;
                });
            }
        });
    }
}
```

Tool names must be lowercase and namespaced with at least one dot, such as `mymod.machine.state`. Tool descriptions must not be blank.

## Register the service provider

1. Create `src/main/resources/META-INF/services/dev.saddle.core.SaddleExtension`.
2. Add the fully qualified class name of your extension on its own line:

```text
com.example.myextension.ExampleSaddleExtension
```

3. If you package the extension as a standalone jar for NeoForge `mods/`, include a minimal `META-INF/neoforge.mods.toml` so NeoForge loads the jar into the mod classloader.

## Verify the extension

1. Place your extension jar and the Saddle mod jar in the server `mods/` directory.
2. Start the server with `-Dsaddle.enabled=true` or `SADDLE_ENABLED=true`.
3. Check the server log for the `Saddle bridge listening` line and confirm that `extensions` includes your extension.
4. Run `saddle tools` and confirm that your tool name appears in the output.
5. Call your tool with `saddle call example.player_xp --args '{"name":"Bot1"}'`.

## Failure isolation

If an extension throws an exception during `register`, Saddle logs the failure and keeps loading the remaining extensions and built-in tools. Check `latest.log` for `Failed to load Saddle extension` if a tool does not appear in `saddle tools`.
