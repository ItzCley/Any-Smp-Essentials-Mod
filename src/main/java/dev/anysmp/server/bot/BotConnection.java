package dev.anysmp.server.bot;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.state.NetworkState;

import java.lang.reflect.Field;

/** A connection that goes nowhere: a bot has no client, so everything sent to it is dropped. */
final class BotConnection extends ClientConnection {
    BotConnection() {
        super(NetworkSide.SERVERBOUND);
        // an open (but empty) channel makes isOpen() true, which pearls and teleports need
        try {
            for (Field f : ClientConnection.class.getDeclaredFields()) {
                if (f.getType() == Channel.class) {
                    f.setAccessible(true);
                    f.set(this, new EmbeddedChannel());
                    break;
                }
            }
        } catch (ReflectiveOperationException ignored) {}
    }

    public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {}

    public void handleDisconnection() {}

    public void disableAutoRead() {}

    public void setInitialPacketListener(PacketListener listener) {}

    @SuppressWarnings({"rawtypes", "unchecked"})
    public void transitionInbound(NetworkState state, PacketListener listener) {}
}
