package dev.saddle.mc.client;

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
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared client bridge lifecycle for Minecraft 1.21.1 loader entrypoints.
 */
public final class SaddleClientBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaddleClientBridge.class);

    private BridgeServer bridgeServer;
    private ClientTools.KeyHoldTracker keyHoldTracker;
    private TickWaiter tickWaiter;

    public void installEarlyLogCapture() {
        if (BridgeActivation.isEnabled()) {
            LogCapture.install();
        }
    }

    public void start(Minecraft client, ClassLoader extensionClassLoader) {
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
        ExtensionLoadReport extensionReport = registry.loadExtensions(extensionClassLoader, extensionContext);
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

    public void tick() {
        if (keyHoldTracker != null) {
            keyHoldTracker.tick();
        }
        if (tickWaiter != null) {
            tickWaiter.onTick();
        }
    }

    public void stop() {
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
