package dev.saddle.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import dev.saddle.core.ToolRegistry;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Registers simulated-player block/item interaction and nearby world inspection tools.
 */
final class WorldActionTools {
    static final int DEFAULT_RADIUS = 8;
    static final int MAX_RADIUS = 16;
    static final int DEFAULT_MAX_BLOCKS = 256;
    static final int MAX_BLOCKS_LIMIT = 2048;
    static final int MIN_HOLD_TICKS = 1;
    static final int MAX_HOLD_TICKS = 200;

    private WorldActionTools() {}

    static void registerAll(ToolRegistry registry, ServerThreadRunner runner, SimulatedPlayerManager manager) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(manager, "manager");

        registry.register(SaddleTool.of(
            StandardTools.PLAYER_INTERACT_BLOCK,
            "Right-clicks a block via ServerPlayerGameMode.useItemOn; fails with invalid_args if the block is out of vanilla reach (args: name, x, y, z, optional face, hand, sneaking, ignoreReach)",
            args -> interactBlock(runner, manager, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.PLAYER_USE_ITEM,
            "Uses or releases the held item (args: name, optional hand, sneaking, holdTicks 1..200, release)",
            args -> useItem(runner, manager, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.WORLD_NEARBY,
            "Inspects non-air blocks and entities near a simulated player or coordinate (args: player or x/y/z, optional dimension, radius<=16, includeBlocks, includeEntities, maxBlocks)",
            args -> nearby(runner, manager, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.WORLD_ENTITY_COUNT,
            "Counts loaded entities by type in one dimension or in all dimensions (args: optional dimension, type)",
            args -> entityCount(runner, args)
        ));
    }

    private static JsonElement interactBlock(ServerThreadRunner runner, SimulatedPlayerManager manager, JsonObject args)
        throws ToolException {
        String name = ToolArgs.requireString(args, "name");
        int x = ToolArgs.requireInt(args, "x");
        int y = ToolArgs.requireInt(args, "y");
        int z = ToolArgs.requireInt(args, "z");
        String faceName = ToolArgs.parseFaceName(ToolArgs.optionalString(args, "face"));
        String handName = ToolArgs.parseHandName(ToolArgs.optionalString(args, "hand"));
        Boolean sneakingOverride = ToolArgs.optionalNullableBoolean(args, "sneaking");
        boolean ignoreReach = ToolArgs.optionalBoolean(args, "ignoreReach", false);

        return runner.run(server -> {
            ServerPlayer player = manager.requirePlayer(name);
            Direction face = Objects.requireNonNull(Direction.byName(faceName));
            InteractionHand hand = toHand(handName);
            BlockPos pos = new BlockPos(x, y, z);
            if (!ignoreReach) {
                SimulatedPlayerManager.requireBlockInReach(player, pos);
            }
            Vec3 hitLocation = Vec3.atCenterOf(pos).add(
                face.getStepX() * 0.5,
                face.getStepY() * 0.5,
                face.getStepZ() * 0.5
            );
            BlockHitResult hitResult = new BlockHitResult(hitLocation, face, pos, false);

            boolean effectiveSneaking = sneakingOverride != null ? sneakingOverride : player.isShiftKeyDown();
            InteractionResult interaction = interactWithSneaking(
                player,
                hand,
                sneakingOverride,
                () -> player.gameMode.useItemOn(
                    player,
                    player.serverLevel(),
                    player.getItemInHand(hand),
                    hand,
                    hitResult
                )
            );

            BlockState afterState = player.serverLevel().getBlockState(pos);
            JsonObject result = new JsonObject();
            result.addProperty("name", player.getGameProfile().getName());
            result.addProperty("interactionResult", interaction.name());
            result.addProperty("hand", handName);
            result.addProperty("face", faceName);
            result.addProperty("sneaking", effectiveSneaking);
            result.addProperty("x", x);
            result.addProperty("y", y);
            result.addProperty("z", z);
            result.addProperty("block", BuiltInRegistries.BLOCK.getKey(afterState.getBlock()).toString());
            return result;
        });
    }

    private static JsonElement useItem(ServerThreadRunner runner, SimulatedPlayerManager manager, JsonObject args)
        throws ToolException {
        String name = ToolArgs.requireString(args, "name");
        String handName = ToolArgs.parseHandName(ToolArgs.optionalString(args, "hand"));
        Boolean sneakingOverride = ToolArgs.optionalNullableBoolean(args, "sneaking");
        Integer holdTicks = ToolArgs.parseOptionalBoundedInt(args, "holdTicks", MIN_HOLD_TICKS, MAX_HOLD_TICKS);
        boolean release = ToolArgs.optionalBoolean(args, "release", false);
        if (release && holdTicks != null) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Cannot combine 'release: true' with 'holdTicks'"
            );
        }

        return runner.run(server -> {
            ServerPlayer player = manager.requirePlayer(name);
            InteractionHand hand = toHand(handName);

            if (release) {
                manager.clearScheduledReleaseUse(name);
                boolean wasUsing = player.isUsingItem();
                if (wasUsing) {
                    player.releaseUsingItem();
                }
                ItemStack remaining = player.getItemInHand(hand);
                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("hand", handName);
                result.addProperty("released", wasUsing);
                result.addProperty("isUsingItem", player.isUsingItem());
                result.addProperty("item", BuiltInRegistries.ITEM.getKey(remaining.getItem()).toString());
                result.addProperty("count", remaining.getCount());
                return result;
            }

            boolean effectiveSneaking = sneakingOverride != null ? sneakingOverride : player.isShiftKeyDown();
            InteractionResult interaction = interactWithSneaking(
                player,
                hand,
                sneakingOverride,
                () -> player.gameMode.useItem(player, player.serverLevel(), player.getItemInHand(hand), hand)
            );

            boolean scheduledRelease = false;
            if (holdTicks != null && player.isUsingItem()) {
                manager.scheduleReleaseUse(name, holdTicks);
                scheduledRelease = true;
            } else {
                manager.clearScheduledReleaseUse(name);
            }

            ItemStack remaining = player.getItemInHand(hand);
            JsonObject result = new JsonObject();
            result.addProperty("name", player.getGameProfile().getName());
            result.addProperty("hand", handName);
            result.addProperty("sneaking", effectiveSneaking);
            result.addProperty("interactionResult", interaction.name());
            result.addProperty("isUsingItem", player.isUsingItem());
            if (scheduledRelease) {
                result.addProperty("holdTicks", holdTicks);
            }
            result.addProperty("item", BuiltInRegistries.ITEM.getKey(remaining.getItem()).toString());
            result.addProperty("count", remaining.getCount());
            return result;
        });
    }

    private static JsonElement nearby(ServerThreadRunner runner, SimulatedPlayerManager manager, JsonObject args)
        throws ToolException {
        String playerName = ToolArgs.optionalString(args, "player");
        String dimension = ToolArgs.optionalString(args, "dimension");
        Double x = ToolArgs.optionalDouble(args, "x");
        Double y = ToolArgs.optionalDouble(args, "y");
        Double z = ToolArgs.optionalDouble(args, "z");
        if (playerName != null && (dimension != null || x != null || y != null || z != null)) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Do not combine 'player' with 'dimension', 'x', 'y', or 'z'"
            );
        }
        if (playerName == null && (x == null || y == null || z == null)) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Provide either 'player' or all of 'x', 'y', 'z'");
        }
        int radius = ToolArgs.parseBoundedInt(args, "radius", DEFAULT_RADIUS, 1, MAX_RADIUS);
        boolean includeBlocks = ToolArgs.optionalBoolean(args, "includeBlocks", true);
        boolean includeEntities = ToolArgs.optionalBoolean(args, "includeEntities", true);
        int maxBlocks = ToolArgs.parseBoundedInt(args, "maxBlocks", DEFAULT_MAX_BLOCKS, 1, MAX_BLOCKS_LIMIT);

        return runner.run(server -> {
            ServerLevel level;
            double centerX;
            double centerY;
            double centerZ;
            if (playerName != null) {
                ServerPlayer player = manager.requirePlayer(playerName);
                level = player.serverLevel();
                centerX = player.getX();
                centerY = player.getY();
                centerZ = player.getZ();
            } else {
                level = SimulatedPlayerManager.resolveLevel(server, dimension);
                centerX = x;
                centerY = y;
                centerZ = z;
            }

            JsonObject result = new JsonObject();
            result.addProperty("dimension", level.dimension().location().toString());
            result.addProperty("x", centerX);
            result.addProperty("y", centerY);
            result.addProperty("z", centerZ);
            result.addProperty("radius", radius);

            if (includeEntities) {
                result.add("entities", collectNearbyEntities(level, centerX, centerY, centerZ, radius));
            }
            if (includeBlocks) {
                collectNearbyBlocks(level, centerX, centerY, centerZ, radius, maxBlocks, result);
            }

            return result;
        });
    }

    private static JsonArray collectNearbyEntities(
        ServerLevel level,
        double centerX,
        double centerY,
        double centerZ,
        int radius
    ) {
        AABB box = new AABB(
            centerX - radius,
            centerY - radius,
            centerZ - radius,
            centerX + radius,
            centerY + radius,
            centerZ + radius
        );
        List<Entity> entities = level.getEntities((Entity) null, box, entity -> true);
        JsonArray entityArray = new JsonArray();
        for (Entity entity : entities) {
            JsonObject entityJson = new JsonObject();
            entityJson.addProperty("id", entity.getId());
            entityJson.addProperty("uuid", entity.getUUID().toString());
            entityJson.addProperty("entityType", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
            entityJson.addProperty("name", entity.getName().getString());
            entityJson.addProperty("x", entity.getX());
            entityJson.addProperty("y", entity.getY());
            entityJson.addProperty("z", entity.getZ());
            entityJson.addProperty("distance", Math.sqrt(entity.distanceToSqr(centerX, centerY, centerZ)));
            entityArray.add(entityJson);
        }
        return entityArray;
    }

    private static void collectNearbyBlocks(
        ServerLevel level,
        double centerX,
        double centerY,
        double centerZ,
        int radius,
        int maxBlocks,
        JsonObject result
    ) {
        int baseX = (int) Math.floor(centerX);
        int baseY = (int) Math.floor(centerY);
        int baseZ = (int) Math.floor(centerZ);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        JsonArray blockArray = new JsonArray();

        for (int dy = -radius; dy <= radius; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    cursor.set(baseX + dx, baseY + dy, baseZ + dz);
                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir()) {
                        continue;
                    }
                    if (blockArray.size() >= maxBlocks) {
                        result.add("blocks", blockArray);
                        result.addProperty("blocksTruncated", true);
                        return;
                    }
                    JsonObject blockJson = new JsonObject();
                    blockJson.addProperty("x", cursor.getX());
                    blockJson.addProperty("y", cursor.getY());
                    blockJson.addProperty("z", cursor.getZ());
                    blockJson.addProperty("block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
                    blockArray.add(blockJson);
                }
            }
        }
        result.add("blocks", blockArray);
        result.addProperty("blocksTruncated", false);
    }

    private static JsonElement entityCount(ServerThreadRunner runner, JsonObject args) throws ToolException {
        String dimension = ToolArgs.optionalString(args, "dimension");
        String type = ToolArgs.optionalString(args, "type");

        return runner.run(server -> {
            String normalizedType = null;
            if (type != null) {
                ResourceLocation typeId = ResourceLocation.tryParse(type);
                if (typeId == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(typeId)) {
                    throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Unknown entity type: " + type);
                }
                normalizedType = typeId.toString();
            }
            Iterable<ServerLevel> levels = dimension != null
                ? List.of(SimulatedPlayerManager.resolveLevel(server, dimension))
                : server.getAllLevels();

            Map<String, Integer> counts = new TreeMap<>();
            int total = 0;
            for (ServerLevel level : levels) {
                for (Entity entity : level.getAllEntities()) {
                    String entityType = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
                    if (normalizedType == null || normalizedType.equals(entityType)) {
                        counts.merge(entityType, 1, Integer::sum);
                        total++;
                    }
                }
            }

            JsonObject countsJson = new JsonObject();
            counts.forEach(countsJson::addProperty);
            JsonObject result = new JsonObject();
            result.addProperty("dimension", dimension);
            result.addProperty("type", normalizedType);
            result.addProperty("total", total);
            result.add("counts", countsJson);
            return result;
        });
    }

    private static InteractionResult interactWithSneaking(
        ServerPlayer player,
        InteractionHand hand,
        Boolean sneakingOverride,
        Supplier<InteractionResult> action
    ) {
        boolean previousSneaking = player.isShiftKeyDown();
        if (sneakingOverride != null) {
            player.setShiftKeyDown(sneakingOverride);
        }
        try {
            InteractionResult interaction = action.get();
            if (interaction.shouldSwing()) {
                player.swing(hand, true);
            }
            return interaction;
        } finally {
            if (sneakingOverride != null) {
                player.setShiftKeyDown(previousSneaking);
            }
        }
    }

    private static InteractionHand toHand(String handName) {
        return "off".equals(handName) ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }
}
