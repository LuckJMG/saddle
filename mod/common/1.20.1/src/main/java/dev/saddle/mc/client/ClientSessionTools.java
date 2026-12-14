package dev.saddle.mc.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;

/**
 * Client session, lifecycle, screenshot, and resource reload tool handlers.
 */
final class ClientSessionTools {
    private static final int DEFAULT_MC_PORT = 25565;
    private static final int DEFAULT_RELOAD_TIMEOUT_MS = 15_000;
    private static final int MIN_RELOAD_TIMEOUT_MS = 1_000;
    private static final int MAX_RELOAD_TIMEOUT_MS = 30_000;
    // The bridge closes with httpServer.stop(0) during shutdown, so the reply must leave first.
    private static final long QUIT_DELAY_MS = 500;
    private static final DateTimeFormatter FILE_STAMP =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    private ClientSessionTools() {}

    static JsonElement status(ClientThreadRunner runner) throws ToolException {
        return runner.run(client -> {
            JsonObject result = new JsonObject();
            result.addProperty("minecraftVersion", SharedConstants.getCurrentVersion().getName());
            result.addProperty("fps", client.getFps());
            result.addProperty("paused", client.isPaused());
            result.addProperty("inWorld", client.level != null && client.player != null);

            result.addProperty("screen", client.screen != null ? client.screen.getClass().getSimpleName() : null);

            String mode;
            if (client.level == null) {
                mode = "menu";
            } else if (client.isLocalServer()) {
                mode = "integrated";
            } else {
                mode = "multiplayer";
            }
            result.addProperty("mode", mode);

            ServerData currentServer = client.getCurrentServer();
            if (currentServer != null) {
                result.addProperty("serverAddress", currentServer.ip);
            }

            LocalPlayer player = client.player;
            if (player != null && client.level != null) {
                JsonObject playerJson = new JsonObject();
                playerJson.addProperty("name", player.getGameProfile().getName());
                playerJson.addProperty("dimension", client.level.dimension().location().toString());
                playerJson.addProperty("x", player.getX());
                playerJson.addProperty("y", player.getY());
                playerJson.addProperty("z", player.getZ());
                playerJson.addProperty("yaw", player.getYRot());
                playerJson.addProperty("pitch", player.getXRot());
                playerJson.addProperty("health", player.getHealth());
                result.add("player", playerJson);
            }
            return result;
        });
    }

    static JsonElement connect(ClientThreadRunner runner, JsonObject args) throws ToolException {
        String host = ToolArgs.parseLoopbackHost(args, "host", "127.0.0.1");
        int port = ToolArgs.parsePort(args, "port", DEFAULT_MC_PORT);

        return runner.run(client -> {
            if (client.level != null) {
                client.level.disconnect();
                client.clearLevel(new TitleScreen());
            }
            String addressString = host + ":" + port;
            ServerAddress address = new ServerAddress(host, port);
            ServerData data = new ServerData("Saddle", addressString, false);
            Screen parent = client.screen != null ? client.screen : new TitleScreen();
            ConnectScreen.startConnecting(parent, client, address, data, false);

            JsonObject result = new JsonObject();
            result.addProperty("connecting", true);
            result.addProperty("host", host);
            result.addProperty("port", port);
            return result;
        });
    }

    static JsonElement disconnect(ClientThreadRunner runner) throws ToolException {
        return runner.run(client -> {
            boolean wasConnected = client.level != null || client.getConnection() != null;
            if (wasConnected) {
                if (client.level != null) {
                    client.level.disconnect();
                }
                client.clearLevel(new TitleScreen());
            }
            JsonObject result = new JsonObject();
            result.addProperty("disconnected", wasConnected);
            return result;
        });
    }

    static JsonElement quit() {
        Minecraft client = Minecraft.getInstance();
        CompletableFuture.delayedExecutor(QUIT_DELAY_MS, TimeUnit.MILLISECONDS)
            .execute(() -> client.execute(client::stop));
        JsonObject result = new JsonObject();
        result.addProperty("stopping", true);
        return result;
    }

    static JsonElement screenshot(ClientThreadRunner runner) throws ToolException {
        return runner.run(client -> {
            Path screenshotsDir = client.gameDirectory.toPath()
                .toAbsolutePath()
                .normalize()
                .resolve(".saddle")
                .resolve("screenshots");
            try {
                Files.createDirectories(screenshotsDir);
            } catch (IOException e) {
                throw new ToolException("screenshot_failed", "Failed to create screenshots directory: " + e.getMessage());
            }

            String fileName = "client-" + FILE_STAMP.format(Instant.now()) + ".png";
            Path outputPath = screenshotsDir.resolve(fileName).normalize();

            int width;
            int height;
            try (NativeImage image = Screenshot.takeScreenshot(client.getMainRenderTarget())) {
                width = image.getWidth();
                height = image.getHeight();
                image.writeToFile(outputPath);
            } catch (IOException e) {
                throw new ToolException("screenshot_failed", "Failed to write screenshot PNG: " + e.getMessage());
            }

            JsonObject result = new JsonObject();
            result.addProperty("path", outputPath.toString());
            result.addProperty("width", width);
            result.addProperty("height", height);
            return result;
        });
    }

    static JsonElement reloadResources(ClientThreadRunner runner, JsonObject args) throws ToolException {
        int timeoutMs = ToolArgs.parseBoundedInt(
            args,
            "timeoutMs",
            DEFAULT_RELOAD_TIMEOUT_MS,
            MIN_RELOAD_TIMEOUT_MS,
            MAX_RELOAD_TIMEOUT_MS
        );
        long startNanos = System.nanoTime();
        CompletableFuture<Void> reloadFuture = runner.run(Minecraft::reloadResourcePacks);

        try {
            reloadFuture.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new ToolException(
                StandardTools.ERR_WAIT_TIMEOUT,
                "Resource reload did not finish within " + timeoutMs + "ms"
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolException("interrupted", "Resource reload wait interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw new ToolException(
                "reload_failed",
                "Resource reload failed: " + (cause != null ? cause.getMessage() : e.getMessage())
            );
        }

        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        JsonObject result = new JsonObject();
        result.addProperty("reloaded", true);
        result.addProperty("elapsedMs", elapsedMs);
        return result;
    }
}
