package dev.saddle.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.saddle.core.MessageBuffer;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Serializes simulated player summaries, full state, messages, effects, and items to JSON.
 */
final class SimulatedPlayerSerializer {
    private SimulatedPlayerSerializer() {}

    static JsonObject summaryJson(ServerPlayer player) {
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

    static JsonObject listJson(List<ServerPlayer> players) {
        JsonArray playersArray = new JsonArray();
        for (ServerPlayer player : players) {
            playersArray.add(summaryJson(player));
        }
        JsonObject result = new JsonObject();
        result.addProperty("count", playersArray.size());
        result.add("players", playersArray);
        return result;
    }

    static JsonObject stateJson(ServerPlayer player) {
        JsonObject result = summaryJson(player);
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
                JsonObject slotJson = itemJson(stack);
                slotJson.addProperty("slot", slot);
                inventoryJson.add(slotJson);
            }
        }
        result.add("inventory", inventoryJson);
        result.add("heldItem", itemJson(player.getMainHandItem()));
        result.add("offhandItem", itemJson(player.getOffhandItem()));
        result.addProperty("experienceLevel", player.experienceLevel);
        result.addProperty("experienceProgress", player.experienceProgress);
        result.addProperty("totalExperience", player.totalExperience);

        result.add("effects", effectsJson(player));

        JsonObject lookingAt = new JsonObject();
        HitResult hit = player.pick(player.blockInteractionRange(), 1.0F, false);
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = blockHit.getBlockPos();
            lookingAt.addProperty("type", "block");
            lookingAt.addProperty("x", pos.getX());
            lookingAt.addProperty("y", pos.getY());
            lookingAt.addProperty("z", pos.getZ());
            lookingAt.addProperty("face", blockHit.getDirection().getName());
            lookingAt.addProperty("block", BuiltInRegistries.BLOCK.getKey(player.level().getBlockState(pos).getBlock()).toString());
        } else {
            lookingAt.addProperty("type", "miss");
        }
        result.add("lookingAt", lookingAt);
        return result;
    }

    static JsonObject messagesJson(String name, MessageBuffer.ReadResult read) {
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
        result.addProperty("name", name);
        result.addProperty("lastSeq", read.lastSeq());
        result.add("messages", array);
        return result;
    }

    static JsonArray effectsJson(LivingEntity entity) {
        JsonArray effectsJson = new JsonArray();
        for (MobEffectInstance effect : entity.getActiveEffects()) {
            JsonObject effectJson = new JsonObject();
            effectJson.addProperty("effect", BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value()).toString());
            effectJson.addProperty("amplifier", effect.getAmplifier());
            effectJson.addProperty("durationTicks", effect.getDuration());
            effectsJson.add(effectJson);
        }
        return effectsJson;
    }

    static JsonObject itemJson(ItemStack stack) {
        JsonObject json = new JsonObject();
        json.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        json.addProperty("count", stack.getCount());
        return json;
    }
}
