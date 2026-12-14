package dev.saddle.forge;

import dev.saddle.core.BridgeActivation;
import dev.saddle.core.BridgeServer;
import dev.saddle.core.ExtensionContext;
import dev.saddle.core.ExtensionLoadReport;
import dev.saddle.core.LogCapture;
import dev.saddle.core.LogsTool;
import dev.saddle.core.StandardTools;
import dev.saddle.core.TickWaiter;
import dev.saddle.core.ToolRegistry;
import dev.saddle.core.WaitTicksTool;
import dev.saddle.forge.client.SaddleForgeClientMod;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod("saddle")
public final class SaddleForgeMod {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaddleForgeMod.class);

    private BridgeServer bridgeServer;
    private SimulatedPlayerManager playerManager;
    private TickWaiter tickWaiter;

    public SaddleForgeMod() {
        if (BridgeActivation.isEnabled()) {
            // Install at mod construction so warnings from resource and data loading are captured too.
            LogCapture.install();
        }
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            SaddleForgeClientMod.register(FMLJavaModLoadingContext.get().getModEventBus());
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        if (!BridgeActivation.isEnabled()) {
            LOGGER.info("Saddle bridge is disabled (set -Dsaddle.enabled=true or SADDLE_ENABLED=true to enable)");
            return;
        }

        MinecraftServer server = event.getServer();
        ServerThreadRunner runner = new ServerThreadRunner(server, ServerThreadRunner.DEFAULT_TIMEOUT);
        SimulatedPlayerManager manager = new SimulatedPlayerManager();
        TickWaiter waiter = new TickWaiter();
        ToolRegistry registry = new ToolRegistry();
        registry.register(new ServerStatusTool(runner));
        registry.register(new ServerCommandTool(runner));
        registry.register(new LogsTool(StandardTools.SERVER_LOGS, LogCapture.install()));
        registry.register(new WaitTicksTool(StandardTools.SERVER_WAIT_TICKS, waiter));
        PlayerTools.registerAll(registry, runner, manager);
        WorldActionTools.registerAll(registry, runner, manager);
        InventoryCombatTools.registerAll(registry, runner, manager);
        ContainerTools.registerAll(registry, runner, manager);
        ExtensionContext extensionContext = ExtensionContext.builder(registry)
            .service(ServerThreadRunner.class, runner)
            .service(SimulatedPlayerLookup.class, manager)
            .build();
        ExtensionLoadReport extensionReport = registry.loadExtensions(
            SaddleForgeMod.class.getClassLoader(),
            extensionContext
        );
        for (ExtensionLoadReport.Failure failure : extensionReport.failures()) {
            LOGGER.error("Failed to load Saddle extension '{}'", failure.extensionId(), failure.error());
        }

        Path sessionPath = server.getServerDirectory().toPath().resolve(".saddle").resolve("session.json");
        try {
            bridgeServer = BridgeServer.start(registry, 0, sessionPath);
            playerManager = manager;
            tickWaiter = waiter;
            LOGGER.info(
                "Saddle bridge listening on 127.0.0.1:{} (session file: {}, tools: {}, extensions: {}, failedExtensions: {})",
                bridgeServer.port(),
                sessionPath.toAbsolutePath(),
                registry.list().size(),
                extensionReport.loadedIds().size(),
                extensionReport.failures().size()
            );
        } catch (IOException e) {
            LOGGER.error("Failed to start Saddle bridge", e);
        }
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (playerManager != null) {
            playerManager.tick();
        }
        if (tickWaiter != null) {
            tickWaiter.onTick();
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
        if (tickWaiter != null) {
            tickWaiter.cancelAll("Server stopping");
            tickWaiter = null;
        }
        if (playerManager != null) {
            playerManager.despawnAll();
            playerManager = null;
        }
        if (bridgeServer == null) {
            return;
        }
        try {
            bridgeServer.close();
            LOGGER.info("Saddle bridge stopped");
        } catch (IOException e) {
            LOGGER.error("Failed to close Saddle bridge cleanly", e);
        } finally {
            bridgeServer = null;
        }
    }
}
