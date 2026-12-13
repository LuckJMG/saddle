package dev.saddle.neoforge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.ToolException;
import dev.saddle.core.ToolRegistry;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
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
 * Registers simulated-player movement, block/item interaction, and nearby world inspection tools.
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

        registry.register(new MoveTool(runner, manager));
        registry.register(new InteractBlockTool(runner, manager));
        registry.register(new UseItemTool(runner, manager));
        registry.register(new NearbyTool(runner, manager));
    }

    /**
     * Pure-Java argument validation and angle helpers with no Minecraft class dependencies
     * so unit tests can exercise them without bootstrapping the game.
     */
    static final class Helpers {
        private Helpers() {}

        record Rotation(float yaw, float pitch) {}

        static Rotation computeLookAt(
            double eyeX,
            double eyeY,
            double eyeZ,
            double targetX,
            double targetY,
            double targetZ
        ) {
            double dx = targetX - eyeX;
            double dy = targetY - eyeY;
            double dz = targetZ - eyeZ;
            double horizontalDist = Math.sqrt(dx * dx + dz * dz);
            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horizontalDist)));
            return new Rotation(yaw, pitch);
        }

        static String parseHandName(String raw) throws ToolException {
            if (raw == null) {
                return "main";
            }
            String normalized = raw.toLowerCase(Locale.ROOT);
            if ("main".equals(normalized) || "off".equals(normalized)) {
                return normalized;
            }
            throw new ToolException("invalid_args", "Argument 'hand' must be 'main' or 'off'");
        }

        static String parseFaceName(String raw) throws ToolException {
            if (raw == null) {
                return "up";
            }
            String normalized = raw.toLowerCase(Locale.ROOT);
            return switch (normalized) {
                case "down", "up", "north", "south", "west", "east" -> normalized;
                default -> throw new ToolException(
                    "invalid_args",
                    "Argument 'face' must be one of down, up, north, south, west, east"
                );
            };
        }

        static int parseBoundedInt(JsonObject args, String key, int defaultValue, int min, int max)
            throws ToolException {
            Integer parsed = optionalInt(args, key);
            int value = parsed != null ? parsed : defaultValue;
            if (value < min || value > max) {
                throw new ToolException(
                    "invalid_args",
                    "Argument '" + key + "' must be between " + min + " and " + max
                );
            }
            return value;
        }

        static int requireInt(JsonObject args, String key) throws ToolException {
            Integer value = optionalInt(args, key);
            if (value == null) {
                throw new ToolException("invalid_args", "Missing required integer argument '" + key + "'");
            }
            return value;
        }

        static Integer optionalInt(JsonObject args, String key) throws ToolException {
            if (args == null || !args.has(key) || args.get(key).isJsonNull()) {
                return null;
            }
            JsonElement element = args.get(key);
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
                throw new ToolException("invalid_args", "Argument '" + key + "' must be an integer");
            }
            double raw = element.getAsDouble();
            if (!Double.isFinite(raw) || raw != Math.rint(raw) || raw < Integer.MIN_VALUE || raw > Integer.MAX_VALUE) {
                throw new ToolException("invalid_args", "Argument '" + key + "' must be an integer");
            }
            return (int) raw;
        }

        static Integer parseOptionalBoundedInt(JsonObject args, String key, int min, int max) throws ToolException {
            Integer value = optionalInt(args, key);
            if (value == null) {
                return null;
            }
            if (value < min || value > max) {
                throw new ToolException(
                    "invalid_args",
                    "Argument '" + key + "' must be between " + min + " and " + max
                );
            }
            return value;
        }

        static Boolean optionalNullableBoolean(JsonObject args, String key) throws ToolException {
            if (args == null || !args.has(key) || args.get(key).isJsonNull()) {
                return null;
            }
            JsonElement element = args.get(key);
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
                throw new ToolException("invalid_args", "Argument '" + key + "' must be a boolean");
            }
            return element.getAsBoolean();
        }

        static boolean optionalBoolean(JsonObject args, String key, boolean defaultValue) throws ToolException {
            Boolean parsed = optionalNullableBoolean(args, key);
            return parsed != null ? parsed : defaultValue;
        }

        static double requireDouble(JsonObject args, String key) throws ToolException {
            Double value = PlayerTools.optionalDouble(args, key);
            if (value == null) {
                throw new ToolException("invalid_args", "Missing required number argument '" + key + "'");
            }
            return value;
        }

        static JsonObject optionalObject(JsonObject args, String key) throws ToolException {
            if (args == null || !args.has(key) || args.get(key).isJsonNull()) {
                return null;
            }
            JsonElement element = args.get(key);
            if (!element.isJsonObject()) {
                throw new ToolException("invalid_args", "Argument '" + key + "' must be a JSON object");
            }
            return element.getAsJsonObject();
        }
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
            return "player.move";
        }

        @Override
        public String description() {
            return "Moves, orients, and sets sneak state for a simulated player (args: name, optional dimension, x, y, z, yaw, pitch, lookAt, sneaking)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            String dimension = PlayerTools.optionalString(args, "dimension");
            Double x = PlayerTools.optionalDouble(args, "x");
            Double y = PlayerTools.optionalDouble(args, "y");
            Double z = PlayerTools.optionalDouble(args, "z");
            Double yaw = PlayerTools.optionalDouble(args, "yaw");
            Double pitch = PlayerTools.optionalDouble(args, "pitch");
            Boolean sneaking = Helpers.optionalNullableBoolean(args, "sneaking");
            JsonObject lookAt = Helpers.optionalObject(args, "lookAt");
            Double lookX = lookAt != null ? Helpers.requireDouble(lookAt, "x") : null;
            Double lookY = lookAt != null ? Helpers.requireDouble(lookAt, "y") : null;
            Double lookZ = lookAt != null ? Helpers.requireDouble(lookAt, "z") : null;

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
                    Helpers.Rotation rotation = Helpers.computeLookAt(targetX, eyeY, targetZ, lookX, lookY, lookZ);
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
            return "player.interact_block";
        }

        @Override
        public String description() {
            return "Right-clicks a block via ServerPlayerGameMode.useItemOn (args: name, x, y, z, optional face, hand, sneaking)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            int x = Helpers.requireInt(args, "x");
            int y = Helpers.requireInt(args, "y");
            int z = Helpers.requireInt(args, "z");
            String faceName = Helpers.parseFaceName(PlayerTools.optionalString(args, "face"));
            String handName = Helpers.parseHandName(PlayerTools.optionalString(args, "hand"));
            Boolean sneakingOverride = Helpers.optionalNullableBoolean(args, "sneaking");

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
            return "player.use_item";
        }

        @Override
        public String description() {
            return "Uses or releases the held item (args: name, optional hand, sneaking, holdTicks 1..200, release)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            String handName = Helpers.parseHandName(PlayerTools.optionalString(args, "hand"));
            Boolean sneakingOverride = Helpers.optionalNullableBoolean(args, "sneaking");
            Integer holdTicks = Helpers.parseOptionalBoundedInt(args, "holdTicks", MIN_HOLD_TICKS, MAX_HOLD_TICKS);
            boolean release = Helpers.optionalBoolean(args, "release", false);
            if (release && holdTicks != null) {
                throw new ToolException("invalid_args", "Cannot combine 'release: true' with 'holdTicks'");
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
            return "world.nearby";
        }

        @Override
        public String description() {
            return "Inspects non-air blocks and entities near a simulated player or coordinate (args: player or x/y/z, optional dimension, radius<=16, includeBlocks, includeEntities, maxBlocks)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String playerName = PlayerTools.optionalString(args, "player");
            String dimension = PlayerTools.optionalString(args, "dimension");
            Double x = PlayerTools.optionalDouble(args, "x");
            Double y = PlayerTools.optionalDouble(args, "y");
            Double z = PlayerTools.optionalDouble(args, "z");
            if (playerName == null && (x == null || y == null || z == null)) {
                throw new ToolException("invalid_args", "Provide either 'player' or all of 'x', 'y', 'z'");
            }
            int radius = Helpers.parseBoundedInt(args, "radius", DEFAULT_RADIUS, 1, MAX_RADIUS);
            boolean includeBlocks = Helpers.optionalBoolean(args, "includeBlocks", true);
            boolean includeEntities = Helpers.optionalBoolean(args, "includeEntities", true);
            int maxBlocks = Helpers.parseBoundedInt(args, "maxBlocks", DEFAULT_MAX_BLOCKS, 1, MAX_BLOCKS_LIMIT);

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
