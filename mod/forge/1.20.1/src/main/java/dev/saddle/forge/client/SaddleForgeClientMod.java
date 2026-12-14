package dev.saddle.forge.client;

import dev.saddle.core.BridgeActivation;
import dev.saddle.core.BridgeServer;
import dev.saddle.core.ExtensionContext;
import dev.saddle.core.ExtensionLoadReport;
import dev.saddle.core.StandardTools;
import dev.saddle.core.TickWaiter;
import dev.saddle.core.ToolRegistry;
import dev.saddle.core.WaitTicksTool;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Optional client-side entry point registered only on Dist.CLIENT inside the same mod jar.
 * Starts a separate loopback bridge writing .saddle/client-session.json.
 */
public final class SaddleForgeClientMod {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaddleForgeClientMod.class);

    private BridgeServer bridgeServer;
    private ClientTools.KeyHoldTracker keyHoldTracker;
    private TickWaiter tickWaiter;

    private SaddleForgeClientMod() {}

    public static void register(IEventBus modEventBus) {
        SaddleForgeClientMod instance = new SaddleForgeClientMod();
        modEventBus.addListener(instance::onClientSetup);
        MinecraftForge.EVENT_BUS.addListener(instance::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(instance::onGameShuttingDown);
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
                SaddleForgeClientMod.class.getClassLoader(),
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

    private void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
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
