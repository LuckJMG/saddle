package dev.saddle.neoforge.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolArgs;
import dev.saddle.core.ToolException;
import dev.saddle.core.ToolRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import net.minecraft.SharedConstants;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;

/**
 * Registers core client-side Saddle tools (status, connect, disconnect, screenshot).
 */
final class ClientTools {
    private static final int DEFAULT_MC_PORT = 25565;
    private static final DateTimeFormatter FILE_STAMP =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    private ClientTools() {}

    static void registerAll(ToolRegistry registry, ClientThreadRunner runner) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");

        registry.register(new StatusTool(runner));
        registry.register(new ConnectTool(runner));
        registry.register(new DisconnectTool(runner));
        registry.register(new ScreenshotTool(runner));
    }

    private static final class StatusTool implements SaddleTool {
        private final ClientThreadRunner runner;

        private StatusTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_STATUS;
        }

        @Override
        public String description() {
            return "Returns Minecraft client state, open screen, FPS, server info, and local player position";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            return runner.run(client -> {
                JsonObject result = new JsonObject();
                result.addProperty("minecraftVersion", SharedConstants.getCurrentVersion().getName());
                result.addProperty("fps", client.getFps());
                result.addProperty("paused", client.isPaused());
                result.addProperty("inWorld", client.level != null && client.player != null);

                Screen screen = client.screen;
                if (screen != null) {
                    result.addProperty("screen", screen.getClass().getSimpleName());
                } else {
                    result.add("screen", null);
                }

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
    }

    private static final class ConnectTool implements SaddleTool {
        private final ClientThreadRunner runner;

        private ConnectTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_CONNECT;
        }

        @Override
        public String description() {
            return "Connects the real Minecraft client to a local loopback server (args: optional host, port)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String host = ToolArgs.parseLoopbackHost(args, "host", "127.0.0.1");
            int port = ToolArgs.parsePort(args, "port", DEFAULT_MC_PORT);

            return runner.run(client -> {
                if (client.level != null) {
                    client.disconnect(new TitleScreen());
                }
                String addressString = host + ":" + port;
                ServerAddress address = new ServerAddress(host, port);
                ServerData data = new ServerData("Saddle", addressString, ServerData.Type.OTHER);
                Screen parent = client.screen != null ? client.screen : new TitleScreen();
                ConnectScreen.startConnecting(parent, client, address, data, false, null);

                JsonObject result = new JsonObject();
                result.addProperty("connecting", true);
                result.addProperty("host", host);
                result.addProperty("port", port);
                return result;
            });
        }
    }

    private static final class DisconnectTool implements SaddleTool {
        private final ClientThreadRunner runner;

        private DisconnectTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_DISCONNECT;
        }

        @Override
        public String description() {
            return "Disconnects the client from the current world or server and returns to TitleScreen";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            return runner.run(client -> {
                boolean wasConnected = client.level != null || client.getConnection() != null;
                if (wasConnected) {
                    client.disconnect(new TitleScreen());
                }
                JsonObject result = new JsonObject();
                result.addProperty("disconnected", wasConnected);
                return result;
            });
        }
    }

    private static final class ScreenshotTool implements SaddleTool {
        private final ClientThreadRunner runner;

        private ScreenshotTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_SCREENSHOT;
        }

        @Override
        public String description() {
            return "Captures a PNG screenshot from the client framebuffer into .saddle/screenshots/ and returns its path";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            return runner.run(client -> {
                Path screenshotsDir = client.gameDirectory.toPath().resolve(".saddle").resolve("screenshots");
                try {
                    Files.createDirectories(screenshotsDir);
                } catch (IOException e) {
                    throw new ToolException("screenshot_failed", "Failed to create screenshots directory: " + e.getMessage());
                }

                String fileName = "client-" + FILE_STAMP.format(Instant.now()) + ".png";
                Path outputPath = screenshotsDir.resolve(fileName);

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
                result.addProperty("path", outputPath.toAbsolutePath().toString());
                result.addProperty("width", width);
                result.addProperty("height", height);
                return result;
            });
        }
    }
}
