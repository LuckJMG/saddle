package dev.saddle.fabric.client;

import dev.saddle.mc.client.SaddleClientBridge;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

public final class SaddleFabricClientMod implements ClientModInitializer {
    private final SaddleClientBridge bridge = new SaddleClientBridge();

    @Override
    public void onInitializeClient() {
        bridge.installEarlyLogCapture();
        ClientLifecycleEvents.CLIENT_STARTED.register(
            client -> bridge.start(client, SaddleFabricClientMod.class.getClassLoader())
        );
        ClientTickEvents.END_CLIENT_TICK.register(client -> bridge.tick());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> bridge.stop());
    }
}
