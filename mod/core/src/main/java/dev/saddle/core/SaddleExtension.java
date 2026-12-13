package dev.saddle.core;

/**
 * Entry point for third-party mods and modpack addons to register tools with Saddle.
 * Register implementations through META-INF/services/dev.saddle.core.SaddleExtension.
 */
public interface SaddleExtension {
    String id();

    void register(ExtensionContext context);
}
