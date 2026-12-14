package dev.saddle.mc.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Client keybind, key input, and camera look tool handlers.
 */
final class ClientInputTools {
    private static final int MIN_HOLD_TICKS = 1;
    private static final int MAX_HOLD_TICKS = 200;

    private ClientInputTools() {}

    static JsonElement keybinds(ClientThreadRunner runner, JsonObject args) throws ToolException {
        String filter = ToolArgs.optionalString(args, "filter");
        String normalizedFilter = filter != null ? filter.toLowerCase(Locale.ROOT) : null;

        return runner.run(client -> {
            JsonArray list = new JsonArray();
            for (KeyMapping mapping : client.options.keyMappings) {
                if (normalizedFilter != null
                    && !mapping.getName().toLowerCase(Locale.ROOT).contains(normalizedFilter)
                    && !mapping.getCategory().toLowerCase(Locale.ROOT).contains(normalizedFilter)) {
                    continue;
                }
                JsonObject item = new JsonObject();
                item.addProperty("name", mapping.getName());
                item.addProperty("category", mapping.getCategory());
                item.addProperty("key", mapping.saveString());
                item.addProperty("isDown", mapping.isDown());
                list.add(item);
            }
            JsonObject result = new JsonObject();
            result.addProperty("count", list.size());
            result.add("keybinds", list);
            return result;
        });
    }

    static JsonElement key(ClientThreadRunner runner, ClientTools.KeyHoldTracker tracker, JsonObject args)
        throws ToolException {
        String keyName = ToolArgs.requireString(args, "name");
        String action = ToolArgs.parseKeyAction(ToolArgs.optionalString(args, "action"));
        Integer holdTicks = ToolArgs.parseOptionalBoundedInt(args, "holdTicks", MIN_HOLD_TICKS, MAX_HOLD_TICKS);
        if ("hold".equals(action) && holdTicks == null) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Action 'hold' requires 'holdTicks' (1 to 200)");
        }
        if (!"hold".equals(action) && holdTicks != null) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "'holdTicks' is only valid when action is 'hold'");
        }

        return runner.run(client -> {
            KeyMapping mapping = findKeyMapping(client.options.keyMappings, keyName);
            InputConstants.Key key = InputConstants.getKey(mapping.saveString());

            switch (action) {
                case "click" -> {
                    tracker.clear(key);
                    KeyMapping.click(key);
                }
                case "press" -> {
                    tracker.clear(key);
                    KeyMapping.set(key, true);
                }
                case "release" -> {
                    tracker.clear(key);
                    KeyMapping.set(key, false);
                }
                case "hold" -> {
                    KeyMapping.set(key, true);
                    tracker.scheduleRelease(key, holdTicks);
                }
                default -> throw new IllegalStateException("Unexpected key action: " + action);
            }

            JsonObject result = new JsonObject();
            result.addProperty("name", mapping.getName());
            result.addProperty("action", action);
            result.addProperty("isDown", mapping.isDown());
            if (holdTicks != null) {
                result.addProperty("holdTicks", holdTicks);
            }
            return result;
        });
    }

    static JsonElement look(ClientThreadRunner runner, JsonObject args) throws ToolException {
        JsonObject lookAt = ToolArgs.optionalObject(args, "lookAt");
        Double lookX = lookAt != null ? ToolArgs.requireDouble(lookAt, "x") : null;
        Double lookY = lookAt != null ? ToolArgs.requireDouble(lookAt, "y") : null;
        Double lookZ = lookAt != null ? ToolArgs.requireDouble(lookAt, "z") : null;
        Double yaw = ToolArgs.optionalDouble(args, "yaw");
        Double pitch = ToolArgs.optionalDouble(args, "pitch");
        Double deltaYaw = ToolArgs.optionalDouble(args, "deltaYaw");
        Double deltaPitch = ToolArgs.optionalDouble(args, "deltaPitch");

        boolean hasAbsolute = yaw != null || pitch != null;
        boolean hasRelative = deltaYaw != null || deltaPitch != null;
        if (lookAt == null && !hasAbsolute && !hasRelative) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Provide 'lookAt', 'yaw'/'pitch', or 'deltaYaw'/'deltaPitch'"
            );
        }
        if (lookAt != null && (hasAbsolute || hasRelative)) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Cannot combine 'lookAt' with 'yaw'/'pitch' or 'deltaYaw'/'deltaPitch'"
            );
        }
        if (hasAbsolute && hasRelative) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Cannot combine absolute 'yaw'/'pitch' with relative 'deltaYaw'/'deltaPitch'"
            );
        }

        return runner.run(client -> {
            LocalPlayer player = client.player;
            if (player == null || client.level == null) {
                throw new ToolException(
                    StandardTools.ERR_NOT_IN_WORLD,
                    "Client is not currently in a world"
                );
            }

            float targetYaw;
            float targetPitch;
            if (lookAt != null) {
                Vec3 eye = player.getEyePosition();
                ToolArgs.LookRotation rot = ToolArgs.computeLookAt(eye.x, eye.y, eye.z, lookX, lookY, lookZ);
                targetYaw = rot.yaw();
                targetPitch = ToolArgs.clampPitch(rot.pitch());
            } else if (hasAbsolute) {
                targetYaw = yaw != null ? yaw.floatValue() : player.getYRot();
                targetPitch = ToolArgs.clampPitch(pitch != null ? pitch.floatValue() : player.getXRot());
            } else {
                targetYaw = player.getYRot() + (deltaYaw != null ? deltaYaw.floatValue() : 0.0f);
                targetPitch = ToolArgs.clampPitch(
                    player.getXRot() + (deltaPitch != null ? deltaPitch.floatValue() : 0.0f)
                );
            }

            player.setYRot(targetYaw);
            player.setXRot(targetPitch);
            player.yRotO = targetYaw;
            player.xRotO = targetPitch;
            player.setYHeadRot(targetYaw);
            client.gameRenderer.pick(1.0F);

            JsonObject result = new JsonObject();
            result.addProperty("yaw", player.getYRot());
            result.addProperty("pitch", player.getXRot());
            result.add("lookingAt", hitResultToJson(client));
            return result;
        });
    }

    private static JsonObject hitResultToJson(Minecraft client) {
        JsonObject target = new JsonObject();
        HitResult hit = client.hitResult;
        if (hit == null || hit.getType() == HitResult.Type.MISS) {
            target.addProperty("type", "miss");
            return target;
        }
        if (hit instanceof BlockHitResult blockHit && client.level != null) {
            BlockPos pos = blockHit.getBlockPos();
            BlockState state = client.level.getBlockState(pos);
            target.addProperty("type", "block");
            target.addProperty("x", pos.getX());
            target.addProperty("y", pos.getY());
            target.addProperty("z", pos.getZ());
            target.addProperty("face", blockHit.getDirection().getName());
            target.addProperty("block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
            return target;
        }
        if (hit instanceof EntityHitResult entityHit) {
            Entity entity = entityHit.getEntity();
            target.addProperty("type", "entity");
            target.addProperty("uuid", entity.getUUID().toString());
            target.addProperty("entityType", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
            target.addProperty("name", entity.getName().getString());
            return target;
        }
        target.addProperty("type", "miss");
        return target;
    }

    private static KeyMapping findKeyMapping(KeyMapping[] mappings, String name) throws ToolException {
        for (KeyMapping mapping : mappings) {
            if (mapping.getName().equals(name)) {
                return mapping;
            }
        }
        throw new ToolException(StandardTools.ERR_KEYBIND_NOT_FOUND, "Unknown keybind: " + name);
    }
}
