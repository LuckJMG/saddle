package dev.saddle.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Objects;

/**
 * A single allowlisted action exposed to agents through the Saddle bridge.
 * Implementations must be safe to call on the bridge handler thread or marshal
 * work onto the Minecraft server thread before touching game state.
 */
public interface SaddleTool {
    @FunctionalInterface
    interface Handler {
        JsonElement execute(JsonObject args) throws ToolException;
    }

    static SaddleTool of(String name, String description, Handler handler) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(handler, "handler");
        return new SaddleTool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return description;
            }

            @Override
            public JsonElement execute(JsonObject args) throws ToolException {
                return handler.execute(args);
            }
        };
    }

    String name();

    String description();

    default JsonObject inputSchema() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", new JsonObject());
        return schema;
    }

    JsonElement execute(JsonObject args) throws ToolException;
}
