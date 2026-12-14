package dev.saddle.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/**
 * Executes a Minecraft server command on the server thread with owner permission level (4)
 * and returns structured success, returnValue, and captured output lines.
 */
final class ServerCommandTool implements SaddleTool {
    private final ServerThreadRunner runner;

    ServerCommandTool(ServerThreadRunner runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    @Override
    public String name() {
        return StandardTools.SERVER_COMMAND;
    }

    @Override
    public String description() {
        return "Runs a Minecraft server command at permission level 4 and returns structured output (args: command)";
    }

    @Override
    public JsonElement execute(JsonObject args) throws ToolException {
        String rawCommand = requireCommand(args);
        return runner.run(server -> runCommand(server, server.createCommandSourceStack().withPermission(Commands.LEVEL_OWNERS), rawCommand));
    }

    static String requireCommand(JsonObject args) throws ToolException {
        String rawCommand = ToolArgs.requireString(args, "command").trim();
        if (rawCommand.isEmpty()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument 'command' must not be empty");
        }
        return rawCommand;
    }

    /** Runs a command from the given source and returns its success, return value, and output lines. */
    static JsonObject runCommand(MinecraftServer server, CommandSourceStack source, String rawCommand) {
        List<String> lines = new ArrayList<>();
        AtomicBoolean succeeded = new AtomicBoolean(false);
        AtomicInteger returnValue = new AtomicInteger(0);

        CommandSource capturingSource = new CommandSource() {
            @Override
            public void sendSystemMessage(Component component) {
                lines.add(component.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };

        CommandSourceStack sourceStack = source
            .withSource(capturingSource)
            .withCallback((context, success, value) -> {
                succeeded.set(success);
                returnValue.set(value);
            });

        server.getCommands().performPrefixedCommand(sourceStack, rawCommand);

        JsonArray output = new JsonArray();
        for (String line : lines) {
            output.add(line);
        }

        JsonObject result = new JsonObject();
        result.addProperty("command", rawCommand);
        result.addProperty("success", succeeded.get());
        result.addProperty("returnValue", returnValue.get());
        result.add("output", output);
        return result;
    }
}
