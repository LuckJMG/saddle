package dev.saddle.neoforge.client;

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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Optional client-side entry point loaded only on Dist.CLIENT inside the same mod jar.
 * Starts a separate loopback bridge writing .saddle/client-session.json.
 */
@Mod(value = "saddle", dist = Dist.CLIENT)
public final class SaddleNeoForgeClientMod {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaddleNeoForgeClientMod.class);

    private BridgeServer bridgeServer;
    private ClientTools.KeyHoldTracker keyHoldTracker;
    private TickWaiter tickWaiter;

    public SaddleNeoForgeClientMod(IEventBus modEventBus) {
        if (BridgeActivation.isEnabled()) {
            // Install at mod construction so warnings from resource and data loading are captured too.
            LogCapture.install();
        }
        modEventBus.addListener(this::onClientSetup);
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        NeoForge.EVENT_BUS.addListener(this::onGameShuttingDown);
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        if (!BridgeActivation.isEnabled()) {
            LOGGER.info("Saddle client bridge is disabled (set -Dsaddle.enabled=true or SADDLE_ENABLED=true to enable)");
            return;
        }

        event.enqueueWork(() -> {
            Minecraft client = Minecraft.getInstance();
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
                SaddleNeoForgeClientMod.class.getClassLoader(),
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
        });
    }

    private void onClientTick(ClientTickEvent.Post event) {
        if (keyHoldTracker != null) {
            keyHoldTracker.tick();
        }
        if (tickWaiter != null) {
            tickWaiter.onTick();
        }
    }

    private void onGameShuttingDown(GameShuttingDownEvent event) {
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
