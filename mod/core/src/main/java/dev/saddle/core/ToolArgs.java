package dev.saddle.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Shared pure-Java argument parsers, validators, and math helpers for Saddle tools and extensions.
 */
public final class ToolArgs {
    public static final int HOTBAR_MIN = 0;
    public static final int HOTBAR_MAX = 8;
    public static final int OUTSIDE_CONTAINER_SLOT = -999;

    private static final Pattern VALID_PLAYER_NAME = Pattern.compile("^[A-Za-z0-9_]{1,16}$");

    public record LookRotation(float yaw, float pitch) {}

    private ToolArgs() {}

    public static String validatePlayerName(String name) throws ToolException {
        if (name == null || !VALID_PLAYER_NAME.matcher(name).matches()) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Player 'name' must be 1 to 16 characters using letters, digits, or underscores"
            );
        }
        return name;
    }

    public static String requireString(JsonObject args, String key) throws ToolException {
        String value = optionalString(args, key);
        if (value == null || value.isBlank()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Missing required string argument '" + key + "'");
        }
        return value;
    }

    public static String optionalString(JsonObject args, String key) throws ToolException {
        JsonElement element = getPresentElement(args, key);
        if (element == null) {
            return null;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument '" + key + "' must be a string");
        }
        return element.getAsString();
    }

    public static double requireDouble(JsonObject args, String key) throws ToolException {
        Double value = optionalDouble(args, key);
        if (value == null) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Missing required number argument '" + key + "'");
        }
        return value;
    }

    public static Double optionalDouble(JsonObject args, String key) throws ToolException {
        JsonElement element = getPresentElement(args, key);
        if (element == null) {
            return null;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument '" + key + "' must be a number");
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument '" + key + "' must be a finite number");
        }
        return value;
    }

    public static int requireInt(JsonObject args, String key) throws ToolException {
        Integer value = optionalInt(args, key);
        if (value == null) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Missing required integer argument '" + key + "'");
        }
        return value;
    }

    public static Integer optionalInt(JsonObject args, String key) throws ToolException {
        JsonElement element = getPresentElement(args, key);
        if (element == null) {
            return null;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument '" + key + "' must be an integer");
        }
        double raw = element.getAsDouble();
        if (!Double.isFinite(raw) || raw != Math.rint(raw) || raw < Integer.MIN_VALUE || raw > Integer.MAX_VALUE) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument '" + key + "' must be an integer");
        }
        return (int) raw;
    }

    public static int parseBoundedInt(JsonObject args, String key, int defaultValue, int min, int max)
        throws ToolException {
        Integer parsed = optionalInt(args, key);
        int value = parsed != null ? parsed : defaultValue;
        if (value < min || value > max) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument '" + key + "' must be between " + min + " and " + max
            );
        }
        return value;
    }

    public static Integer parseOptionalBoundedInt(JsonObject args, String key, int min, int max)
        throws ToolException {
        Integer value = optionalInt(args, key);
        if (value == null) {
            return null;
        }
        if (value < min || value > max) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument '" + key + "' must be between " + min + " and " + max
            );
        }
        return value;
    }

    public static Boolean optionalNullableBoolean(JsonObject args, String key) throws ToolException {
        JsonElement element = getPresentElement(args, key);
        if (element == null) {
            return null;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument '" + key + "' must be a boolean");
        }
        return element.getAsBoolean();
    }

    public static boolean optionalBoolean(JsonObject args, String key, boolean defaultValue) throws ToolException {
        Boolean parsed = optionalNullableBoolean(args, key);
        return parsed != null ? parsed : defaultValue;
    }

    public static JsonObject optionalObject(JsonObject args, String key) throws ToolException {
        JsonElement element = getPresentElement(args, key);
        if (element == null) {
            return null;
        }
        if (!element.isJsonObject()) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument '" + key + "' must be a JSON object");
        }
        return element.getAsJsonObject();
    }

    private static JsonElement getPresentElement(JsonObject args, String key) {
        if (args == null || !args.has(key)) {
            return null;
        }
        JsonElement element = args.get(key);
        return element == null || element.isJsonNull() ? null : element;
    }

    public static int requireHotbarSlot(JsonObject args, String key) throws ToolException {
        int slot = requireInt(args, key);
        if (slot < HOTBAR_MIN || slot > HOTBAR_MAX) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument '" + key + "' must be between " + HOTBAR_MIN + " and " + HOTBAR_MAX
            );
        }
        return slot;
    }

    public static UUID requireUuid(JsonObject args, String key) throws ToolException {
        String raw = requireString(args, key);
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument '" + key + "' must be a valid UUID");
        }
    }

    public static String parseHandName(String raw) throws ToolException {
        if (raw == null) {
            return "main";
        }
        String normalized = raw.toLowerCase(Locale.ROOT);
        if ("main".equals(normalized) || "off".equals(normalized)) {
            return normalized;
        }
        throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Argument 'hand' must be 'main' or 'off'");
    }

    public static String parseFaceName(String raw) throws ToolException {
        if (raw == null) {
            return "up";
        }
        String normalized = raw.toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "down", "up", "north", "south", "west", "east" -> normalized;
            default -> throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument 'face' must be one of down, up, north, south, west, east"
            );
        };
    }

    public static String parseClickTypeName(String raw) throws ToolException {
        if (raw == null) {
            return "pickup";
        }
        String normalized = raw.toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "pickup", "quick_move", "swap", "throw", "pickup_all" -> normalized;
            default -> throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument 'clickType' must be one of pickup, quick_move, swap, throw, pickup_all"
            );
        };
    }

    public static void validateContainerSlotAndButton(int slot, int button, String clickType, int slotCount)
        throws ToolException {
        boolean outsideAllowed = "pickup".equals(clickType) || "throw".equals(clickType);
        boolean validSlot = (slot >= 0 && slot < slotCount) || (outsideAllowed && slot == OUTSIDE_CONTAINER_SLOT);
        if (!validSlot) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Slot " + slot + " is out of range for container with " + slotCount + " slots"
            );
        }
        if ("swap".equals(clickType)) {
            boolean validSwapButton = (button >= 0 && button <= 8) || button == 40;
            if (!validSwapButton) {
                throw new ToolException(
                    StandardTools.ERR_INVALID_ARGS,
                    "For clickType 'swap', button must be 0 to 8 (hotbar) or 40 (offhand)"
                );
            }
        } else if (button < 0 || button > 2) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument 'button' must be 0, 1, or 2 for clickType '" + clickType + "'"
            );
        }
    }

    public static String parseLoopbackHost(JsonObject args, String key, String defaultHost) throws ToolException {
        String raw = optionalString(args, key);
        String host = raw != null ? raw.trim().toLowerCase(Locale.ROOT) : defaultHost;
        if ("127.0.0.1".equals(host) || "localhost".equals(host) || "::1".equals(host)) {
            return host;
        }
        throw new ToolException(
            StandardTools.ERR_INVALID_ARGS,
            "Argument '" + key + "' must be a loopback host (127.0.0.1, localhost, or ::1)"
        );
    }

    public static int parsePort(JsonObject args, String key, int defaultPort) throws ToolException {
        return parseBoundedInt(args, key, defaultPort, 1, 65535);
    }

    public static String parseKeyAction(String raw) throws ToolException {
        if (raw == null) {
            return "click";
        }
        String normalized = raw.toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "click", "press", "release", "hold" -> normalized;
            default -> throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument 'action' must be one of click, press, release, hold"
            );
        };
    }

    public static String parseScreenAction(String raw) throws ToolException {
        if (raw == null || raw.isBlank()) {
            throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Missing required 'action' argument (click, type, or close)"
            );
        }
        String normalized = raw.toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "click", "type", "close" -> normalized;
            default -> throw new ToolException(
                StandardTools.ERR_INVALID_ARGS,
                "Argument 'action' must be one of click, type, close"
            );
        };
    }

    public static float clampPitch(float pitch) {
        return Math.max(-90.0f, Math.min(90.0f, pitch));
    }

    public static LookRotation computeLookAt(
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
        return new LookRotation(yaw, pitch);
    }
}
