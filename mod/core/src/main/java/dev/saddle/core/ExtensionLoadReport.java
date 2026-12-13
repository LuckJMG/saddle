package dev.saddle.core;

import java.util.List;

/**
 * Result of loading SaddleExtension implementations, separating succeeded extensions
 * from isolated failures so one broken extension does not block the bridge.
 */
public record ExtensionLoadReport(List<String> loadedIds, List<Failure> failures) {
    public ExtensionLoadReport {
        loadedIds = List.copyOf(loadedIds);
        failures = List.copyOf(failures);
    }

    public record Failure(String extensionId, Throwable error) {}
}
