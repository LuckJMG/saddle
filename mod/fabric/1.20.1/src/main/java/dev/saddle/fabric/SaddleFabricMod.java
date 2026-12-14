package dev.saddle.fabric;

import dev.saddle.mc.SaddleServerBridge;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

public final class SaddleFabricMod implements ModInitializer {
    private final SaddleServerBridge bridge = new SaddleServerBridge();

    @Override
    public void onInitialize() {
        bridge.installEarlyLogCapture();
        ServerLifecycleEvents.SERVER_STARTED.register(
            server -> bridge.start(server, SaddleFabricMod.class.getClassLoader())
        );
        ServerTickEvents.END_SERVER_TICK.register(server -> bridge.tick());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> bridge.stop());
    }
}
