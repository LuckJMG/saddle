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
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Registers simulated-player movement, block/item interaction, and nearby world inspection tools.
 */
final class WorldActionTools {
    static final int DEFAULT_RADIUS = 8;
    static final int MAX_RADIUS = 16;
    static final int DEFAULT_MAX_BLOCKS = 256;
    static final int MAX_BLOCKS_LIMIT = 2048;
    static final int MIN_HOLD_TICKS = 1;
    static final int MAX_HOLD_TICKS = 200;
    static final int DEFAULT_MAX_NBT_LENGTH = 8192;
    static final int MAX_NBT_LENGTH = 65536;

    private WorldActionTools() {}

    static void registerAll(ToolRegistry registry, ServerThreadRunner runner, SimulatedPlayerManager manager) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(manager, "manager");

        registry.register(new MoveTool(runner, manager));
        registry.register(new InteractBlockTool(runner, manager));
        registry.register(new UseItemTool(runner, manager));
        registry.register(new NearbyTool(runner, manager));
        registry.register(new EntityCountTool(runner));
        registry.register(new BlockEntityTool(runner));
        registry.register(new EntityTool(runner));
    }

    private static final class MoveTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private MoveTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_MOVE;
        }

        @Override
        public String description() {
            return "Moves, orients, and sets sneak state for a simulated player (args: name, optional dimension, x, y, z, yaw, pitch, lookAt, sneaking)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            String dimension = ToolArgs.optionalString(args, "dimension");
            Double x = ToolArgs.optionalDouble(args, "x");
            Double y = ToolArgs.optionalDouble(args, "y");
            Double z = ToolArgs.optionalDouble(args, "z");
            Double yaw = ToolArgs.optionalDouble(args, "yaw");
            Double pitch = ToolArgs.optionalDouble(args, "pitch");
            Boolean sneaking = ToolArgs.optionalNullableBoolean(args, "sneaking");
            JsonObject lookAt = ToolArgs.optionalObject(args, "lookAt");
            Double lookX = lookAt != null ? ToolArgs.requireDouble(lookAt, "x") : null;
            Double lookY = lookAt != null ? ToolArgs.requireDouble(lookAt, "y") : null;
            Double lookZ = lookAt != null ? ToolArgs.requireDouble(lookAt, "z") : null;

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                ServerLevel targetLevel = dimension != null
                    ? SimulatedPlayerManager.resolveLevel(server, dimension)
                    : player.serverLevel();

                double targetX = x != null ? x : player.getX();
                double targetY = y != null ? y : player.getY();
                double targetZ = z != null ? z : player.getZ();

                float targetYaw = yaw != null ? yaw.floatValue() : player.getYRot();
                float targetPitch = pitch != null ? pitch.floatValue() : player.getXRot();
                if (lookAt != null) {
                    double eyeY = targetY + player.getEyeHeight();
                    ToolArgs.LookRotation rotation = ToolArgs.computeLookAt(targetX, eyeY, targetZ, lookX, lookY, lookZ);
                    targetYaw = rotation.yaw();
                    targetPitch = rotation.pitch();
                }

                player.teleportTo(targetLevel, targetX, targetY, targetZ, targetYaw, targetPitch);
                player.setYHeadRot(targetYaw);
                if (sneaking != null) {
                    player.setShiftKeyDown(sneaking);
                }

                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("dimension", player.serverLevel().dimension().location().toString());
                result.addProperty("x", player.getX());
                result.addProperty("y", player.getY());
                result.addProperty("z", player.getZ());
                result.addProperty("yaw", player.getYRot());
                result.addProperty("pitch", player.getXRot());
                result.addProperty("sneaking", player.isShiftKeyDown());
                return result;
            });
        }
    }

    private static final class InteractBlockTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private InteractBlockTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_INTERACT_BLOCK;
        }

        @Override
        public String description() {
            return "Right-clicks a block via ServerPlayerGameMode.useItemOn (args: name, x, y, z, optional face, hand, sneaking)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            int x = ToolArgs.requireInt(args, "x");
            int y = ToolArgs.requireInt(args, "y");
            int z = ToolArgs.requireInt(args, "z");
            String faceName = ToolArgs.parseFaceName(ToolArgs.optionalString(args, "face"));
            String handName = ToolArgs.parseHandName(ToolArgs.optionalString(args, "hand"));
            Boolean sneakingOverride = ToolArgs.optionalNullableBoolean(args, "sneaking");

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                Direction face = toDirection(faceName);
                InteractionHand hand = toHand(handName);
                BlockPos pos = new BlockPos(x, y, z);
                Vec3 hitLocation = Vec3.atCenterOf(pos).add(
                    face.getStepX() * 0.5,
                    face.getStepY() * 0.5,
                    face.getStepZ() * 0.5
                );
                BlockHitResult hitResult = new BlockHitResult(hitLocation, face, pos, false);

                boolean previousSneaking = player.isShiftKeyDown();
                boolean effectiveSneaking = sneakingOverride != null ? sneakingOverride : previousSneaking;
                if (sneakingOverride != null) {
                    player.setShiftKeyDown(sneakingOverride);
                }

                InteractionResult interaction;
                try {
                    ItemStack heldItem = player.getItemInHand(hand);
                    interaction = player.gameMode.useItemOn(
                        player,
                        player.serverLevel(),
                        heldItem,
                        hand,
                        hitResult
                    );
                    if (interaction.shouldSwing()) {
                        player.swing(hand, true);
                    }
                } finally {
                    if (sneakingOverride != null) {
                        player.setShiftKeyDown(previousSneaking);
                    }
                }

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
    }

    private static final class UseItemTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private UseItemTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_USE_ITEM;
        }

        @Override
        public String description() {
            return "Uses or releases the held item (args: name, optional hand, sneaking, holdTicks 1..200, release)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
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

                boolean previousSneaking = player.isShiftKeyDown();
                boolean effectiveSneaking = sneakingOverride != null ? sneakingOverride : previousSneaking;
                if (sneakingOverride != null) {
                    player.setShiftKeyDown(sneakingOverride);
                }

                InteractionResult interaction;
                try {
                    ItemStack heldItem = player.getItemInHand(hand);
                    interaction = player.gameMode.useItem(player, player.serverLevel(), heldItem, hand);
                    if (interaction.shouldSwing()) {
                        player.swing(hand, true);
                    }
                } finally {
                    if (sneakingOverride != null) {
                        player.setShiftKeyDown(previousSneaking);
                    }
                }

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
    }

    private static final class NearbyTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private NearbyTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.WORLD_NEARBY;
        }

        @Override
        public String description() {
            return "Inspects non-air blocks and entities near a simulated player or coordinate (args: player or x/y/z, optional dimension, radius<=16, includeBlocks, includeEntities, maxBlocks)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String playerName = ToolArgs.optionalString(args, "player");
            String dimension = ToolArgs.optionalString(args, "dimension");
            Double x = ToolArgs.optionalDouble(args, "x");
            Double y = ToolArgs.optionalDouble(args, "y");
            Double z = ToolArgs.optionalDouble(args, "z");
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
                        entityJson.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
                        entityJson.addProperty("name", entity.getName().getString());
                        entityJson.addProperty("x", entity.getX());
                        entityJson.addProperty("y", entity.getY());
                        entityJson.addProperty("z", entity.getZ());
                        double dx = entity.getX() - centerX;
                        double dy = entity.getY() - centerY;
                        double dz = entity.getZ() - centerZ;
                        entityJson.addProperty("distance", Math.sqrt(dx * dx + dy * dy + dz * dz));
                        entityArray.add(entityJson);
                    }
                    result.add("entities", entityArray);
                }

                if (includeBlocks) {
                    int baseX = (int) Math.floor(centerX);
                    int baseY = (int) Math.floor(centerY);
                    int baseZ = (int) Math.floor(centerZ);
                    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
                    JsonArray blockArray = new JsonArray();
                    boolean truncated = false;

                    outer:
                    for (int dy = -radius; dy <= radius; dy++) {
                        for (int dx = -radius; dx <= radius; dx++) {
                            for (int dz = -radius; dz <= radius; dz++) {
                                cursor.set(baseX + dx, baseY + dy, baseZ + dz);
                                BlockState state = level.getBlockState(cursor);
                                if (state.isAir()) {
                                    continue;
                                }
                                if (blockArray.size() >= maxBlocks) {
                                    truncated = true;
                                    break outer;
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
                    result.addProperty("blocksTruncated", truncated);
                }

                return result;
            });
        }
    }

    private static final class EntityCountTool implements SaddleTool {
        private final ServerThreadRunner runner;

        private EntityCountTool(ServerThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.WORLD_ENTITY_COUNT;
        }

        @Override
        public String description() {
            return "Counts loaded entities by type in one dimension or in all dimensions (args: optional dimension, type)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String dimension = ToolArgs.optionalString(args, "dimension");
            String type = ToolArgs.optionalString(args, "type");

            return runner.run(server -> {
                if (type != null) {
                    ResourceLocation typeId = ResourceLocation.tryParse(type);
                    if (typeId == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(typeId)) {
                        throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Unknown entity type: " + type);
                    }
                }
                Iterable<ServerLevel> levels = dimension != null
                    ? List.of(SimulatedPlayerManager.resolveLevel(server, dimension))
                    : server.getAllLevels();

                Map<String, Integer> counts = new TreeMap<>();
                int total = 0;
                for (ServerLevel level : levels) {
                    for (Entity entity : level.getAllEntities()) {
                        String entityType = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
                        if (type == null || type.equals(entityType)) {
                            counts.merge(entityType, 1, Integer::sum);
                            total++;
                        }
                    }
                }

                JsonObject countsJson = new JsonObject();
                counts.forEach(countsJson::addProperty);
                JsonObject result = new JsonObject();
                result.addProperty("dimension", dimension);
                result.addProperty("type", type);
                result.addProperty("total", total);
                result.add("counts", countsJson);
                return result;
            });
        }
    }

    private static final class BlockEntityTool implements SaddleTool {
        private final ServerThreadRunner runner;

        private BlockEntityTool(ServerThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.WORLD_BLOCK_ENTITY;
        }

        @Override
        public String description() {
            return "Returns the block and the block entity NBT (SNBT) at one loaded position (args: x, y, z, optional dimension, maxLength 1..65536)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String dimension = ToolArgs.optionalString(args, "dimension");
            int x = ToolArgs.requireInt(args, "x");
            int y = ToolArgs.requireInt(args, "y");
            int z = ToolArgs.requireInt(args, "z");
            int maxLength = ToolArgs.parseBoundedInt(args, "maxLength", DEFAULT_MAX_NBT_LENGTH, 1, MAX_NBT_LENGTH);

            return runner.run(server -> {
                ServerLevel level = SimulatedPlayerManager.resolveLevel(server, dimension);
                BlockPos pos = new BlockPos(x, y, z);
                if (!level.isLoaded(pos)) {
                    throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Position " + x + " " + y + " " + z + " is not loaded");
                }

                JsonObject result = new JsonObject();
                result.addProperty("dimension", level.dimension().location().toString());
                result.addProperty("x", x);
                result.addProperty("y", y);
                result.addProperty("z", z);
                result.addProperty("block", BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString());
                BlockEntity blockEntity = level.getBlockEntity(pos);
                if (blockEntity == null) {
                    result.addProperty("truncated", false);
                    return result;
                }
                String snbt = blockEntity.saveWithoutMetadata(level.registryAccess()).toString();
                boolean truncated = snbt.length() > maxLength;
                result.addProperty("blockEntity", BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType()).toString());
                result.addProperty("nbt", truncated ? snbt.substring(0, maxLength) : snbt);
                result.addProperty("nbtLength", snbt.length());
                result.addProperty("truncated", truncated);
                return result;
            });
        }
    }

    private static final class EntityTool implements SaddleTool {
        private final ServerThreadRunner runner;

        private EntityTool(ServerThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.WORLD_ENTITY;
        }

        @Override
        public String description() {
            return "Returns the state and the NBT (SNBT) of one loaded entity in any dimension (args: uuid, optional maxLength 1..65536)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            UUID uuid = ToolArgs.requireUuid(args, "uuid");
            int maxLength = ToolArgs.parseBoundedInt(args, "maxLength", DEFAULT_MAX_NBT_LENGTH, 1, MAX_NBT_LENGTH);

            return runner.run(server -> {
                Entity entity = null;
                for (ServerLevel level : server.getAllLevels()) {
                    entity = level.getEntity(uuid);
                    if (entity != null) {
                        break;
                    }
                }
                if (entity == null) {
                    throw new ToolException(StandardTools.ERR_ENTITY_NOT_FOUND, "No loaded entity with UUID " + uuid);
                }

                JsonObject result = new JsonObject();
                result.addProperty("uuid", entity.getUUID().toString());
                result.addProperty("id", entity.getId());
                result.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
                result.addProperty("name", entity.getName().getString());
                result.addProperty("dimension", entity.level().dimension().location().toString());
                result.addProperty("x", entity.getX());
                result.addProperty("y", entity.getY());
                result.addProperty("z", entity.getZ());
                result.addProperty("yaw", entity.getYRot());
                result.addProperty("pitch", entity.getXRot());
                result.addProperty("isAlive", entity.isAlive());
                if (entity.getVehicle() != null) {
                    result.addProperty("vehicle", entity.getVehicle().getUUID().toString());
                }
                JsonArray passengers = new JsonArray();
                for (Entity passenger : entity.getPassengers()) {
                    passengers.add(passenger.getUUID().toString());
                }
                result.add("passengers", passengers);
                if (entity instanceof LivingEntity living) {
                    result.addProperty("health", living.getHealth());
                    result.addProperty("maxHealth", living.getMaxHealth());
                    result.add("effects", SimulatedPlayerManager.effectsJson(living));
                }
                String snbt = entity.saveWithoutId(new CompoundTag()).toString();
                boolean truncated = snbt.length() > maxLength;
                result.addProperty("nbt", truncated ? snbt.substring(0, maxLength) : snbt);
                result.addProperty("nbtLength", snbt.length());
                result.addProperty("truncated", truncated);
                return result;
            });
        }
    }

    private static InteractionHand toHand(String handName) {
        return "off".equals(handName) ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    private static Direction toDirection(String faceName) {
        return switch (faceName) {
            case "down" -> Direction.DOWN;
            case "up" -> Direction.UP;
            case "north" -> Direction.NORTH;
            case "south" -> Direction.SOUTH;
            case "west" -> Direction.WEST;
            case "east" -> Direction.EAST;
            default -> throw new IllegalStateException("Unexpected face: " + faceName);
        };
    }
}
