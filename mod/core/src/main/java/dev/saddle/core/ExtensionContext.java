package dev.saddle.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Context passed to SaddleExtension implementations during startup.
 * Exposes the ToolRegistry and optional loader-specific services without coupling
 * saddle-core to Minecraft or any mod loader.
 */
public final class ExtensionContext {
    private final ToolRegistry registry;
    private final Map<Class<?>, Object> services;

    private ExtensionContext(ToolRegistry registry, Map<Class<?>, Object> services) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.services = Map.copyOf(services);
    }

    public static Builder builder(ToolRegistry registry) {
        return new Builder(registry);
    }

    public ToolRegistry registry() {
        return registry;
    }

    public <T> Optional<T> service(Class<T> type) {
        Objects.requireNonNull(type, "type");
        return Optional.ofNullable(type.cast(services.get(type)));
    }

    public <T> T requireService(Class<T> type) {
        return service(type).orElseThrow(
            () -> new IllegalStateException("Required Saddle extension service is not available: " + type.getName())
        );
    }

    public static final class Builder {
        private final ToolRegistry registry;
        private final Map<Class<?>, Object> services = new HashMap<>();

        private Builder(ToolRegistry registry) {
            this.registry = Objects.requireNonNull(registry, "registry");
        }

        public <T> Builder service(Class<T> type, T instance) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(instance, "instance");
            services.put(type, instance);
            return this;
        }

        public ExtensionContext build() {
            return new ExtensionContext(registry, services);
        }
    }
}
