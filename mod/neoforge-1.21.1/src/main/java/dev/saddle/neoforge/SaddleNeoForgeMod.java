package dev.saddle.neoforge;

import dev.saddle.core.BridgeActivation;
import dev.saddle.core.BridgeServer;
import dev.saddle.core.ToolRegistry;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod("saddle")
public final class SaddleNeoForgeMod {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaddleNeoForgeMod.class);

    private BridgeServer bridgeServer;

    public SaddleNeoForgeMod() {
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
    }

    private void onServerStarted(ServerStartedEvent event) {
        if (!BridgeActivation.isEnabled()) {
            LOGGER.info("Saddle bridge is disabled (set -Dsaddle.enabled=true or SADDLE_ENABLED=true to enable)");
            return;
        }

        MinecraftServer server = event.getServer();
        ServerThreadRunner runner = new ServerThreadRunner(server, ServerThreadRunner.DEFAULT_TIMEOUT);
        ToolRegistry registry = new ToolRegistry();
        registry.register(new ServerStatusTool(runner));
        List<String> loadedExtensions = registry.loadExtensions(SaddleNeoForgeMod.class.getClassLoader());

        Path sessionPath = server.getServerDirectory().resolve(".saddle").resolve("session.json");
        try {
            bridgeServer = BridgeServer.start(registry, 0, sessionPath);
            LOGGER.info(
                "Saddle bridge listening on 127.0.0.1:{} (session file: {}, tools: {}, extensions: {})",
                bridgeServer.port(),
                sessionPath.toAbsolutePath(),
                registry.list().size(),
                loadedExtensions.size()
            );
        } catch (IOException e) {
            LOGGER.error("Failed to start Saddle bridge", e);
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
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
