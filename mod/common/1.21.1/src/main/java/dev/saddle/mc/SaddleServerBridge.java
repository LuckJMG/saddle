package dev.saddle.mc;

import com.mojang.authlib.GameProfile;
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
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared server bridge lifecycle for Minecraft 1.21.1 loader entrypoints.
 */
public final class SaddleServerBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaddleServerBridge.class);

    @FunctionalInterface
    public interface PlayerPlacer {
        SimulatedPlayerConnection place(
            MinecraftServer server,
            ServerPlayer player,
            GameProfile profile,
            ClientInformation clientInfo
        );
    }

    private final SimulatedPlayerManager.PlayerPlacer playerPlacer;
    private BridgeServer bridgeServer;
    private SimulatedPlayerManager playerManager;
    private TickWaiter tickWaiter;

    public SaddleServerBridge() {
        this.playerPlacer = null;
    }

    public SaddleServerBridge(PlayerPlacer playerPlacer) {
        this.playerPlacer = playerPlacer != null ? playerPlacer::place : null;
    }

    public void installEarlyLogCapture() {
        if (BridgeActivation.isEnabled()) {
            LogCapture.install();
        }
    }

    public void start(MinecraftServer server, ClassLoader extensionClassLoader) {
        if (!BridgeActivation.isEnabled()) {
            LOGGER.info("Saddle bridge is disabled (set -Dsaddle.enabled=true or SADDLE_ENABLED=true to enable)");
            return;
        }

        ServerThreadRunner runner = new ServerThreadRunner(server, ServerThreadRunner.DEFAULT_TIMEOUT);
        SimulatedPlayerManager manager = playerPlacer != null
            ? new SimulatedPlayerManager(playerPlacer)
            : new SimulatedPlayerManager();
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
        PlayerActionTools.registerAll(registry, runner, manager);

        ExtensionContext extensionContext = ExtensionContext.builder(registry)
            .service(ServerThreadRunner.class, runner)
            .service(SimulatedPlayerLookup.class, manager)
            .build();
        ExtensionLoadReport extensionReport = registry.loadExtensions(extensionClassLoader, extensionContext);
        for (ExtensionLoadReport.Failure failure : extensionReport.failures()) {
            LOGGER.error("Failed to load Saddle extension '{}'", failure.extensionId(), failure.error());
        }

        Path sessionPath = server.getServerDirectory().resolve(".saddle").resolve("session.json");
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

    public void tick() {
        if (playerManager != null) {
            playerManager.tick();
        }
        if (tickWaiter != null) {
            tickWaiter.onTick();
        }
    }

    public void stop() {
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
