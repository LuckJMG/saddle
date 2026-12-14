package dev.saddle.neoforge;

import dev.saddle.core.ToolException;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;

/**
 * Read-only access to active simulated players for NeoForge SaddleExtension implementations.
 * Obtain an instance from ExtensionContext.service(SimulatedPlayerLookup.class).
 * All methods must run on the Minecraft server thread (for example via ServerThreadRunner).
 */
public interface SimulatedPlayerLookup {
    ServerPlayer requirePlayer(String name) throws ToolException;

    List<ServerPlayer> activePlayers();
}
