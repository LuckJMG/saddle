package dev.saddle.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public final class TestSaddleExtension implements SaddleExtension {
    @Override
    public String id() {
        return "test-extension";
    }

    @Override
    public void register(ExtensionContext context) {
        String tag = context.service(String.class).orElse("default");
        context.registry().register(new SaddleTool() {
            @Override
            public String name() {
                return "ext.echo";
            }

            @Override
            public String description() {
                return "Echoes input arguments for tests";
            }

            @Override
            public JsonElement execute(JsonObject args) {
                JsonObject copy = args != null ? args.deepCopy() : new JsonObject();
                copy.addProperty("tag", tag);
                return copy;
            }
        });
    }
}
