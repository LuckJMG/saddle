package dev.saddle.mc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import dev.saddle.core.ToolRegistry;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Registers player inventory, entity combat/interaction, and block-breaking tools
 * covering actions that Minecraft server console commands cannot perform.
 */
final class InventoryCombatTools {
    private InventoryCombatTools() {}

    static void registerAll(ToolRegistry registry, ServerThreadRunner runner, SimulatedPlayerManager manager) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(manager, "manager");

        registry.register(new SelectSlotTool(runner, manager));
        registry.register(new DropItemTool(runner, manager));
        registry.register(new AttackEntityTool(runner, manager));
        registry.register(new InteractEntityTool(runner, manager));
        registry.register(new BreakBlockTool(runner, manager));
    }

    private static final class SelectSlotTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private SelectSlotTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_SELECT_SLOT;
        }

        @Override
        public String description() {
            return "Selects an active hotbar slot (0 to 8) for a simulated player (args: name, slot)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            int slot = ToolArgs.requireHotbarSlot(args, "slot");

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                player.getInventory().selected = slot;
                ItemStack held = player.getMainHandItem();

                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("selectedSlot", slot);
                result.addProperty("item", BuiltInRegistries.ITEM.getKey(held.getItem()).toString());
                result.addProperty("count", held.getCount());
                return result;
            });
        }
    }

    private static final class DropItemTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private DropItemTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_DROP_ITEM;
        }

        @Override
        public String description() {
            return "Drops one item or the entire held stack from the main hand (args: name, optional all)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            boolean dropAll = ToolArgs.optionalBoolean(args, "all", false);

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                boolean dropped = player.drop(dropAll);
                ItemStack remaining = player.getMainHandItem();

                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("all", dropAll);
                result.addProperty("dropped", dropped);
                result.addProperty("item", BuiltInRegistries.ITEM.getKey(remaining.getItem()).toString());
                result.addProperty("count", remaining.getCount());
                return result;
            });
        }
    }

    private static final class AttackEntityTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private AttackEntityTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_ATTACK_ENTITY;
        }

        @Override
        public String description() {
            return "Attacks an entity by UUID in the player's dimension via Player.attack; fails with invalid_args if the entity is out of vanilla reach (args: name, uuid, optional ignoreReach)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            UUID targetUuid = ToolArgs.requireUuid(args, "uuid");
            boolean ignoreReach = ToolArgs.optionalBoolean(args, "ignoreReach", false);

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                Entity target = requireTargetEntity(player, targetUuid);
                if (!ignoreReach) {
                    SimulatedPlayerManager.requireEntityInReach(player, target);
                }

                player.attack(target);
                player.swing(InteractionHand.MAIN_HAND, true);

                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("targetUuid", target.getUUID().toString());
                result.addProperty("targetType", BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString());
                result.addProperty("targetAlive", target.isAlive());
                if (target instanceof LivingEntity living) {
                    result.addProperty("targetHealth", living.getHealth());
                    result.addProperty("targetMaxHealth", living.getMaxHealth());
                }
                return result;
            });
        }
    }

    private static final class InteractEntityTool implements SaddleTool {
        private final ServerThreadRunner runner;
        private final SimulatedPlayerManager manager;

        private InteractEntityTool(ServerThreadRunner runner, SimulatedPlayerManager manager) {
            this.runner = runner;
            this.manager = manager;
        }

        @Override
        public String name() {
            return StandardTools.PLAYER_INTERACT_ENTITY;
        }

        @Override
        public String description() {
            return "Right-clicks an entity by UUID via Player.interactOn; fails with invalid_args if the entity is out of vanilla reach (args: name, uuid, optional hand, ignoreReach)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            UUID targetUuid = ToolArgs.requireUuid(args, "uuid");
            String handName = ToolArgs.parseHandName(ToolArgs.optionalString(args, "hand"));
            boolean ignoreReach = ToolArgs.optionalBoolean(args, "ignoreReach", false);

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                Entity target = requireTargetEntity(player, targetUuid);
                if (!ignoreReach) {
                    SimulatedPlayerManager.requireEntityInReach(player, target);
                }
                InteractionHand hand = "off".equals(handName) ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;

                InteractionResult interaction = player.interactOn(target, hand);
                if (interaction.shouldSwing()) {
                    player.swing(hand, true);
                }

                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("targetUuid", target.getUUID().toString());
                result.addProperty("targetType", BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString());
                result.addProperty("hand", handName);
                result.addProperty("interactionResult", interaction.name());
                return result;
            });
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
            return "Breaks a block via ServerPlayerGameMode.destroyBlock; fails with invalid_args if the block is out of vanilla reach (args: name, x, y, z, optional ignoreReach)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = ToolArgs.requireString(args, "name");
            int x = ToolArgs.requireInt(args, "x");
            int y = ToolArgs.requireInt(args, "y");
            int z = ToolArgs.requireInt(args, "z");
            boolean ignoreReach = ToolArgs.optionalBoolean(args, "ignoreReach", false);

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                BlockPos pos = new BlockPos(x, y, z);
                if (!ignoreReach) {
                    SimulatedPlayerManager.requireBlockInReach(player, pos);
                }
                BlockState beforeState = player.serverLevel().getBlockState(pos);
                String previousBlock = BuiltInRegistries.BLOCK.getKey(beforeState.getBlock()).toString();

                boolean destroyed = player.gameMode.destroyBlock(pos);
                if (destroyed) {
                    player.swing(InteractionHand.MAIN_HAND, true);
                }

                BlockState afterState = player.serverLevel().getBlockState(pos);
                JsonObject result = new JsonObject();
                result.addProperty("name", player.getGameProfile().getName());
                result.addProperty("x", x);
                result.addProperty("y", y);
                result.addProperty("z", z);
                result.addProperty("destroyed", destroyed);
                result.addProperty("previousBlock", previousBlock);
                result.addProperty("block", BuiltInRegistries.BLOCK.getKey(afterState.getBlock()).toString());
                return result;
            });
        }
    }

    private static Entity requireTargetEntity(ServerPlayer player, UUID targetUuid) throws ToolException {
        if (player.getUUID().equals(targetUuid)) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "A simulated player cannot target itself");
        }
        Entity target = player.serverLevel().getEntity(targetUuid);
        if (target == null) {
            throw new ToolException(
                StandardTools.ERR_ENTITY_NOT_FOUND,
                "No entity with UUID '" + targetUuid + "' in player's dimension"
            );
        }
        return target;
    }
}
