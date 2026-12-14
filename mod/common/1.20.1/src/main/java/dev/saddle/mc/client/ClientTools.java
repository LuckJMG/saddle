package dev.saddle.mc.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.saddle.core.LogCapture;
import dev.saddle.core.LogsTool;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.SharedConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Registers client-side Saddle tools (status, connect, disconnect, screenshot,
 * keybinds, key input, camera look, client-only screen inspection/interaction,
 * resource reload, quit, and captured logs).
 */
final class ClientTools {
    private static final int DEFAULT_MC_PORT = 25565;
    private static final int MIN_HOLD_TICKS = 1;
    private static final int MAX_HOLD_TICKS = 200;
    // The bridge closes with httpServer.stop(0) during shutdown, so the reply must leave first.
    private static final long QUIT_DELAY_MS = 500;
    private static final DateTimeFormatter FILE_STAMP =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    private ClientTools() {}

    static void registerAll(ToolRegistry registry, ClientThreadRunner runner, KeyHoldTracker keyHoldTracker) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(keyHoldTracker, "keyHoldTracker");

        registry.register(new StatusTool(runner));
        registry.register(new ConnectTool(runner));
        registry.register(new DisconnectTool(runner));
        registry.register(new ScreenshotTool(runner));
        registry.register(new KeybindsTool(runner));
        registry.register(new KeyTool(runner, keyHoldTracker));
        registry.register(new LookTool(runner));
        registry.register(new ScreenStateTool(runner));
        registry.register(new ScreenActionTool(runner));
        registry.register(new ReloadResourcesTool(runner));
        registry.register(new QuitTool());
        registry.register(new LogsTool(StandardTools.CLIENT_LOGS, LogCapture.install()));
    }

    /**
     * Tracks timed key holds on the client thread and releases them via SaddleClientBridge.tick().
     */
    static final class KeyHoldTracker {
        private final Map<InputConstants.Key, Integer> heldKeys = new HashMap<>();

        void scheduleRelease(InputConstants.Key key, int ticks) {
            heldKeys.put(key, ticks);
        }

        void clear(InputConstants.Key key) {
            heldKeys.remove(key);
        }

        void tick() {
            if (heldKeys.isEmpty()) {
                return;
            }
            List<Map.Entry<InputConstants.Key, Integer>> snapshot = new ArrayList<>(heldKeys.entrySet());
            for (Map.Entry<InputConstants.Key, Integer> entry : snapshot) {
                int remaining = entry.getValue();
                if (remaining <= 1) {
                    heldKeys.remove(entry.getKey());
                    KeyMapping.set(entry.getKey(), false);
                } else {
                    heldKeys.put(entry.getKey(), remaining - 1);
                }
            }
        }

        void releaseAll() {
            for (InputConstants.Key key : new ArrayList<>(heldKeys.keySet())) {
                KeyMapping.set(key, false);
            }
            heldKeys.clear();
        }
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
    }

    private static final class QuitTool implements SaddleTool {
        @Override
        public String name() {
            return StandardTools.CLIENT_QUIT;
        }

        @Override
        public String description() {
            return "Closes the Minecraft client like Quit Game after replying; poll client status until session_not_found to confirm";
        }

        @Override
        public JsonElement execute(JsonObject args) {
            Minecraft client = Minecraft.getInstance();
            CompletableFuture.delayedExecutor(QUIT_DELAY_MS, TimeUnit.MILLISECONDS)
                .execute(() -> client.execute(client::stop));
            JsonObject result = new JsonObject();
            result.addProperty("stopping", true);
            return result;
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
    }

    private static final class KeybindsTool implements SaddleTool {
        private final ClientThreadRunner runner;

        private KeybindsTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_KEYBINDS;
        }

        @Override
        public String description() {
            return "Lists registered vanilla and modded KeyMappings (args: optional filter substring)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String filter = ToolArgs.optionalString(args, "filter");
            String normalizedFilter = filter != null ? filter.toLowerCase(Locale.ROOT) : null;

            return runner.run(client -> {
                JsonArray list = new JsonArray();
                for (KeyMapping mapping : client.options.keyMappings) {
                    if (normalizedFilter != null
                        && !mapping.getName().toLowerCase(Locale.ROOT).contains(normalizedFilter)
                        && !mapping.getCategory().toLowerCase(Locale.ROOT).contains(normalizedFilter)) {
                        continue;
                    }
                    JsonObject item = new JsonObject();
                    item.addProperty("name", mapping.getName());
                    item.addProperty("category", mapping.getCategory());
                    item.addProperty("key", mapping.saveString());
                    item.addProperty("isDown", mapping.isDown());
                    list.add(item);
                }
                JsonObject result = new JsonObject();
                result.addProperty("count", list.size());
                result.add("keybinds", list);
                return result;
            });
        }
    }

    private static final class KeyTool implements SaddleTool {
        private final ClientThreadRunner runner;
        private final KeyHoldTracker tracker;

        private KeyTool(ClientThreadRunner runner, KeyHoldTracker tracker) {
            this.runner = runner;
            this.tracker = tracker;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_KEY;
        }

        @Override
        public String description() {
            return "Triggers a registered KeyMapping by name (args: name, optional action: click|press|release|hold, holdTicks 1..200)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String keyName = ToolArgs.requireString(args, "name");
            String action = ToolArgs.parseKeyAction(ToolArgs.optionalString(args, "action"));
            Integer holdTicks = ToolArgs.parseOptionalBoundedInt(args, "holdTicks", MIN_HOLD_TICKS, MAX_HOLD_TICKS);
            if ("hold".equals(action) && holdTicks == null) {
                throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Action 'hold' requires 'holdTicks' (1 to 200)");
            }
            if (!"hold".equals(action) && holdTicks != null) {
                throw new ToolException(StandardTools.ERR_INVALID_ARGS, "'holdTicks' is only valid when action is 'hold'");
            }

            return runner.run(client -> {
                KeyMapping mapping = findKeyMapping(client.options.keyMappings, keyName);
                InputConstants.Key key = InputConstants.getKey(mapping.saveString());

                switch (action) {
                    case "click" -> {
                        tracker.clear(key);
                        KeyMapping.click(key);
                    }
                    case "press" -> {
                        tracker.clear(key);
                        KeyMapping.set(key, true);
                    }
                    case "release" -> {
                        tracker.clear(key);
                        KeyMapping.set(key, false);
                    }
                    case "hold" -> {
                        KeyMapping.set(key, true);
                        tracker.scheduleRelease(key, holdTicks);
                    }
                    default -> throw new IllegalStateException("Unexpected key action: " + action);
                }

                JsonObject result = new JsonObject();
                result.addProperty("name", mapping.getName());
                result.addProperty("action", action);
                result.addProperty("isDown", mapping.isDown());
                if (holdTicks != null) {
                    result.addProperty("holdTicks", holdTicks);
                }
                return result;
            });
        }
    }

    private static final class ScreenStateTool implements SaddleTool {
        private final ClientThreadRunner runner;

        private ScreenStateTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_SCREEN_STATE;
        }

        @Override
        public String description() {
            return "Inspects the currently open client Screen and its AbstractWidget elements";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            return runner.run(client -> {
                Screen screen = client.screen;
                JsonObject result = new JsonObject();
                result.addProperty("hasScreen", screen != null);
                if (screen == null) {
                    result.add("screen", null);
                    result.add("widgets", new JsonArray());
                    return result;
                }

                result.addProperty("screen", screen.getClass().getSimpleName());
                result.addProperty("title", screen.getTitle().getString());
                result.addProperty("width", screen.width);
                result.addProperty("height", screen.height);

                JsonArray widgets = new JsonArray();
                List<AbstractWidget> widgetList = collectWidgets(screen);
                for (int i = 0; i < widgetList.size(); i++) {
                    AbstractWidget widget = widgetList.get(i);
                    JsonObject widgetJson = new JsonObject();
                    widgetJson.addProperty("index", i);
                    widgetJson.addProperty("type", widget.getClass().getSimpleName());
                    widgetJson.addProperty("label", widget.getMessage().getString());
                    widgetJson.addProperty("x", widget.getX());
                    widgetJson.addProperty("y", widget.getY());
                    widgetJson.addProperty("width", widget.getWidth());
                    widgetJson.addProperty("height", widget.getHeight());
                    widgetJson.addProperty("active", widget.active);
                    widgetJson.addProperty("visible", widget.visible);
                    widgets.add(widgetJson);
                }
                result.add("widgets", widgets);
                return result;
            });
        }
    }

    private static final class ScreenActionTool implements SaddleTool {
        private final ClientThreadRunner runner;

        private ScreenActionTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_SCREEN_ACTION;
        }

        @Override
        public String description() {
            return "Interacts with the open client Screen (args: action click|type|close; click uses widgetIndex or x/y + optional button; type uses text)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            String action = ToolArgs.parseScreenAction(ToolArgs.optionalString(args, "action"));
            Integer widgetIndex = ToolArgs.optionalInt(args, "widgetIndex");
            Double x = ToolArgs.optionalDouble(args, "x");
            Double y = ToolArgs.optionalDouble(args, "y");
            int button = ToolArgs.parseBoundedInt(args, "button", 0, 0, 2);
            String text = ToolArgs.optionalString(args, "text");

            if ("click".equals(action) && widgetIndex == null && (x == null || y == null)) {
                throw new ToolException(
                    StandardTools.ERR_INVALID_ARGS,
                    "Action 'click' requires either 'widgetIndex' or both 'x' and 'y'"
                );
            }
            if ("type".equals(action) && (text == null || text.isEmpty())) {
                throw new ToolException(StandardTools.ERR_INVALID_ARGS, "Action 'type' requires non-empty 'text'");
            }

            return runner.run(client -> {
                Screen screen = client.screen;
                if (screen == null) {
                    throw new ToolException(StandardTools.ERR_NO_SCREEN, "No client Screen is currently open");
                }

                JsonObject result = new JsonObject();
                result.addProperty("action", action);
                result.addProperty("screenBefore", screen.getClass().getSimpleName());

                switch (action) {
                    case "click" -> {
                        double clickX;
                        double clickY;
                        if (widgetIndex != null) {
                            List<AbstractWidget> widgets = collectWidgets(screen);
                            if (widgetIndex < 0 || widgetIndex >= widgets.size()) {
                                throw new ToolException(
                                    StandardTools.ERR_INVALID_ARGS,
                                    "widgetIndex " + widgetIndex + " is out of range (0.." + (widgets.size() - 1) + ")"
                                );
                            }
                            AbstractWidget widget = widgets.get(widgetIndex);
                            clickX = widget.getX() + widget.getWidth() / 2.0;
                            clickY = widget.getY() + widget.getHeight() / 2.0;
                            result.addProperty("widgetIndex", widgetIndex);
                            result.addProperty("widgetLabel", widget.getMessage().getString());
                        } else {
                            clickX = x;
                            clickY = y;
                        }
                        boolean handled = screen.mouseClicked(clickX, clickY, button);
                        screen.mouseReleased(clickX, clickY, button);
                        result.addProperty("x", clickX);
                        result.addProperty("y", clickY);
                        result.addProperty("button", button);
                        result.addProperty("handled", handled);
                    }
                    case "type" -> {
                        int handledChars = 0;
                        for (int i = 0; i < text.length(); i++) {
                            if (screen.charTyped(text.charAt(i), 0)) {
                                handledChars++;
                            }
                        }
                        result.addProperty("length", text.length());
                        result.addProperty("handledChars", handledChars);
                    }
                    case "close" -> {
                        screen.onClose();
                        result.addProperty("closed", true);
                    }
                    default -> throw new IllegalStateException("Unexpected screen action: " + action);
                }

                Screen after = client.screen;
                if (after != null) {
                    result.addProperty("screenAfter", after.getClass().getSimpleName());
                } else {
                    result.add("screenAfter", null);
                }
                return result;
            });
        }
    }

    private static final class LookTool implements SaddleTool {
        private final ClientThreadRunner runner;

        private LookTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_LOOK;
        }

        @Override
        public String description() {
            return "Rotates the real client camera via lookAt, absolute yaw/pitch, or relative deltaYaw/deltaPitch and returns lookingAt crosshair hitResult";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            JsonObject lookAt = ToolArgs.optionalObject(args, "lookAt");
            Double lookX = lookAt != null ? ToolArgs.requireDouble(lookAt, "x") : null;
            Double lookY = lookAt != null ? ToolArgs.requireDouble(lookAt, "y") : null;
            Double lookZ = lookAt != null ? ToolArgs.requireDouble(lookAt, "z") : null;
            Double yaw = ToolArgs.optionalDouble(args, "yaw");
            Double pitch = ToolArgs.optionalDouble(args, "pitch");
            Double deltaYaw = ToolArgs.optionalDouble(args, "deltaYaw");
            Double deltaPitch = ToolArgs.optionalDouble(args, "deltaPitch");

            boolean hasAbsolute = yaw != null || pitch != null;
            boolean hasRelative = deltaYaw != null || deltaPitch != null;
            if (lookAt == null && !hasAbsolute && !hasRelative) {
                throw new ToolException(
                    StandardTools.ERR_INVALID_ARGS,
                    "Provide 'lookAt', 'yaw'/'pitch', or 'deltaYaw'/'deltaPitch'"
                );
            }
            if (lookAt != null && (hasAbsolute || hasRelative)) {
                throw new ToolException(
                    StandardTools.ERR_INVALID_ARGS,
                    "Cannot combine 'lookAt' with 'yaw'/'pitch' or 'deltaYaw'/'deltaPitch'"
                );
            }
            if (hasAbsolute && hasRelative) {
                throw new ToolException(
                    StandardTools.ERR_INVALID_ARGS,
                    "Cannot combine absolute 'yaw'/'pitch' with relative 'deltaYaw'/'deltaPitch'"
                );
            }

            return runner.run(client -> {
                LocalPlayer player = client.player;
                if (player == null || client.level == null) {
                    throw new ToolException(
                        StandardTools.ERR_NOT_IN_WORLD,
                        "Client is not currently in a world"
                    );
                }

                float targetYaw;
                float targetPitch;
                if (lookAt != null) {
                    Vec3 eye = player.getEyePosition();
                    ToolArgs.LookRotation rot = ToolArgs.computeLookAt(eye.x, eye.y, eye.z, lookX, lookY, lookZ);
                    targetYaw = rot.yaw();
                    targetPitch = ToolArgs.clampPitch(rot.pitch());
                } else if (hasAbsolute) {
                    targetYaw = yaw != null ? yaw.floatValue() : player.getYRot();
                    targetPitch = ToolArgs.clampPitch(pitch != null ? pitch.floatValue() : player.getXRot());
                } else {
                    targetYaw = player.getYRot() + (deltaYaw != null ? deltaYaw.floatValue() : 0.0f);
                    targetPitch = ToolArgs.clampPitch(
                        player.getXRot() + (deltaPitch != null ? deltaPitch.floatValue() : 0.0f)
                    );
                }

                player.setYRot(targetYaw);
                player.setXRot(targetPitch);
                player.yRotO = targetYaw;
                player.xRotO = targetPitch;
                player.setYHeadRot(targetYaw);
                client.gameRenderer.pick(1.0F);

                JsonObject result = new JsonObject();
                result.addProperty("yaw", player.getYRot());
                result.addProperty("pitch", player.getXRot());
                result.add("lookingAt", hitResultToJson(client));
                return result;
            });
        }
    }

    private static JsonObject hitResultToJson(Minecraft client) {
        JsonObject target = new JsonObject();
        HitResult hit = client.hitResult;
        if (hit == null || hit.getType() == HitResult.Type.MISS) {
            target.addProperty("type", "miss");
            return target;
        }
        if (hit instanceof BlockHitResult blockHit && client.level != null) {
            BlockPos pos = blockHit.getBlockPos();
            BlockState state = client.level.getBlockState(pos);
            target.addProperty("type", "block");
            target.addProperty("x", pos.getX());
            target.addProperty("y", pos.getY());
            target.addProperty("z", pos.getZ());
            target.addProperty("face", blockHit.getDirection().getName());
            target.addProperty("block", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
            return target;
        }
        if (hit instanceof EntityHitResult entityHit) {
            Entity entity = entityHit.getEntity();
            target.addProperty("type", "entity");
            target.addProperty("uuid", entity.getUUID().toString());
            target.addProperty("entityType", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
            target.addProperty("name", entity.getName().getString());
            return target;
        }
        target.addProperty("type", "miss");
        return target;
    }

    private static final class ReloadResourcesTool implements SaddleTool {
        private static final int DEFAULT_TIMEOUT_MS = 15_000;
        private static final int MIN_TIMEOUT_MS = 1_000;
        private static final int MAX_TIMEOUT_MS = 30_000;

        private final ClientThreadRunner runner;

        private ReloadResourcesTool(ClientThreadRunner runner) {
            this.runner = runner;
        }

        @Override
        public String name() {
            return StandardTools.CLIENT_RELOAD_RESOURCES;
        }

        @Override
        public String description() {
            return "Reloads client resource packs (models, textures, languages) and waits for completion (args: optional timeoutMs 1000..30000)";
        }

        @Override
        public JsonElement execute(JsonObject args) throws ToolException {
            int timeoutMs = ToolArgs.parseBoundedInt(args, "timeoutMs", DEFAULT_TIMEOUT_MS, MIN_TIMEOUT_MS, MAX_TIMEOUT_MS);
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

    private static KeyMapping findKeyMapping(KeyMapping[] mappings, String name) throws ToolException {
        for (KeyMapping mapping : mappings) {
            if (mapping.getName().equals(name)) {
                return mapping;
            }
        }
        throw new ToolException(StandardTools.ERR_KEYBIND_NOT_FOUND, "Unknown keybind: " + name);
    }

    private static List<AbstractWidget> collectWidgets(Screen screen) {
        List<AbstractWidget> widgets = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget widget) {
                widgets.add(widget);
            }
        }
        return widgets;
    }
}
