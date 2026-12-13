package dev.anysmp.net;

import dev.anysmp.Protocol;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Admin-channel packets. Only ever sent to/accepted from the verified owner. */
public final class Payloads {
    private static boolean registered;
    private static final int MAX = 1 << 20;

    private Payloads() {}

    public static synchronized void register() {
        if (registered) return;
        registered = true;
        PayloadTypeRegistry.playC2S().register(HandshakeC2S.ID, HandshakeC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(ConfigUpdateC2S.ID, ConfigUpdateC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(NullBuffC2S.ID, NullBuffC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(NullMendC2S.ID, NullMendC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(NullTurtleC2S.ID, NullTurtleC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(NullCalmC2S.ID, NullCalmC2S.CODEC);
        PayloadTypeRegistry.playC2S().register(NullFormationC2S.ID, NullFormationC2S.CODEC);
        PayloadTypeRegistry.playS2C().register(HandshakeS2C.ID, HandshakeS2C.CODEC);
        PayloadTypeRegistry.playS2C().register(ConfigSnapshotS2C.ID, ConfigSnapshotS2C.CODEC);
    }

    private static <T extends CustomPayload> CustomPayload.Id<T> id(String path) {
        return new CustomPayload.Id<>(Identifier.of(Protocol.NAMESPACE, path));
    }

    public record HandshakeC2S(int protocolVersion) implements CustomPayload {
        public static final Id<HandshakeC2S> ID = id("handshake_c2s");
        public static final PacketCodec<RegistryByteBuf, HandshakeC2S> CODEC =
                PacketCodec.tuple(PacketCodecs.VAR_INT, HandshakeC2S::protocolVersion, HandshakeC2S::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record HandshakeS2C(boolean authorized, String message) implements CustomPayload {
        public static final Id<HandshakeS2C> ID = id("handshake_s2c");
        public static final PacketCodec<RegistryByteBuf, HandshakeS2C> CODEC = PacketCodec.tuple(
                PacketCodecs.BOOLEAN, HandshakeS2C::authorized,
                PacketCodecs.string(256), HandshakeS2C::message, HandshakeS2C::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** The G keybind: asks the server to have a Null throw the buff potion at the sender. No data, the server checks everything. */
    public record NullBuffC2S() implements CustomPayload {
        public static final Id<NullBuffC2S> ID = id("null_buff_c2s");
        public static final PacketCodec<RegistryByteBuf, NullBuffC2S> CODEC = PacketCodec.unit(new NullBuffC2S());
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** The H keybind: asks the server to have a Null mend the sender's armor. */
    public record NullMendC2S() implements CustomPayload {
        public static final Id<NullMendC2S> ID = id("null_mend_c2s");
        public static final PacketCodec<RegistryByteBuf, NullMendC2S> CODEC = PacketCodec.unit(new NullMendC2S());
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** The Y keybind: asks the server to have a Null throw Turtle Master at the sender (Totem Of Null in the offhand). */
    public record NullTurtleC2S() implements CustomPayload {
        public static final Id<NullTurtleC2S> ID = id("null_turtle_c2s");
        public static final PacketCodec<RegistryByteBuf, NullTurtleC2S> CODEC = PacketCodec.unit(new NullTurtleC2S());
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** The K keybind: toggles "calm" for the sender's bots (they stop fighting and just walk around). */
    public record NullCalmC2S() implements CustomPayload {
        public static final Id<NullCalmC2S> ID = id("null_calm_c2s");
        public static final PacketCodec<RegistryByteBuf, NullCalmC2S> CODEC = PacketCodec.unit(new NullCalmC2S());
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** The J keybind: toggles a defensive ring formation for the sender's Nulls (not the herald). */
    public record NullFormationC2S() implements CustomPayload {
        public static final Id<NullFormationC2S> ID = id("null_formation_c2s");
        public static final PacketCodec<RegistryByteBuf, NullFormationC2S> CODEC = PacketCodec.unit(new NullFormationC2S());
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Full config as JSON. */
    public record ConfigSnapshotS2C(String json) implements CustomPayload {
        public static final Id<ConfigSnapshotS2C> ID = id("config_snapshot_s2c");
        public static final PacketCodec<RegistryByteBuf, ConfigSnapshotS2C> CODEC =
                PacketCodec.tuple(PacketCodecs.string(MAX), ConfigSnapshotS2C::json, ConfigSnapshotS2C::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    /** Set one value. path e.g. "features.unstable.orbital_nuke" or "settings.ward_sword.cooldown". */
    public record ConfigUpdateC2S(String path, String valueJson) implements CustomPayload {
        public static final Id<ConfigUpdateC2S> ID = id("config_update_c2s");
        public static final PacketCodec<RegistryByteBuf, ConfigUpdateC2S> CODEC = PacketCodec.tuple(
                PacketCodecs.string(256), ConfigUpdateC2S::path,
                PacketCodecs.string(8192), ConfigUpdateC2S::valueJson, ConfigUpdateC2S::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }
}
