package dev.saddle.forge;

import dev.saddle.forge.client.SaddleForgeClientMod;
import dev.saddle.mc.SaddleServerBridge;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod("saddle")
public final class SaddleForgeMod {
    private final SaddleServerBridge bridge = new SaddleServerBridge();

    public SaddleForgeMod() {
        bridge.installEarlyLogCapture();
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            SaddleForgeClientMod.register(FMLJavaModLoadingContext.get().getModEventBus());
        }
    }

    private void onServerStarted(ServerStartedEvent event) {
        bridge.start(event.getServer(), SaddleForgeMod.class.getClassLoader());
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            bridge.tick();
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
        bridge.stop();
    }
}
