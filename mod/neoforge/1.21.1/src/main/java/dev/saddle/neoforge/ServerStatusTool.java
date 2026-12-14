package dev.saddle.neoforge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolException;
import java.util.Objects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Returns live server metadata (Minecraft version, player count, online player names,
 * average tick time in milliseconds, and loaded dimension IDs).
 */
public final class ServerStatusTool implements SaddleTool {
    private final ServerThreadRunner runner;

    public ServerStatusTool(ServerThreadRunner runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    @Override
    public String name() {
        return StandardTools.SERVER_STATUS;
    }

    @Override
    public String description() {
        return "Returns Minecraft server version, player counts, online players, MSPT, and loaded dimensions";
    }

    @Override
    public JsonElement execute(JsonObject args) throws ToolException {
        return runner.run(server -> {
            JsonObject result = new JsonObject();
            result.addProperty("minecraftVersion", server.getServerVersion());
            result.addProperty("playerCount", server.getPlayerCount());
            result.addProperty("maxPlayers", server.getMaxPlayers());
            result.addProperty("averageTickTimeMs", server.getAverageTickTimeNanos() / 1_000_000.0);

            JsonArray players = new JsonArray();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                players.add(player.getGameProfile().getName());
            }
            result.add("players", players);

            JsonArray dimensions = new JsonArray();
            for (ServerLevel level : server.getAllLevels()) {
                dimensions.add(level.dimension().location().toString());
            }
            result.add("dimensions", dimensions);
            return result;
        });
    }
}
