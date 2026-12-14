package dev.saddle.neoforge.client;

import dev.saddle.mc.client.SaddleClientBridge;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

@Mod(value = "saddle", dist = Dist.CLIENT)
public final class SaddleNeoForgeClientMod {
    private final SaddleClientBridge bridge = new SaddleClientBridge();

    public SaddleNeoForgeClientMod(IEventBus modEventBus) {
        bridge.installEarlyLogCapture();
        modEventBus.addListener(this::onClientSetup);
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        NeoForge.EVENT_BUS.addListener(this::onGameShuttingDown);
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> bridge.start(Minecraft.getInstance(), SaddleNeoForgeClientMod.class.getClassLoader()));
    }

    private void onClientTick(ClientTickEvent.Post event) {
        bridge.tick();
    }

    private void onGameShuttingDown(GameShuttingDownEvent event) {
        bridge.stop();
    }
}
