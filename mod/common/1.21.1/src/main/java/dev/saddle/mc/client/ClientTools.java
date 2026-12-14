package dev.saddle.mc.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.saddle.core.LogCapture;
import dev.saddle.core.LogsTool;
import dev.saddle.core.SaddleTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.ToolRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.KeyMapping;

/**
 * Registers client-side Saddle tools (status, connect, disconnect, screenshot,
 * keybinds, key input, camera look, client-only screen inspection/interaction,
 * resource reload, quit, and captured logs).
 */
final class ClientTools {
    private ClientTools() {}

    static void registerAll(ToolRegistry registry, ClientThreadRunner runner, KeyHoldTracker keyHoldTracker) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(runner, "runner");
        Objects.requireNonNull(keyHoldTracker, "keyHoldTracker");

        registry.register(SaddleTool.of(
            StandardTools.CLIENT_STATUS,
            "Returns Minecraft client state, open screen, FPS, server info, and local player position",
            args -> ClientSessionTools.status(runner)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_CONNECT,
            "Connects the real Minecraft client to a local loopback server (args: optional host, port)",
            args -> ClientSessionTools.connect(runner, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_DISCONNECT,
            "Disconnects the client from the current world or server and returns to TitleScreen",
            args -> ClientSessionTools.disconnect(runner)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_SCREENSHOT,
            "Captures a PNG screenshot from the client framebuffer into .saddle/screenshots/ and returns its path",
            args -> ClientSessionTools.screenshot(runner)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_KEYBINDS,
            "Lists registered vanilla and modded KeyMappings (args: optional filter substring)",
            args -> ClientInputTools.keybinds(runner, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_KEY,
            "Triggers a registered KeyMapping by name (args: name, optional action: click|press|release|hold, holdTicks 1..200)",
            args -> ClientInputTools.key(runner, keyHoldTracker, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_LOOK,
            "Rotates the real client camera via lookAt, absolute yaw/pitch, or relative deltaYaw/deltaPitch and returns lookingAt crosshair hitResult",
            args -> ClientInputTools.look(runner, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_SCREEN_STATE,
            "Inspects the currently open client Screen and its AbstractWidget elements",
            args -> ClientScreenTools.screenState(runner)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_SCREEN_ACTION,
            "Interacts with the open client Screen (args: action click|type|close; click uses widgetIndex or x/y + optional button; type uses text)",
            args -> ClientScreenTools.screenAction(runner, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_RELOAD_RESOURCES,
            "Reloads client resource packs (models, textures, languages) and waits for completion (args: optional timeoutMs 1000..30000)",
            args -> ClientSessionTools.reloadResources(runner, args)
        ));
        registry.register(SaddleTool.of(
            StandardTools.CLIENT_QUIT,
            "Closes the Minecraft client like Quit Game after replying; poll client status until session_not_found to confirm",
            args -> ClientSessionTools.quit()
        ));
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
}
