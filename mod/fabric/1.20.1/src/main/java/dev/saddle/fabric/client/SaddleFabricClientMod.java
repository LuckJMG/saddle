package dev.saddle.fabric.client;

import dev.saddle.core.BridgeActivation;
import dev.saddle.core.BridgeServer;
import dev.saddle.core.ExtensionContext;
import dev.saddle.core.ExtensionLoadReport;
import dev.saddle.core.LogCapture;
import dev.saddle.core.StandardTools;
import dev.saddle.core.TickWaiter;
import dev.saddle.core.ToolRegistry;
import dev.saddle.core.WaitTicksTool;
import java.io.IOException;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Optional client-side entry point loaded only on the client inside the same mod jar.
 * Starts a separate loopback bridge writing .saddle/client-session.json.
 */
public final class SaddleFabricClientMod implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaddleFabricClientMod.class);

    private BridgeServer bridgeServer;
    private ClientTools.KeyHoldTracker keyHoldTracker;
    private TickWaiter tickWaiter;

    @Override
    public void onInitializeClient() {
        if (BridgeActivation.isEnabled()) {
            // Install at client init so warnings from resource loading are captured too.
            LogCapture.install();
        }
        ClientLifecycleEvents.CLIENT_STARTED.register(this::onClientStarted);
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(this::onClientStopping);
    }

    private void onClientStarted(Minecraft client) {
        if (!BridgeActivation.isEnabled()) {
            LOGGER.info("Saddle client bridge is disabled (set -Dsaddle.enabled=true or SADDLE_ENABLED=true to enable)");
            return;
        }

        ClientThreadRunner runner = new ClientThreadRunner(ClientThreadRunner.DEFAULT_TIMEOUT);
        ClientTools.KeyHoldTracker tracker = new ClientTools.KeyHoldTracker();
        TickWaiter waiter = new TickWaiter();
        ToolRegistry registry = new ToolRegistry();
        ClientTools.registerAll(registry, runner, tracker);
        registry.register(new WaitTicksTool(StandardTools.CLIENT_WAIT_TICKS, waiter));

        ExtensionContext extensionContext = ExtensionContext.builder(registry)
            .service(ClientThreadRunner.class, runner)
            .build();
        ExtensionLoadReport extensionReport = registry.loadExtensions(
            SaddleFabricClientMod.class.getClassLoader(),
            extensionContext
        );
        for (ExtensionLoadReport.Failure failure : extensionReport.failures()) {
            LOGGER.error("Failed to load Saddle client extension '{}'", failure.extensionId(), failure.error());
        }

        Path sessionPath = client.gameDirectory.toPath()
            .toAbsolutePath()
            .normalize()
            .resolve(".saddle")
            .resolve("client-session.json");
        try {
            bridgeServer = BridgeServer.start(registry, 0, sessionPath);
            keyHoldTracker = tracker;
            tickWaiter = waiter;
            LOGGER.info(
                "Saddle client bridge listening on 127.0.0.1:{} (session file: {}, tools: {}, extensions: {}, failedExtensions: {})",
                bridgeServer.port(),
                sessionPath.toAbsolutePath(),
                registry.list().size(),
                extensionReport.loadedIds().size(),
                extensionReport.failures().size()
            );
        } catch (IOException e) {
            LOGGER.error("Failed to start Saddle client bridge", e);
        }
    }

    private void onClientTick(Minecraft client) {
        if (keyHoldTracker != null) {
            keyHoldTracker.tick();
        }
        if (tickWaiter != null) {
            tickWaiter.onTick();
        }
    }

    private void onClientStopping(Minecraft client) {
        if (tickWaiter != null) {
            tickWaiter.cancelAll("Client shutting down");
            tickWaiter = null;
        }
        if (keyHoldTracker != null) {
            keyHoldTracker.releaseAll();
            keyHoldTracker = null;
        }
        if (bridgeServer == null) {
            return;
        }
        try {
            bridgeServer.close();
            LOGGER.info("Saddle client bridge stopped");
        } catch (IOException e) {
            LOGGER.error("Failed to close Saddle client bridge cleanly", e);
        } finally {
            bridgeServer = null;
        }
    }
}
