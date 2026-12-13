package dev.saddle.neoforge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.ToolException;
import dev.saddle.core.ToolRegistry;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Registers lifecycle and inspection tools for simulated players.
 */
final class PlayerTools {
    private static final Pattern VALID_PLAYER_NAME = Pattern.compile("^[A-Za-z0-9_]{1,16}$");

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
            return "player.spawn";
        }

        @Override
        public String description() {
            return "Spawns a simulated ServerPlayer in PlayerList (args: name, optional dimension, x, y, z, gameMode)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = validatePlayerName(requireString(args, "name"));
            String dimension = optionalString(args, "dimension");
            Double x = optionalDouble(args, "x");
            Double y = optionalDouble(args, "y");
            Double z = optionalDouble(args, "z");
            String gameMode = optionalString(args, "gameMode");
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
            return "player.list";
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
            return "player.state";
        }

        @Override
        public String description() {
            return "Returns position, rotation, health, hunger, gameMode, and inventory of a simulated player (args: name)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = requireString(args, "name");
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
            return "player.messages";
        }

        @Override
        public String description() {
            return "Returns captured chat and actionbar messages for a simulated player (args: name, optional sinceSeq, limit 1..100, clear)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = requireString(args, "name");
            int sinceSeq = WorldActionTools.Helpers.parseBoundedInt(args, "sinceSeq", 0, 0, Integer.MAX_VALUE);
            int limit = WorldActionTools.Helpers.parseBoundedInt(args, "limit", DEFAULT_LIMIT, 1, MAX_LIMIT);
            boolean clear = WorldActionTools.Helpers.optionalBoolean(args, "clear", false);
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
            return "player.despawn";
        }

        @Override
        public String description() {
            return "Disconnects and removes a simulated player from PlayerList (args: name)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = requireString(args, "name");
            return runner.run(server -> manager.despawn(name));
        }
    }

    static String validatePlayerName(String name) throws ToolException {
        if (name == null || !VALID_PLAYER_NAME.matcher(name).matches()) {
            throw new ToolException(
                "invalid_args",
                "Player 'name' must be 1 to 16 characters using letters, digits, or underscores"
            );
        }
        return name;
    }

    static String requireString(JsonObject args, String key) throws ToolException {
        String value = optionalString(args, key);
        if (value == null || value.isBlank()) {
            throw new ToolException("invalid_args", "Missing required string argument '" + key + "'");
        }
        return value;
    }

    static String optionalString(JsonObject args, String key) throws ToolException {
        if (args == null || !args.has(key) || args.get(key).isJsonNull()) {
            return null;
        }
        JsonElement element = args.get(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new ToolException("invalid_args", "Argument '" + key + "' must be a string");
        }
        return element.getAsString();
    }

    static Double optionalDouble(JsonObject args, String key) throws ToolException {
        if (args == null || !args.has(key) || args.get(key).isJsonNull()) {
            return null;
        }
        JsonElement element = args.get(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new ToolException("invalid_args", "Argument '" + key + "' must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new ToolException("invalid_args", "Argument '" + key + "' must be a finite number");
        }
        return value;
    }
}
