package dev.saddle.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import dev.saddle.core.MessageBuffer;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Manages simulated ServerPlayer instances on the Minecraft server thread.
 * All methods must run on the server thread.
 */
final class SimulatedPlayerManager implements SimulatedPlayerLookup {
    @FunctionalInterface
    interface PlayerPlacer {
        SimulatedPlayerConnection place(
            MinecraftServer server,
            ServerPlayer player,
            GameProfile profile,
            ClientInformation clientInfo
        );
    }

    private record Entry(String name, ServerPlayer player, SimulatedPlayerConnection connection) {}

    private final PlayerPlacer playerPlacer;
    private final Map<String, Entry> players = new LinkedHashMap<>();
    private final Map<String, Integer> releaseUseTicks = new HashMap<>();

    SimulatedPlayerManager() {
        this(SimulatedPlayerManager::placeVanillaPlayer);
    }

    SimulatedPlayerManager(PlayerPlacer playerPlacer) {
        this.playerPlacer = Objects.requireNonNull(playerPlacer, "playerPlacer");
    }

    private static SimulatedPlayerConnection placeVanillaPlayer(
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

    JsonObject spawn(
        MinecraftServer server,
        String name,
        String dimensionId,
        Double x,
        Double y,
        Double z,
        String gameModeName,
        Integer viewDistance
    ) throws ToolException {
        Objects.requireNonNull(server, "server");
        ToolArgs.validatePlayerName(name);

        String key = normalizeKey(name);
        if (players.containsKey(key) || server.getPlayerList().getPlayerByName(name) != null) {
            throw new ToolException(
                StandardTools.ERR_PLAYER_ALREADY_EXISTS,
                "A player named '" + name + "' is already online"
            );
        }

        ServerLevel targetLevel = resolveLevel(server, dimensionId);
        GameType gameType = resolveGameMode(gameModeName);

        UUID uuid = UUIDUtil.createOfflinePlayerUUID(name);
        GameProfile profile = new GameProfile(uuid, name);
        ClientInformation defaults = ClientInformation.createDefault();
        ClientInformation clientInfo = new ClientInformation(
            defaults.language(),
            viewDistance != null ? viewDistance : server.getPlayerList().getViewDistance(),
            defaults.chatVisibility(),
            defaults.chatColors(),
            defaults.modelCustomisation(),
            defaults.mainHand(),
            defaults.textFilteringEnabled(),
            defaults.allowsListing()
        );
        ServerPlayer player = new ServerPlayer(server, targetLevel, profile, clientInfo);
        SimulatedPlayerConnection connection = playerPlacer.place(server, player, profile, clientInfo);

        boolean needsTeleport = dimensionId != null || x != null || y != null || z != null;
        if (needsTeleport) {
            double targetX = x != null ? x : targetLevel.getSharedSpawnPos().getX() + 0.5;
            double targetY = y != null ? y : targetLevel.getSharedSpawnPos().getY();
            double targetZ = z != null ? z : targetLevel.getSharedSpawnPos().getZ() + 0.5;
            player.teleportTo(targetLevel, targetX, targetY, targetZ, player.getYRot(), player.getXRot());
        }
        player.setGameMode(gameType);

        players.put(key, new Entry(name, player, connection));
        JsonObject result = toSummaryJson(player);
        result.addProperty("viewDistance", player.requestedViewDistance());
        return result;
    }

    JsonArray list() {
        pruneDisconnected();
        JsonArray result = new JsonArray();
        for (Entry entry : players.values()) {
            result.add(toSummaryJson(entry.player()));
        }
        return result;
    }

    JsonObject state(String name) throws ToolException {
        pruneDisconnected();
        Entry entry = requireEntry(name);
        ServerPlayer player = entry.player();

        JsonObject result = toSummaryJson(player);
        result.addProperty("yaw", player.getYRot());
        result.addProperty("pitch", player.getXRot());
        result.addProperty("health", player.getHealth());
        result.addProperty("maxHealth", player.getMaxHealth());
        result.addProperty("foodLevel", player.getFoodData().getFoodLevel());
        result.addProperty("saturation", player.getFoodData().getSaturationLevel());
        result.addProperty("isAlive", player.isAlive());
        result.addProperty("sneaking", player.isShiftKeyDown());
        result.addProperty("isUsingItem", player.isUsingItem());
        result.addProperty("useItemRemainingTicks", player.isUsingItem() ? player.getUseItemRemainingTicks() : 0);
        result.addProperty("selectedSlot", player.getInventory().selected);

        JsonArray inventoryJson = new JsonArray();
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                JsonObject itemJson = new JsonObject();
                itemJson.addProperty("slot", slot);
                itemJson.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                itemJson.addProperty("count", stack.getCount());
                inventoryJson.add(itemJson);
            }
        }
        result.add("inventory", inventoryJson);
        result.add("heldItem", itemJson(player.getMainHandItem()));
        result.add("offhandItem", itemJson(player.getOffhandItem()));
        result.addProperty("experienceLevel", player.experienceLevel);
        result.addProperty("experienceProgress", player.experienceProgress);
        result.addProperty("totalExperience", player.totalExperience);

        JsonArray effectsJson = new JsonArray();
        for (MobEffectInstance effect : player.getActiveEffects()) {
            JsonObject effectJson = new JsonObject();
            effectJson.addProperty("effect", BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value()).toString());
            effectJson.addProperty("amplifier", effect.getAmplifier());
            effectJson.addProperty("durationTicks", effect.getDuration());
            effectsJson.add(effectJson);
        }
        result.add("effects", effectsJson);

        HitResult hit = player.pick(player.blockInteractionRange(), 1.0F, false);
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = blockHit.getBlockPos();
            JsonObject lookingAt = new JsonObject();
            lookingAt.addProperty("x", pos.getX());
            lookingAt.addProperty("y", pos.getY());
            lookingAt.addProperty("z", pos.getZ());
            lookingAt.addProperty("face", blockHit.getDirection().getName());
            lookingAt.addProperty("block", BuiltInRegistries.BLOCK.getKey(player.level().getBlockState(pos).getBlock()).toString());
            result.add("lookingAt", lookingAt);
        } else {
            result.add("lookingAt", JsonNull.INSTANCE);
        }
        return result;
    }

    private static JsonObject itemJson(ItemStack stack) {
        JsonObject json = new JsonObject();
        json.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        json.addProperty("count", stack.getCount());
        return json;
    }

    @Override
    public ServerPlayer requirePlayer(String name) throws ToolException {
        pruneDisconnected();
        return requireEntry(name).player();
    }

    @Override
    public List<ServerPlayer> activePlayers() {
        pruneDisconnected();
        List<ServerPlayer> result = new ArrayList<>(players.size());
        for (Entry entry : players.values()) {
            result.add(entry.player());
        }
        return List.copyOf(result);
    }

    JsonObject messages(String name, long sinceSeq, int limit, boolean clear) throws ToolException {
        pruneDisconnected();
        Entry entry = requireEntry(name);
        MessageBuffer.ReadResult read = entry.connection().messageBuffer().read(sinceSeq, limit, clear);

        JsonArray array = new JsonArray();
        for (MessageBuffer.Entry msg : read.messages()) {
            JsonObject msgJson = new JsonObject();
            msgJson.addProperty("seq", msg.seq());
            msgJson.addProperty("timestampMs", msg.timestampMs());
            msgJson.addProperty("kind", msg.kind());
            msgJson.addProperty("text", msg.text());
            array.add(msgJson);
        }

        JsonObject result = new JsonObject();
        result.addProperty("name", entry.name());
        result.addProperty("lastSeq", read.lastSeq());
        result.add("messages", array);
        return result;
    }

    JsonObject respawn(String name) throws ToolException {
        pruneDisconnected();
        Entry entry = requireEntry(name);
        ServerPlayer player = entry.player();
        if (!player.isDeadOrDying()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Player '" + name + "' is alive");
        }
        // The vanilla respawn packet path replaces the ServerPlayer instance and fires loader respawn events.
        player.connection.handleClientCommand(
            new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN)
        );
        ServerPlayer respawned = player.connection.player;
        players.put(normalizeKey(name), new Entry(entry.name(), respawned, entry.connection()));
        return state(name);
    }

    void scheduleReleaseUse(String name, int ticks) {
        releaseUseTicks.put(normalizeKey(name), ticks);
    }

    void clearScheduledReleaseUse(String name) {
        releaseUseTicks.remove(normalizeKey(name));
    }

    JsonObject despawn(String name) throws ToolException {
        pruneDisconnected();
        Entry entry = requireEntry(name);
        String key = normalizeKey(name);
        players.remove(key);
        releaseUseTicks.remove(key);
        disconnectEntry(entry, "Despawned by Saddle");

        JsonObject result = new JsonObject();
        result.addProperty("name", entry.name());
        result.addProperty("despawned", true);
        return result;
    }

    void tick() {
        if (players.isEmpty()) {
            return;
        }
        List<Map.Entry<String, Entry>> snapshot = new ArrayList<>(players.entrySet());
        for (Map.Entry<String, Entry> item : snapshot) {
            String key = item.getKey();
            Entry entry = item.getValue();
            entry.connection().tick();
            if (!entry.connection().isConnected() || entry.player().hasDisconnected()) {
                players.remove(key);
                releaseUseTicks.remove(key);
                continue;
            }
            Integer remaining = releaseUseTicks.get(key);
            if (remaining != null) {
                if (!entry.player().isUsingItem()) {
                    releaseUseTicks.remove(key);
                } else if (remaining <= 1) {
                    releaseUseTicks.remove(key);
                    entry.player().releaseUsingItem();
                } else {
                    releaseUseTicks.put(key, remaining - 1);
                }
            }
        }
    }

    void despawnAll() {
        List<Entry> snapshot = new ArrayList<>(players.values());
        players.clear();
        releaseUseTicks.clear();
        for (Entry entry : snapshot) {
            disconnectEntry(entry, "Server stopping");
        }
    }

    private void pruneDisconnected() {
        players.entrySet().removeIf(item -> {
            Entry entry = item.getValue();
            boolean disconnected = !entry.connection().isConnected() || entry.player().hasDisconnected();
            if (disconnected) {
                releaseUseTicks.remove(item.getKey());
            }
            return disconnected;
        });
    }

    private Entry requireEntry(String name) throws ToolException {
        if (name == null || name.isBlank()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Missing required 'name' argument");
        }
        Entry entry = players.get(normalizeKey(name));
        if (entry == null) {
            throw new ToolException(
                StandardTools.ERR_PLAYER_NOT_FOUND,
                "No active simulated player named '" + name + "'"
            );
        }
        return entry;
    }

    private static void disconnectEntry(Entry entry, String reason) {
        if (entry.connection().isConnected()) {
            entry.player().connection.disconnect(Component.literal(reason));
        }
        entry.connection().handleDisconnection();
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

    private static JsonObject toSummaryJson(ServerPlayer player) {
        JsonObject result = new JsonObject();
        result.addProperty("name", player.getGameProfile().getName());
        result.addProperty("uuid", player.getUUID().toString());
        result.addProperty("dimension", player.serverLevel().dimension().location().toString());
        result.addProperty("x", player.getX());
        result.addProperty("y", player.getY());
        result.addProperty("z", player.getZ());
        result.addProperty("gameMode", player.gameMode.getGameModeForPlayer().getName());
        return result;
    }

    private static String normalizeKey(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
