package dev.saddle.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Thread-safe allowlist of Saddle tools. Tool names must be namespaced
 * (for example, "server.status" or "cobblemon.battle.start").
 */
public final class ToolRegistry {
    private static final Pattern NAME_PATTERN =
        Pattern.compile("^[a-z][a-z0-9_-]*(\\.[a-z][a-z0-9_-]*)+$");

    private final Map<String, SaddleTool> tools = new ConcurrentHashMap<>();

    public void register(SaddleTool tool) {
        Objects.requireNonNull(tool, "tool");
        String name = tool.name();
        if (name == null || !NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException(
                "Tool name must be lowercase and namespaced (e.g. 'server.status'): " + name
            );
        }
        if (tool.description() == null || tool.description().isBlank()) {
            throw new IllegalArgumentException("Tool description must not be blank: " + name);
        }
        SaddleTool existing = tools.putIfAbsent(name, tool);
        if (existing != null) {
            throw new IllegalArgumentException("Duplicate tool name: " + name);
        }
    }

    public ExtensionLoadReport loadExtensions(ClassLoader classLoader, ExtensionContext context) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(context, "context");
        List<String> loadedIds = new ArrayList<>();
        List<ExtensionLoadReport.Failure> failures = new ArrayList<>();

        ServiceLoader<SaddleExtension> loader = ServiceLoader.load(SaddleExtension.class, classLoader);
        Iterator<SaddleExtension> iterator = loader.iterator();
        while (true) {
            SaddleExtension extension;
            try {
                if (!iterator.hasNext()) {
                    break;
                }
                extension = iterator.next();
            } catch (ServiceConfigurationError error) {
                failures.add(new ExtensionLoadReport.Failure("<service-loader>", error));
                continue;
            }
            loadSingleExtension(extension, context, loadedIds, failures);
        }
        return new ExtensionLoadReport(loadedIds, failures);
    }

    public ExtensionLoadReport loadExtensions(Iterable<SaddleExtension> extensions, ExtensionContext context) {
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(context, "context");
        List<String> loadedIds = new ArrayList<>();
        List<ExtensionLoadReport.Failure> failures = new ArrayList<>();
        for (SaddleExtension extension : extensions) {
            loadSingleExtension(extension, context, loadedIds, failures);
        }
        return new ExtensionLoadReport(loadedIds, failures);
    }

    private static void loadSingleExtension(
        SaddleExtension extension,
        ExtensionContext context,
        List<String> loadedIds,
        List<ExtensionLoadReport.Failure> failures
    ) {
        String id = "<unknown>";
        try {
            id = Objects.requireNonNull(extension.id(), "extension.id()");
            extension.register(context);
            loadedIds.add(id);
        } catch (RuntimeException | LinkageError error) {
            failures.add(new ExtensionLoadReport.Failure(id, error));
        }
    }

    public Optional<SaddleTool> find(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(tools.get(name));
    }

    public List<SaddleTool> list() {
        List<SaddleTool> snapshot = new ArrayList<>(tools.values());
        snapshot.sort(Comparator.comparing(SaddleTool::name));
        return Collections.unmodifiableList(snapshot);
    }
}
