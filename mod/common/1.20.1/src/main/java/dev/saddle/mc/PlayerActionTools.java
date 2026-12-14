package dev.saddle.mc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import dev.saddle.core.ToolRegistry;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Registers tick-driven simulated-player actions (walking and mining) and the tools that wait for or cancel them.
 * Each player runs at most one action, and a new action cancels the current one.
 */
final class PlayerActionTools {
    static final int DEFAULT_MAX_TICKS = 600;
    static final int MAX_TICKS = 6000;
    static final int DEFAULT_WAIT_TIMEOUT_MS = 15_000;
    static final int MIN_WAIT_TIMEOUT_MS = 1_000;
    static final int MAX_WAIT_TIMEOUT_MS = 30_000;
    /** The vanilla client waits 5 ticks after a block breaks before it starts to mine the next block. */
    static final int DESTROY_DELAY_TICKS = 5;

    private PlayerActionTools() {}

    static void registerAll(ToolRegistry registry, ServerThreadRunner runner, SimulatedPlayerManager manager) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(manager, "manager");

        registry.register(new WalkTool(runner, manager));
        registry.register(new BreakBlockTool(runner, manager));
        registry.register(new WaitActionTool(runner, manager));
        registry.register(new CancelActionTool(runner, manager));
    }

    private static final class WalkTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private WalkTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_WALK;
        }

        @Override
        public String description() {
            return "Starts to walk a simulated player in a straight line to a target with gravity, collision, and 1-block jumps; a sneaking player walks slower and does not fall off edges; wait with player.wait_action (args: name, x, y, z, optional sprint, sneaking, maxTicks 1..6000)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            Vec3 target = new Vec3(ToolArgs.requireDouble(args, "x"), ToolArgs.requireDouble(args, "y"), ToolArgs.requireDouble(args, "z"));
            boolean sprint = ToolArgs.optionalBoolean(args, "sprint", false);
            boolean sneaking = ToolArgs.optionalBoolean(args, "sneaking", false);
            int maxTicks = ToolArgs.parseBoundedInt(args, "maxTicks", DEFAULT_MAX_TICKS, 1, MAX_TICKS);
            return runner.run(server -> manager.startAction(name, new WalkAction(target, sprint, sneaking, maxTicks)));
        }
    }

    private static final class BreakBlockTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private BreakBlockTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_BREAK_BLOCK;
        }

        @Override
        public String description() {
            return "Breaks one block; the default mode starts to mine it with the held item at the real destroy speed, returns status running, and ends via player.wait_action, while instant true breaks it at once; final fields: name, action, status, optional reason, ticks, x, y, z, previousBlock, block; fails with invalid_args if out of vanilla reach unless ignoreReach is true (args: name, x, y, z, optional face, maxTicks 1..6000, instant, ignoreReach)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            int x = ToolArgs.requireInt(args, "x");
            int y = ToolArgs.requireInt(args, "y");
            int z = ToolArgs.requireInt(args, "z");
            boolean instant = ToolArgs.optionalBoolean(args, "instant", false);
            String face = ToolArgs.optionalString(args, "face");
            Integer rawMaxTicks = ToolArgs.optionalInt(args, "maxTicks");
            if (instant && (face != null || rawMaxTicks != null)) {
                throw new ToolException(
                    StandardTools.ERR_INVALID_ARGS,
                    "'face' and 'maxTicks' apply only to the default mining mode, so they cannot be set with instant true"
                );
            }
            Direction direction = face != null ? Direction.byName(ToolArgs.parseFaceName(face)) : null;
            int maxTicks = instant ? 0 : ToolArgs.parseBoundedInt(args, "maxTicks", DEFAULT_MAX_TICKS, 1, MAX_TICKS);
            boolean ignoreReach = ToolArgs.optionalBoolean(args, "ignoreReach", false);
            BlockPos pos = new BlockPos(x, y, z);

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                if (!ignoreReach) {
                    SimulatedPlayerManager.requireBlockInReach(player, pos);
                }
                return instant ? breakAtOnce(player, pos) : manager.startAction(name, new MineAction(pos, direction, maxTicks));
            });
        }

        private static JsonObject breakAtOnce(ServerPlayer player, BlockPos pos) {
            BlockState beforeState = player.serverLevel().getBlockState(pos);
            String previousBlock = BuiltInRegistries.BLOCK.getKey(beforeState.getBlock()).toString();

            boolean destroyed = !beforeState.isAir() && player.gameMode.destroyBlock(pos);
            if (destroyed) {
                player.swing(InteractionHand.MAIN_HAND, true);
            }

            BlockState afterState = player.serverLevel().getBlockState(pos);
            String status = destroyed ? "completed" : "failed";
            String reason = destroyed
                ? null
                : (beforeState.isAir() ? "Block is air" : "Server refused to break the block");
            JsonObject result = SimulatedPlayerManager.actionStatus(status, reason);
            result.addProperty("name", player.getGameProfile().getName());
            result.addProperty("action", "break_block");
            result.addProperty("ticks", 0);
            result.addProperty("x", pos.getX());
            result.addProperty("y", pos.getY());
            result.addProperty("z", pos.getZ());
            result.addProperty("previousBlock", previousBlock);
            result.addProperty("block", BuiltInRegistries.BLOCK.getKey(afterState.getBlock()).toString());
            return result;
        }
    }

    private static final class WaitActionTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private WaitActionTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_WAIT_ACTION;
        }

        @Override
        public String description() {
            return "Waits until the current or last action of a simulated player ends and returns its result (args: name, optional timeoutMs 1000..30000)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            int timeoutMs = ToolArgs.parseBoundedInt(args, "timeoutMs", DEFAULT_WAIT_TIMEOUT_MS, MIN_WAIT_TIMEOUT_MS, MAX_WAIT_TIMEOUT_MS);
            CompletableFuture<JsonObject> result = runner.run(server -> manager.actionResult(name));
            try {
                return result.get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                throw new ToolException(StandardTools.ERR_WAIT_TIMEOUT, "Action of '" + name + "' still runs after " + timeoutMs + "ms");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ToolException("interrupted", "Wait interrupted");
            } catch (ExecutionException e) {
                throw new IllegalStateException("Action results complete only normally", e);
            }
        }
    }

    private static final class CancelActionTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private CancelActionTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_CANCEL_ACTION;
        }

        @Override
        public String description() {
            return "Cancels the running action of a simulated player (args: name)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            return runner.run(server -> manager.cancelAction(name));
        }
    }

    /**
     * Walks toward a target with vanilla LivingEntity.travel physics, as a client does for its own player.
     * The packet listener tick reverts the position that doTick computes, so this action keeps its own motion.
     */
    private static final class WalkAction implements SimulatedPlayerManager.PlayerAction {
        private static final double ARRIVAL_DISTANCE = 0.5;
        private static final double ARRIVAL_HEIGHT = 1.0;
        private static final int STUCK_TICKS = 40;
        private static final double MIN_PROGRESS = 0.05;
        // The sneaking input factor of LocalPlayer.aiStep in Minecraft 1.20.1, without Swift Sneak.
        private static final float SNEAKING_SPEED = 0.3F;

        private final Vec3 target;
        private final boolean sprint;
        private final boolean sneaking;
        private final int maxTicks;
        private int ticks;
        private Boolean previousShiftKeyDown;
        private Vec3 motion;
        private boolean horizontalCollision;
        private double bestDistance = Double.MAX_VALUE;
        private int ticksWithoutProgress;

        private WalkAction(Vec3 target, boolean sprint, boolean sneaking, int maxTicks) {
            this.target = target;
            this.sprint = sprint;
            this.sneaking = sneaking;
            this.maxTicks = maxTicks;
        }

        @Override
        public String kind() {
            return "walk";
        }

        @Override
        public JsonObject tick(ServerPlayer player) {
            if (player.isPassenger()) {
                return result("failed", "Player rides an entity", player);
            }
            if (previousShiftKeyDown == null) {
                previousShiftKeyDown = player.isShiftKeyDown();
                if (sneaking) {
                    player.setShiftKeyDown(true);
                }
            }
            if (motion != null) {
                player.setDeltaMovement(motion);
            }
            ticks++;
            double dx = target.x - player.getX();
            double dz = target.z - player.getZ();
            boolean arrived = dx * dx + dz * dz <= ARRIVAL_DISTANCE * ARRIVAL_DISTANCE;
            if (arrived && player.onGround() && Math.abs(target.y - player.getY()) <= ARRIVAL_HEIGHT) {
                return result("completed", null, player);
            }
            if (ticks > maxTicks) {
                return result("failed", "Target not reached within maxTicks", player);
            }

            float forward = 0.0F;
            if (!arrived) {
                float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
                player.setYRot(yaw);
                player.setYHeadRot(yaw);
                // The client scales its own input by the sneaking speed, and the server does not.
                forward = sneaking ? SNEAKING_SPEED : 1.0F;
                if (horizontalCollision && player.onGround()) {
                    player.jumpFromGround();
                }
            }
            player.setSprinting(sprint && !sneaking && !arrived);
            Vec3 start = player.position();
            player.travel(new Vec3(0.0, 0.0, forward));
            motion = player.getDeltaMovement();
            horizontalCollision = player.horizontalCollision;
            // ServerPlayer applies fall damage only from client movement packets, through doCheckFallDamage.
            Vec3 moved = player.position().subtract(start);
            player.doCheckFallDamage(moved.x, moved.y, moved.z, player.onGround());
            player.serverLevel().getChunkSource().move(player);

            // Count ground or horizontally blocked ticks without progress, so a free fall does not count as stuck.
            double distance = Math.hypot(target.x - player.getX(), target.z - player.getZ());
            if (distance < bestDistance - MIN_PROGRESS) {
                bestDistance = distance;
                ticksWithoutProgress = 0;
            } else if (!arrived && (player.onGround() || horizontalCollision) && ++ticksWithoutProgress >= STUCK_TICKS) {
                return result("failed", "Player is stuck", player);
            }
            return null;
        }

        private JsonObject result(String status, String reason, ServerPlayer player) {
            stop(player);
            JsonObject result = SimulatedPlayerManager.actionStatus(status, reason);
            result.addProperty("x", player.getX());
            result.addProperty("y", player.getY());
            result.addProperty("z", player.getZ());
            result.addProperty("distance", player.position().distanceTo(target));
            return result;
        }

        @Override
        public void cancel(ServerPlayer player) {
            stop(player);
        }

        private void stop(ServerPlayer player) {
            player.setSprinting(false);
            if (previousShiftKeyDown != null) {
                player.setShiftKeyDown(previousShiftKeyDown);
            }
        }
    }

    /**
     * Mines one block through the vanilla START and STOP destroy actions, as a client does.
     * The server checks the same progress formula, so STOP succeeds at the first tick where progress reaches 1.
     */
    private static final class MineAction implements SimulatedPlayerManager.PlayerAction {
        private enum Phase {
            READY,
            MINING,
            COOLDOWN
        }

        private final BlockPos pos;
        private final Direction requestedFace;
        private final int maxTicks;
        private Phase phase = Phase.READY;
        private Direction face;
        private BlockState target;
        private int miningTicks;
        private int delayTicks;
        private JsonObject outcome;

        private MineAction(BlockPos pos, Direction requestedFace, int maxTicks) {
            this.pos = pos;
            this.requestedFace = requestedFace;
            this.maxTicks = maxTicks;
        }

        @Override
        public String kind() {
            return "break_block";
        }

        @Override
        public JsonObject tick(ServerPlayer player) {
            ServerLevel level = player.serverLevel();
            return switch (phase) {
                case COOLDOWN -> --delayTicks <= 0 ? outcome : null;
                case READY -> start(player, level, level.getBlockState(pos));
                case MINING -> tickMining(player, level, level.getBlockState(pos));
            };
        }

        private JsonObject tickMining(ServerPlayer player, ServerLevel level, BlockState state) {
            if (state != target) {
                return result("failed", "Block changed while mining", state);
            }
            miningTicks++;
            if (miningTicks > maxTicks) {
                cancel(player);
                return result("failed", "Block did not break within maxTicks", state);
            }
            if (state.getDestroyProgress(player, level, pos) * (miningTicks + 1) < 1.0F) {
                return null;
            }
            player.gameMode.handleBlockBreakAction(pos, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, face, level.getMaxBuildHeight(), 0);
            return broken(level);
        }

        private JsonObject start(ServerPlayer player, ServerLevel level, BlockState state) {
            target = state;
            if (state.isAir()) {
                return result("failed", "Block is air", state);
            }
            if (!player.isCreative() && state.getDestroyProgress(player, level, pos) <= 0.0F) {
                return result("failed", "Block cannot be mined", state);
            }
            Vec3 center = Vec3.atCenterOf(pos);
            Vec3 eye = player.getEyePosition();
            face = requestedFace != null
                ? requestedFace
                : Direction.getNearest(eye.x - center.x, eye.y - center.y, eye.z - center.z);
            ToolArgs.LookRotation look = ToolArgs.computeLookAt(eye.x, eye.y, eye.z, center.x, center.y, center.z);
            player.setYRot(look.yaw());
            player.setXRot(look.pitch());
            player.setYHeadRot(look.yaw());

            phase = Phase.MINING;
            miningTicks = 0;
            player.swing(InteractionHand.MAIN_HAND);
            player.gameMode.handleBlockBreakAction(pos, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, face, level.getMaxBuildHeight(), 0);
            return level.getBlockState(pos) != target ? broken(level) : null;
        }

        private JsonObject broken(ServerLevel level) {
            BlockState after = level.getBlockState(pos);
            if (after == target) {
                return result("failed", "Server refused to break the block", after);
            }
            outcome = result("completed", null, after);
            delayTicks = DESTROY_DELAY_TICKS;
            phase = Phase.COOLDOWN;
            return null;
        }

        private JsonObject result(String status, String reason, BlockState after) {
            JsonObject result = SimulatedPlayerManager.actionStatus(status, reason);
            result.addProperty("x", pos.getX());
            result.addProperty("y", pos.getY());
            result.addProperty("z", pos.getZ());
            result.addProperty("previousBlock", BuiltInRegistries.BLOCK.getKey(target.getBlock()).toString());
            result.addProperty("block", BuiltInRegistries.BLOCK.getKey(after.getBlock()).toString());
            return result;
        }

        @Override
        public void cancel(ServerPlayer player) {
            if (phase == Phase.MINING) {
                player.gameMode.handleBlockBreakAction(pos, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, face, player.serverLevel().getMaxBuildHeight(), 0);
            }
        }
    }
}
