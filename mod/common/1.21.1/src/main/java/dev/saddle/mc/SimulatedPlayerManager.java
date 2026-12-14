package dev.saddle.mc;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import dev.saddle.core.MessageBuffer;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

/**
 * Manages simulated ServerPlayer instances on the Minecraft server thread.
 * All methods must run on the server thread.
 */
final class SimulatedPlayerManager implements SimulatedPlayerLookup {
    /** Reads the player from the packet listener, because vanilla respawn replaces the ServerPlayer instance. */
    private static final class PlayerEntry {
        final String name;
        final ServerGamePacketListenerImpl listener;
        final SimulatedPlayerConnection connection;
        Integer releaseUseTicks;
        ActionRun activeAction;

        private PlayerEntry(String name, ServerGamePacketListenerImpl listener, SimulatedPlayerConnection connection) {
            this.name = name;
            this.listener = listener;
            this.connection = connection;
        }

        ServerPlayer player() {
            return listener.player;
        }
    }

    /** A tick-driven activity of one simulated player, such as walking or mining. Runs on the server thread. */
    interface PlayerAction {
        String kind();

        /** Advances one tick and returns the result fields when the action ends, or null while it runs. */
        JsonObject tick(ServerPlayer player);

        /** Stops the action before it ends. */
        void cancel(ServerPlayer player);
    }

    private static final class ActionRun {
        private final PlayerAction action;
        private final CompletableFuture<JsonObject> result = new CompletableFuture<>();
        private int ticks;

        private ActionRun(PlayerAction action) {
            this.action = action;
        }

        private void finish(String name, JsonObject fields) {
            result.complete(PlayerActionTools.actionResult(name, action.kind(), ticks, fields));
        }
    }

    private final SaddleServerBridge.PlayerPlacer playerPlacer;
    private final Map<String, PlayerEntry> players = new LinkedHashMap<>();

    SimulatedPlayerManager(SaddleServerBridge.PlayerPlacer playerPlacer) {
        this.playerPlacer = Objects.requireNonNull(playerPlacer, "playerPlacer");
    }

    static SimulatedPlayerConnection placeVanillaPlayer(
        MinecraftServer server,
        ServerPlayer player,
        GameProfile profile,
        ClientInformation clientInfo
    ) {
        SimulatedPlayerConnection connection = new SimulatedPlayerConnection();
        CommonListenerCookie cookie = new CommonListenerCookie(profile, 0, clientInfo, false);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return connection;
    }

    record SpawnOptions(
        String dimensionId,
        Double x,
        Double y,
        Double z,
        String gameModeName,
        Integer viewDistance
    ) {}

    JsonObject spawn(MinecraftServer server, String name, SpawnOptions options) throws ToolException {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(options, "options");
        ToolArgs.validatePlayerName(name);

        String key = normalizeKey(name);
        if (players.containsKey(key) || server.getPlayerList().getPlayerByName(name) != null) {
            throw new ToolException(
                StandardTools.ERR_PLAYER_ALREADY_EXISTS,
                "A player named '" + name + "' is already online"
            );
        }

        ServerLevel targetLevel = resolveLevel(server, options.dimensionId());
        GameType gameType = resolveGameMode(options.gameModeName());

        UUID uuid = UUIDUtil.createOfflinePlayerUUID(name);
        GameProfile profile = new GameProfile(uuid, name);
        ClientInformation defaults = ClientInformation.createDefault();
        ClientInformation clientInfo = new ClientInformation(
            defaults.language(),
            options.viewDistance() != null ? options.viewDistance() : server.getPlayerList().getViewDistance(),
            defaults.chatVisibility(),
            defaults.chatColors(),
            defaults.modelCustomisation(),
            defaults.mainHand(),
            defaults.textFilteringEnabled(),
            defaults.allowsListing()
        );
        ServerPlayer player = new ServerPlayer(server, targetLevel, profile, clientInfo);
        SimulatedPlayerConnection connection = playerPlacer.place(server, player, profile, clientInfo);

        boolean needsTeleport = options.dimensionId() != null || options.x() != null || options.y() != null || options.z() != null;
        if (needsTeleport) {
            double targetX = options.x() != null ? options.x() : targetLevel.getSharedSpawnPos().getX() + 0.5;
            double targetY = options.y() != null ? options.y() : targetLevel.getSharedSpawnPos().getY();
            double targetZ = options.z() != null ? options.z() : targetLevel.getSharedSpawnPos().getZ() + 0.5;
            player.teleportTo(targetLevel, targetX, targetY, targetZ, player.getYRot(), player.getXRot());
        }
        player.setGameMode(gameType);

        players.put(key, new PlayerEntry(name, player.connection, connection));
        JsonObject result = SimulatedPlayerSerializer.summaryJson(player);
        result.addProperty("viewDistance", player.requestedViewDistance());
        return result;
    }

    JsonObject list() {
        return SimulatedPlayerSerializer.listJson(activePlayers());
    }

    JsonObject state(String name) throws ToolException {
        return SimulatedPlayerSerializer.stateJson(requirePlayer(name));
    }

    /** Throws invalid_args unless the player can reach the block, with the check of ServerGamePacketListenerImpl.handleUseItemOn. */
    static void requireBlockInReach(ServerPlayer player, BlockPos pos) throws ToolException {
        if (!player.canInteractWithBlock(pos, 1.0)) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Block " + pos.toShortString() + " is out of reach");
        }
    }

    @Override
    public ServerPlayer requirePlayer(String name) throws ToolException {
        pruneDisconnected();
        return requireEntry(name).player();
    }

    @Override
    public List<ServerPlayer> activePlayers() {
        pruneDisconnected();
        return players.values().stream().map(PlayerEntry::player).toList();
    }

    JsonObject messages(String name, long sinceSeq, int limit, boolean clear) throws ToolException {
        pruneDisconnected();
        PlayerEntry entry = requireEntry(name);
        MessageBuffer buffer = entry.connection.messageBuffer();
        MessageBuffer.ReadResult read = clear ? buffer.readAndClear(sinceSeq, limit) : buffer.read(sinceSeq, limit);
        return SimulatedPlayerSerializer.messagesJson(entry.name, read);
    }

    JsonObject respawn(String name) throws ToolException {
        pruneDisconnected();
        PlayerEntry entry = requireEntry(name);
        ServerPlayer player = entry.player();
        if (!player.isDeadOrDying()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Player '" + name + "' is alive");
        }
        // The vanilla respawn packet path fires the loader respawn events.
        player.connection.handleClientCommand(
            new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN)
        );
        return state(name);
    }

    /** Starts an action for a player and cancels the action that the player runs now. */
    JsonObject startAction(String name, PlayerAction action) throws ToolException {
        pruneDisconnected();
        PlayerEntry entry = requireEntry(name);
        cancelRunningAction(entry, entry.player(), "Replaced by a new action");
        entry.activeAction = new ActionRun(action);

        JsonObject result = new JsonObject();
        result.addProperty("name", entry.name);
        result.addProperty("action", action.kind());
        result.addProperty("status", "running");
        return result;
    }

    /** Returns the result of the current or last action of a player, which completes when the action ends. */
    CompletableFuture<JsonObject> actionResult(String name) throws ToolException {
        pruneDisconnected();
        PlayerEntry entry = requireEntry(name);
        ActionRun run = entry.activeAction;
        if (run == null) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Player '" + entry.name + "' has no action");
        }
        return run.result;
    }

    JsonObject cancelAction(String name) throws ToolException {
        pruneDisconnected();
        PlayerEntry entry = requireEntry(name);
        boolean canceled = cancelRunningAction(entry, entry.player(), "Canceled by player.cancel_action");

        JsonObject result = new JsonObject();
        result.addProperty("name", entry.name);
        result.addProperty("canceled", canceled);
        return result;
    }

    private boolean cancelRunningAction(PlayerEntry entry, ServerPlayer player, String reason) {
        ActionRun run = entry.activeAction;
        if (run == null || run.result.isDone()) {
            return false;
        }
        if (player != null) {
            run.action.cancel(player);
        }
        run.finish(entry.name, actionStatus("canceled", reason));
        return true;
    }

    static JsonObject actionStatus(String status, String reason) {
        JsonObject result = new JsonObject();
        result.addProperty("status", status);
        if (reason != null) {
            result.addProperty("reason", reason);
        }
        return result;
    }

    private void tickAction(PlayerEntry entry) {
        ActionRun run = entry.activeAction;
        if (run == null || run.result.isDone()) {
            return;
        }
        run.ticks++;
        ServerPlayer player = entry.player();
        JsonObject outcome;
        if (player.isDeadOrDying()) {
            run.action.cancel(player);
            outcome = actionStatus("failed", "Player died");
        } else {
            try {
                outcome = run.action.tick(player);
            } catch (RuntimeException e) {
                run.action.cancel(player);
                outcome = actionStatus("failed", "Action error: " + e);
            }
        }
        if (outcome != null) {
            run.finish(entry.name, outcome);
        }
    }

    void scheduleReleaseUse(String name, int ticks) {
        PlayerEntry entry = players.get(normalizeKey(name));
        if (entry != null) {
            entry.releaseUseTicks = ticks;
        }
    }

    void clearScheduledReleaseUse(String name) {
        PlayerEntry entry = players.get(normalizeKey(name));
        if (entry != null) {
            entry.releaseUseTicks = null;
        }
    }

    JsonObject despawn(String name) throws ToolException {
        pruneDisconnected();
        PlayerEntry entry = requireEntry(name);
        cancelRunningAction(entry, entry.player(), "Player despawned");
        players.remove(normalizeKey(name));
        disconnectEntry(entry, "Despawned by Saddle");

        JsonObject result = new JsonObject();
        result.addProperty("name", entry.name);
        result.addProperty("despawned", true);
        return result;
    }

    void tick() {
        if (players.isEmpty()) {
            return;
        }
        List<Map.Entry<String, PlayerEntry>> snapshot = new ArrayList<>(players.entrySet());
        for (Map.Entry<String, PlayerEntry> item : snapshot) {
            String key = item.getKey();
            PlayerEntry entry = item.getValue();
            entry.connection.tick();
            if (!entry.connection.isConnected() || entry.player().hasDisconnected()) {
                cancelRunningAction(entry, null, "Player disconnected");
                players.remove(key);
                continue;
            }
            if (entry.releaseUseTicks != null) {
                if (!entry.player().isUsingItem()) {
                    entry.releaseUseTicks = null;
                } else if (entry.releaseUseTicks <= 1) {
                    entry.releaseUseTicks = null;
                    entry.player().releaseUsingItem();
                } else {
                    entry.releaseUseTicks = entry.releaseUseTicks - 1;
                }
            }
            tickAction(entry);
        }
    }

    void despawnAll() {
        List<PlayerEntry> snapshot = new ArrayList<>(players.values());
        players.clear();
        for (PlayerEntry entry : snapshot) {
            cancelRunningAction(entry, null, "Player disconnected");
        }
        for (PlayerEntry entry : snapshot) {
            disconnectEntry(entry, "Server stopping");
        }
    }

    private void pruneDisconnected() {
        players.values().removeIf(entry -> {
            boolean disconnected = !entry.connection.isConnected() || entry.player().hasDisconnected();
            if (disconnected) {
                cancelRunningAction(entry, null, "Player disconnected");
            }
            return disconnected;
        });
    }

    private PlayerEntry requireEntry(String name) throws ToolException {
        if (name == null || name.isBlank()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Missing required 'name' argument");
        }
        PlayerEntry entry = players.get(normalizeKey(name));
        if (entry == null) {
            throw new ToolException(
                StandardTools.ERR_PLAYER_NOT_FOUND,
                "No active simulated player named '" + name + "'"
            );
        }
        return entry;
    }

    private static void disconnectEntry(PlayerEntry entry, String reason) {
        if (entry.connection.isConnected()) {
            entry.player().connection.disconnect(Component.literal(reason));
        }
        entry.connection.handleDisconnection();
    }

    static ServerLevel resolveLevel(MinecraftServer server, String dimensionId) throws ToolException {
        if (dimensionId == null) {
            return server.overworld();
        }
        ResourceLocation location = ResourceLocation.tryParse(dimensionId);
        if (location == null) {
            throw new ToolException(StandardTools.ERR_INVALID_DIMENSION, "Invalid dimension ID: " + dimensionId);
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, location);
        ServerLevel level = server.getLevel(key);
        if (level == null) {
            throw new ToolException(StandardTools.ERR_INVALID_DIMENSION, "Dimension is not loaded: " + dimensionId);
        }
        return level;
    }

    private static GameType resolveGameMode(String gameModeName) throws ToolException {
        if (gameModeName == null) {
            return GameType.SURVIVAL;
        }
        GameType type = GameType.byName(gameModeName.toLowerCase(Locale.ROOT), null);
        if (type == null) {
            throw new ToolException(
                StandardTools.ERR_INVALID_GAME_MODE,
                "Unknown gameMode '" + gameModeName + "' (expected survival, creative, adventure, or spectator)"
            );
        }
        return type;
    }

    private static String normalizeKey(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
