package dev.saddle.forge.client;

import dev.saddle.mc.client.SaddleClientBridge;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

public final class SaddleForgeClientMod {
    private final SaddleClientBridge bridge = new SaddleClientBridge();

    private SaddleForgeClientMod() {}

    public static void register(IEventBus modEventBus) {
        SaddleForgeClientMod instance = new SaddleForgeClientMod();
        modEventBus.addListener(instance::onClientSetup);
        MinecraftForge.EVENT_BUS.addListener(instance::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(instance::onGameShuttingDown);
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> bridge.start(Minecraft.getInstance(), SaddleForgeClientMod.class.getClassLoader()));
    }

    private void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            bridge.tick();
        }
    }

    private void onGameShuttingDown(GameShuttingDownEvent event) {
        bridge.stop();
    }
}
