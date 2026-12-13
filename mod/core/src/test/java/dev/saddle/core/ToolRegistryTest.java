package dev.saddle.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.List;
import org.junit.jupiter.api.Test;

final class ToolRegistryTest {
    @Test
    void registersAndListsSortedTools() {
        ToolRegistry registry = new ToolRegistry();
        registry.register(stubTool("server.status"));
        registry.register(stubTool("alpha.ping"));

        List<String> names = registry.list().stream().map(SaddleTool::name).toList();
        assertEquals(List.of("alpha.ping", "server.status"), names);
    }

    @Test
    void rejectsNonNamespacedOrDuplicateToolNames() {
        ToolRegistry registry = new ToolRegistry();
        assertThrows(IllegalArgumentException.class, () -> registry.register(stubTool("ping")));
        assertThrows(IllegalArgumentException.class, () -> registry.register(stubTool("Server.Status")));

        registry.register(stubTool("server.status"));
        assertThrows(IllegalArgumentException.class, () -> registry.register(stubTool("server.status")));
    }

    @Test
    void loadsExtensionsThroughServiceLoader() {
        ToolRegistry registry = new ToolRegistry();
        List<String> loaded = registry.loadExtensions(ToolRegistryTest.class.getClassLoader());
        assertTrue(loaded.contains("test-extension"));
        assertTrue(registry.find("ext.echo").isPresent());
    }

    private static SaddleTool stubTool(String name) {
        return new SaddleTool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return "Stub tool " + name;
            }

            @Override
            public JsonElement execute(JsonObject args) {
                return new JsonPrimitive("ok");
            }
        };
    }
}
