package dev.anysmp.server.net;

import dev.anysmp.Protocol;
import dev.anysmp.net.Payloads;
import dev.anysmp.server.auth.OwnerAuth;
import dev.anysmp.server.config.ConfigStore;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AdminChannel {
    private static final Logger LOG = LoggerFactory.getLogger("anysmp/net");
    private AdminChannel() {}

    public static void register(ConfigStore config, OwnerAuth auth) {
        ServerPlayNetworking.registerGlobalReceiver(Payloads.HandshakeC2S.ID, (payload, ctx) -> {
            ServerPlayerEntity p = ctx.player();
            if (!auth.isOwner(p)) {
                LOG.warn("Non-owner {} attempted admin handshake", p.getUuid());
                ServerPlayNetworking.send(p, new Payloads.HandshakeS2C(false, "Not an owner"));
                return;
            }
            if (payload.protocolVersion() != Protocol.VERSION) {
                ServerPlayNetworking.send(p, new Payloads.HandshakeS2C(false, "Protocol mismatch, server=" + Protocol.VERSION));
                return;
            }
            ServerPlayNetworking.send(p, new Payloads.HandshakeS2C(true, "ok"));
            ServerPlayNetworking.send(p, new Payloads.ConfigSnapshotS2C(config.snapshotJson()));
        });

        ServerPlayNetworking.registerGlobalReceiver(Payloads.ConfigUpdateC2S.ID, (payload, ctx) -> {
            ServerPlayerEntity p = ctx.player();
            if (!auth.isOwner(p)) { LOG.warn("Rejected config update from non-owner {}", p.getUuid()); return; }
            String err = config.applyUpdate(payload.path(), payload.valueJson());
            if (err != null) LOG.warn("Rejected config update '{}': {}", payload.path(), err);
            ServerPlayNetworking.send(p, new Payloads.ConfigSnapshotS2C(config.snapshotJson()));
        });
    }
}
