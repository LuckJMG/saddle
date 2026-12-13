package dev.saddle.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * A single allowlisted action exposed to agents through the Saddle bridge.
 * Implementations must be safe to call on the bridge handler thread or marshal
 * work onto the Minecraft server thread before touching game state.
 */
public interface SaddleTool {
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
