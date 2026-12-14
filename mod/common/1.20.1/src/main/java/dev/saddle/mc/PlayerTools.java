package dev.saddle.mc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.MessageBuffer;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import dev.saddle.core.ToolRegistry;
import java.time.Instant;
import java.util.BitSet;
import java.util.Objects;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registers lifecycle, state, and message inspection tools for simulated players.
 */
final class PlayerTools {
    private PlayerTools() {}

    static void registerAll(ToolRegistry registry, ServerThreadRunner runner, SimulatedPlayerManager manager) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(manager, "manager");

        registry.register(new SpawnTool(runner, manager));
        registry.register(new ListTool(runner, manager));
        registry.register(new StateTool(runner, manager));
        registry.register(new MessagesTool(runner, manager));
        registry.register(new DespawnTool(runner, manager));
        registry.register(new RespawnTool(runner, manager));
        registry.register(new CommandTool(runner, manager));
        registry.register(new ChatTool(runner, manager));
    }

    private static final class SpawnTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private SpawnTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_SPAWN;
        }

        @Override
        public String description() {
            return "Spawns a simulated ServerPlayer in PlayerList (args: name, optional dimension, x, y, z, gameMode; viewDistance is not supported on 1.20.1)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.validatePlayerName(ToolArgs.requireString(args, "name"));
            String dimension = ToolArgs.optionalString(args, "dimension");
            Double x = ToolArgs.optionalDouble(args, "x");
            Double y = ToolArgs.optionalDouble(args, "y");
            Double z = ToolArgs.optionalDouble(args, "z");
            String gameMode = ToolArgs.optionalString(args, "gameMode");
            if (args.has("viewDistance")) {
                throw new ToolException(
                    StandardTools.ERR_INVALID_ARGS,
                    "Argument 'viewDistance' is not supported on Minecraft 1.20.1, which has no per-player view distance"
                );
            }
            return runner.run(server -> manager.spawn(server, name, dimension, x, y, z, gameMode));
        }
    }

    private static final class ListTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private ListTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_LIST;
        }

        @Override
        public String description() {
            return "Lists active simulated players with UUID, dimension, position, and gameMode";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            return runner.run(server -> manager.list());
        }
    }

    private static final class StateTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private StateTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_STATE;
        }

        @Override
        public String description() {
            return "Returns position, rotation, health, hunger, gameMode, inventory, held items, experience, effects, and the block in view of a simulated player (args: name)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            return runner.run(server -> manager.state(name));
        }
    }

    private static final class MessagesTool implements SaddleTool {
        private static final int DEFAULT_LIMIT = 50;
        private static final int MAX_LIMIT = MessageBuffer.DEFAULT_CAPACITY;

        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private MessagesTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_MESSAGES;
        }

        @Override
        public String description() {
            return "Returns captured chat and actionbar messages for a simulated player (args: name, optional sinceSeq, limit 1..100, clear)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            int sinceSeq = ToolArgs.parseBoundedInt(args, "sinceSeq", 0, 0, Integer.MAX_VALUE);
            int limit = ToolArgs.parseBoundedInt(args, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);
            boolean clear = ToolArgs.optionalBoolean(args, "clear", false);
            return runner.run(server -> manager.messages(name, sinceSeq, limit, clear));
        }
    }

    private static final class DespawnTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private DespawnTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_DESPAWN;
        }

        @Override
        public String description() {
            return "Disconnects and removes a simulated player from PlayerList (args: name)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            return runner.run(server -> manager.despawn(name));
        }
    }

    private static final class RespawnTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private RespawnTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_RESPAWN;
        }

        @Override
        public String description() {
            return "Respawns a dead simulated player at its spawn point and returns its state (args: name)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            return runner.run(server -> manager.respawn(name));
        }
    }

    private static final class CommandTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private CommandTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_COMMAND;
        }

        @Override
        public String description() {
            return "Runs a command with a simulated player as the source and its own permission level, and returns structured output (args: name, command)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            String rawCommand = ServerCommandTool.requireCommand(args);
            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                JsonObject result = ServerCommandTool.runCommand(server, player.createCommandSourceStack(), rawCommand);
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("permissionLevel", server.getProfilePermissions(player.getGameProfile()));
                return result;
            });
        }
    }

    private static final class ChatTool implements SaddleTool {
        private static final int MAX_MESSAGE_LENGTH = 256;

        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private ChatTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_CHAT;
        }

        @Override
        public String description() {
            return "Sends an unsigned chat message as a simulated player through the vanilla chat packet handler, so chat events fire (args: name, message)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            String message = ToolArgs.requireString(args, "message");
            if (message.isBlank() || message.length() > MAX_MESSAGE_LENGTH) {
                throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument 'message' must have 1 to " + MAX_MESSAGE_LENGTH + " characters");
            }
            if (message.startsWith("/")) {
                throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Use player.command to run a command");
            }
            // The vanilla handler disconnects the player on an illegal character, so reject it first.
            for (int i = 0; i < message.length(); i++) {
                if (!SharedConstants.isAllowedChatCharacter(message.charAt(i))) {
                    throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument 'message' contains a character that chat does not allow");
                }
            }

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                if (server.enforceSecureProfile()) {
                    throw new ToolException(
                        StandardTools.ERR_INVALID_ARGS,
                        "The server enforces secure chat profiles, and a simulated player cannot sign chat (set enforce-secure-profile=false or online-mode=false)"
                    );
                }
                player.connection.handleChat(
                    new ServerboundChatPacket(message, Instant.now(), 0L, null, new LastSeenMessages.Update(0, new BitSet()))
                );
                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("message", message);
                result.addProperty("sent", true);
                return result;
            });
        }
    }
}
