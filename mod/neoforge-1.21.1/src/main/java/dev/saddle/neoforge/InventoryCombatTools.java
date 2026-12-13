package dev.saddle.neoforge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.saddle.core.SaddleTool;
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
    static final int HOTBAR_MIN = 0;
    static final int HOTBAR_MAX = 8;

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

    /**
     * Pure-Java validators with no Minecraft class dependencies for fast JUnit 5 testing.
     */
    static final class Helpers {
        private Helpers() {}

        static int requireHotbarSlot(JsonObject args, String key) throws ToolException {
            int slot = WorldActionTools.Helpers.requireInt(args, key);
            if (slot < HOTBAR_MIN || slot > HOTBAR_MAX) {
                throw new ToolException(
                    "invalid_args",
                    "Argument '" + key + "' must be between " + HOTBAR_MIN + " and " + HOTBAR_MAX
                );
            }
            return slot;
        }

        static UUID requireUuid(JsonObject args, String key) throws ToolException {
            String raw = PlayerTools.requireString(args, key);
            try {
                return UUID.fromString(raw);
            } catch (IllegalArgumentException e) {
                throw new ToolException("invalid_args", "Argument '" + key + "' must be a valid UUID");
            }
        }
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
            return "player.select_slot";
        }

        @Override
        public String description() {
            return "Selects an active hotbar slot (0 to 8) for a simulated player (args: name, slot)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            int slot = Helpers.requireHotbarSlot(args, "slot");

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
            return "player.drop_item";
        }

        @Override
        public String description() {
            return "Drops one item or the entire held stack from the main hand (args: name, optional all)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            boolean dropAll = WorldActionTools.Helpers.optionalBoolean(args, "all", false);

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
            return "player.attack_entity";
        }

        @Override
        public String description() {
            return "Attacks an entity by UUID in the player's dimension via Player.attack (args: name, uuid)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            UUID targetUuid = Helpers.requireUuid(args, "uuid");

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                Entity target = requireTargetEntity(player, targetUuid);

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
            return "player.interact_entity";
        }

        @Override
        public String description() {
            return "Right-clicks an entity by UUID via Player.interactOn (args: name, uuid, optional hand)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            UUID targetUuid = Helpers.requireUuid(args, "uuid");
            String handName = WorldActionTools.Helpers.parseHandName(PlayerTools.optionalString(args, "hand"));

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                Entity target = requireTargetEntity(player, targetUuid);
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
            return "player.break_block";
        }

        @Override
        public String description() {
            return "Breaks a block via ServerPlayerGameMode.destroyBlock (args: name, x, y, z)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String name = PlayerTools.requireString(args, "name");
            int x = WorldActionTools.Helpers.requireInt(args, "x");
            int y = WorldActionTools.Helpers.requireInt(args, "y");
            int z = WorldActionTools.Helpers.requireInt(args, "z");

            return runner.run(server -> {
                ServerPlayer player = manager.requirePlayer(name);
                BlockPos pos = new BlockPos(x, y, z);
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
            throw new ToolException("invalid_args", "A simulated player cannot target itself");
        }
        Entity target = player.serverLevel().getEntity(targetUuid);
        if (target == null) {
            throw new ToolException(
                "entity_not_found",
                "No entity with UUID '" + targetUuid + "' in player's dimension"
            );
        }
        return target;
    }
}
