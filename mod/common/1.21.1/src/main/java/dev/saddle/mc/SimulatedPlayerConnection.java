package dev.saddle.mc;

import dev.saddle.core.MessageBuffer;
import io.netty.channel.embedded.EmbeddedChannel;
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
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * In-memory Connection that drops outbound packets and answers keep-alive challenges
 * so a simulated ServerPlayer stays connected in PlayerList without a network socket.
 */
public class SimulatedPlayerConnection extends Connection {
    protected final EmbeddedChannel embeddedChannel;
    private final MessageBuffer messageBuffer = new MessageBuffer();
    private volatile boolean connected = true;
    private boolean disconnectionHandled = false;
    private boolean respawnRequested = false;
    private boolean teleportPending = false;
    private int pendingTeleportId;
    protected ProtocolInfo<?> inboundProtocol;
    private PacketListener listener;
    private DisconnectionDetails disconnectionDetails;

    public SimulatedPlayerConnection() {
        super(PacketFlow.SERVERBOUND);
        // Attaching this handler invokes Connection.channelActive, populating Connection.channel and address.
        this.embeddedChannel = new EmbeddedChannel(this);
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

    MessageBuffer messageBuffer() {
        return messageBuffer;
    }

    @Override
    public void send(Packet<?> packet, PacketSendListener sendListener, boolean flush) {
        if (packet instanceof ClientboundKeepAlivePacket keepAlive
            && listener instanceof ServerCommonPacketListenerImpl commonListener) {
            commonListener.handleKeepAlive(new ServerboundKeepAlivePacket(keepAlive.getId()));
        } else if (packet instanceof ClientboundSystemChatPacket systemChat) {
            String kind = systemChat.overlay() ? "actionbar" : "system";
            messageBuffer.record(kind, systemChat.content().getString());
        } else if (packet instanceof ClientboundSetActionBarTextPacket actionBar) {
            messageBuffer.record("actionbar", actionBar.text().getString());
        } else if (packet instanceof ClientboundPlayerChatPacket playerChat) {
            String text = playerChat.unsignedContent() != null
                ? playerChat.unsignedContent().getString()
                : playerChat.body().content();
            messageBuffer.record("player_chat", text);
        } else if (packet instanceof ClientboundPlayerPositionPacket position) {
            // A client confirms each teleport, and the server keeps isChangingDimension set until it does.
            teleportPending = true;
            pendingTeleportId = position.getId();
        } else if (packet instanceof ClientboundGameEventPacket gameEvent
            && gameEvent.getEvent() == ClientboundGameEventPacket.WIN_GAME) {
            // A client sends PERFORM_RESPAWN after the End credits, and the player stays out of any level until then.
            respawnRequested = true;
        } else if (packet instanceof ClientboundDisguisedChatPacket disguisedChat) {
            messageBuffer.record("disguised_chat", disguisedChat.message().getString());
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
        if (connected && teleportPending && listener instanceof ServerGamePacketListenerImpl gameListener) {
            teleportPending = false;
            gameListener.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(pendingTeleportId));
        }
        if (connected && respawnRequested && listener instanceof ServerGamePacketListenerImpl gameListener) {
            respawnRequested = false;
            gameListener.handleClientCommand(
                new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN)
            );
        }
        if (connected && listener instanceof TickablePacketListener tickable) {
            tickable.tick();
        }
        if (!connected && !disconnectionHandled) {
            handleDisconnection();
        }
    }
}
