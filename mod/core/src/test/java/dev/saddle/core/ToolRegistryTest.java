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
    void loadsExtensionsThroughServiceLoaderWithContextServices() throws ToolException {
        ToolRegistry registry = new ToolRegistry();
        ExtensionContext context = ExtensionContext.builder(registry)
            .service(String.class, "injected-tag")
            .build();

        ExtensionLoadReport report = registry.loadExtensions(ToolRegistryTest.class.getClassLoader(), context);
        assertTrue(report.loadedIds().contains("test-extension"));
        assertTrue(report.failures().isEmpty());

        SaddleTool tool = registry.find("ext.echo").orElseThrow();
        JsonObject out = tool.execute(new JsonObject()).getAsJsonObject();
        assertEquals("injected-tag", out.get("tag").getAsString());
        assertThrows(IllegalStateException.class, () -> context.requireService(Integer.class));
    }

    @Test
    void isolatesFailingExtensionSoHealthyExtensionsStillLoad() {
        ToolRegistry registry = new ToolRegistry();
        ExtensionContext context = ExtensionContext.builder(registry).build();

        SaddleExtension broken = new SaddleExtension() {
            @Override
            public String id() {
                return "broken-ext";
            }

            @Override
            public void register(ExtensionContext ctx) {
                throw new IllegalStateException("boom");
            }
        };

        SaddleExtension healthy = new SaddleExtension() {
            @Override
            public String id() {
                return "healthy-ext";
            }

            @Override
            public void register(ExtensionContext ctx) {
                ctx.registry().register(stubTool("healthy.ping"));
            }
        };

        ExtensionLoadReport report = registry.loadExtensions(List.of(broken, healthy), context);
        assertEquals(List.of("healthy-ext"), report.loadedIds());
        assertEquals(1, report.failures().size());
        assertEquals("broken-ext", report.failures().get(0).extensionId());
        assertTrue(registry.find("healthy.ping").isPresent());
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
