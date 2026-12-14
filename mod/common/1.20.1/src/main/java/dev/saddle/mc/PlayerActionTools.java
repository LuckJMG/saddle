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
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Registers tick-driven simulated-player actions (mining) and the tools that wait for or cancel them.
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

        registry.register(new MineTool(runner, manager));
        registry.register(new WaitActionTool(runner, manager));
        registry.register(new CancelActionTool(runner, manager));
    }

    private static final class MineTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private MineTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_MINE;
        }

        @Override
        public String description() {
            return "Starts to mine a block with the held item at the real destroy speed; wait with player.wait_action (args: name, x, y, z, optional face, maxTicks 1..6000)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            BlockPos pos = new BlockPos(ToolArgs.requireInt(args, "x"), ToolArgs.requireInt(args, "y"), ToolArgs.requireInt(args, "z"));
            String face = ToolArgs.optionalString(args, "face");
            Direction direction = face != null ? Direction.byName(ToolArgs.parseFaceName(face)) : null;
            int maxTicks = ToolArgs.parseBoundedInt(args, "maxTicks", DEFAULT_MAX_TICKS, 1, MAX_TICKS);
            return runner.run(server -> manager.startAction(name, new MineAction(pos, direction, maxTicks)));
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
     * Mines one block through the vanilla START and STOP destroy actions, as a client does.
     * The server checks the same progress formula, so STOP succeeds at the first tick where progress reaches 1.
     */
    private static final class MineAction implements SimulatedPlayerManager.PlayerAction {
        private final BlockPos pos;
        private final Direction requestedFace;
        private final int maxTicks;
        private Direction face;
        private BlockState target;
        private int miningTicks = -1;
        private int delayTicks = -1;
        private JsonObject outcome;

        private MineAction(BlockPos pos, Direction requestedFace, int maxTicks) {
            this.pos = pos;
            this.requestedFace = requestedFace;
            this.maxTicks = maxTicks;
        }

        @Override
        public String kind() {
            return "mine";
        }

        @Override
        public JsonObject tick(ServerPlayer player) {
            ServerLevel level = player.serverLevel();
            if (delayTicks >= 0) {
                return --delayTicks <= 0 ? outcome : null;
            }
            BlockState state = level.getBlockState(pos);
            if (miningTicks < 0) {
                return start(player, level, state);
            }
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
            if (state.isAir()) {
                return result("failed", "Block is air", state);
            }
            if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > ServerGamePacketListenerImpl.MAX_INTERACTION_DISTANCE) {
                return result("failed", "Block is out of reach", state);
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

            target = state;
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
            return null;
        }

        private JsonObject result(String status, String reason, BlockState after) {
            JsonObject result = SimulatedPlayerManager.actionStatus(status, reason);
            result.addProperty("x", pos.getX());
            result.addProperty("y", pos.getY());
            result.addProperty("z", pos.getZ());
            if (target != null) {
                result.addProperty("minedBlock", BuiltInRegistries.BLOCK.getKey(target.getBlock()).toString());
            }
            result.addProperty("block", BuiltInRegistries.BLOCK.getKey(after.getBlock()).toString());
            return result;
        }

        @Override
        public void cancel(ServerPlayer player) {
            if (miningTicks >= 0 && delayTicks < 0) {
                player.gameMode.handleBlockBreakAction(pos, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, face, player.serverLevel().getMaxBuildHeight(), 0);
            }
        }
    }
}
