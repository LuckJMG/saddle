package dev.saddle.neoforge;

import com.mojang.authlib.GameProfile;
import dev.saddle.mc.SaddleServerBridge;
import dev.saddle.mc.SimulatedPlayerConnection;
import io.netty.channel.Channel;
import java.util.Objects;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;

@Mod("saddle")
public final class SaddleNeoForgeMod {
    private final SaddleServerBridge bridge = new SaddleServerBridge(SaddleNeoForgeMod::placeNeoForgePlayer);

    public SaddleNeoForgeMod() {
        bridge.installEarlyLogCapture();
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
    }

    private void onServerStarted(ServerStartedEvent event) {
        bridge.start(event.getServer(), SaddleNeoForgeMod.class.getClassLoader());
    }

    private void onServerTick(ServerTickEvent.Post event) {
        bridge.tick();
    }

    private void onServerStopping(ServerStoppingEvent event) {
        bridge.stop();
    }

    private static SimulatedPlayerConnection placeNeoForgePlayer(
        MinecraftServer server,
        ServerPlayer player,
        GameProfile profile,
        ClientInformation clientInfo
    ) {
        SimulatedPlayerConnection connection = new NeoForgeSimulatedPlayerConnection();
        CommonListenerCookie cookie = new CommonListenerCookie(profile, 0, clientInfo, false, ConnectionType.NEOFORGE);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return connection;
    }

    private static final class NeoForgeSimulatedPlayerConnection extends SimulatedPlayerConnection {
        @Override
        public Channel channel() {
            return embeddedChannel;
        }

        @Override
        public ProtocolInfo<?> getInboundProtocol() {
            return Objects.requireNonNull(inboundProtocol, "Inbound protocol not set");
        }
    }
}
