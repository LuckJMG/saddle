package dev.saddle.mc;

import dev.saddle.core.MessageBuffer;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.TickablePacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundKeepAlivePacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * In-memory Connection that drops outbound packets and answers keep-alive challenges
 * so a simulated ServerPlayer stays connected in PlayerList without a network socket.
 */
final class SimulatedPlayerConnection extends Connection {
    private final EmbeddedChannel embeddedChannel;
    private final MessageBuffer messageBuffer = new MessageBuffer();
    private volatile boolean connected = true;
    private boolean disconnectionHandled = false;
    private boolean respawnRequested = false;
    private boolean teleportPending = false;
    private int pendingTeleportId;
    private PacketListener listener;
    private Component disconnectedReason;

    SimulatedPlayerConnection() {
        super(PacketFlow.SERVERBOUND);
        // Attaching this handler invokes Connection.channelActive, populating Connection.channel and address.
        this.embeddedChannel = new EmbeddedChannel(this);
    }

    @Override
    public void setListener(PacketListener packetListener) {
        this.listener = packetListener;
        super.setListener(packetListener);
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
    public void send(Packet<?> packet, PacketSendListener sendListener) {
        if (packet instanceof ClientboundKeepAlivePacket keepAlive
            && listener instanceof ServerGamePacketListenerImpl gameListener) {
            gameListener.handleKeepAlive(new ServerboundKeepAlivePacket(keepAlive.getId()));
        } else if (packet instanceof ClientboundSystemChatPacket systemChat) {
            String kind = systemChat.overlay() ? "actionbar" : "system";
            messageBuffer.record(kind, systemChat.content().getString());
        } else if (packet instanceof ClientboundSetActionBarTextPacket actionBar) {
            messageBuffer.record("actionbar", actionBar.getText().getString());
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
    public void setReadOnly() {
        // No underlying network socket.
    }

    @Override
    public void disconnect(Component reason) {
        this.connected = false;
        this.disconnectedReason = reason;
        if (embeddedChannel.isOpen()) {
            embeddedChannel.close();
        }
    }

    @Override
    public Component getDisconnectedReason() {
        return disconnectedReason;
    }

    @Override
    public void handleDisconnection() {
        if (connected || disconnectionHandled) {
            return;
        }
        disconnectionHandled = true;
        if (listener != null) {
            Component reason = disconnectedReason != null
                ? disconnectedReason
                : Component.literal("Simulated player disconnected");
            listener.onDisconnect(reason);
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
