package dev.saddle.neoforge;

import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.TickablePacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;

/**
 * In-memory Connection that drops outbound packets and answers keep-alive challenges
 * so a simulated ServerPlayer stays connected in PlayerList without a network socket.
 */
final class SimulatedPlayerConnection extends Connection {
    private final EmbeddedChannel embeddedChannel;
    private volatile boolean connected = true;
    private boolean disconnectionHandled = false;
    private ProtocolInfo<?> inboundProtocol;
    private PacketListener listener;
    private DisconnectionDetails disconnectionDetails;

    SimulatedPlayerConnection() {
        super(PacketFlow.SERVERBOUND);
        // Attaching this handler invokes Connection.channelActive, populating Connection.channel and NeoForge attributes.
        this.embeddedChannel = new EmbeddedChannel(this);
    }

    @Override
    public Channel channel() {
        return embeddedChannel;
    }

    @Override
    public ProtocolInfo<?> getInboundProtocol() {
        return Objects.requireNonNull(inboundProtocol, "Inbound protocol not set");
    }

    @Override
    public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocolInfo, T packetListener) {
        this.inboundProtocol = protocolInfo;
        this.listener = packetListener;
    }

    @Override
    public void setupOutboundProtocol(ProtocolInfo<?> protocolInfo) {
        // No Netty pipeline to reconfigure for an in-memory connection.
    }

    @Override
    @Nullable
    public PacketListener getPacketListener() {
        return listener;
    }

    @Override
    public boolean isConnected() {
        return connected;
    }

    @Override
    public boolean isConnecting() {
        return false;
    }

    @Override
    public boolean isMemoryConnection() {
        return true;
    }

    @Override
    public void send(Packet<?> packet, @Nullable PacketSendListener sendListener, boolean flush) {
        if (packet instanceof ClientboundKeepAlivePacket keepAlive
            && listener instanceof ServerCommonPacketListenerImpl commonListener) {
            commonListener.handleKeepAlive(new ServerboundKeepAlivePacket(keepAlive.getId()));
        }
        if (sendListener != null) {
            sendListener.onSuccess();
        }
    }

    @Override
    public void flushChannel() {
        // Outbound packets are discarded in memory.
    }

    @Override
    public void setReadOnly() {
        // No underlying channel.
    }

    @Override
    public void disconnect(DisconnectionDetails details) {
        this.connected = false;
        this.disconnectionDetails = details;
        if (embeddedChannel.isOpen()) {
            embeddedChannel.close();
        }
    }

    @Override
    @Nullable
    public DisconnectionDetails getDisconnectionDetails() {
        return disconnectionDetails;
    }

    @Override
    public void handleDisconnection() {
        if (connected || disconnectionHandled) {
            return;
        }
        disconnectionHandled = true;
        if (listener != null) {
            DisconnectionDetails details = disconnectionDetails != null
                ? disconnectionDetails
                : new DisconnectionDetails(Component.literal("Simulated player disconnected"));
            listener.onDisconnect(details);
        }
    }

    @Override
    public void tick() {
        if (connected && listener instanceof TickablePacketListener tickable) {
            tickable.tick();
        }
        if (!connected && !disconnectionHandled) {
            handleDisconnection();
        }
    }
}
