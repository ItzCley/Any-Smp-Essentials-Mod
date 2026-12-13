package dev.anysmp.server.auth;

import dev.anysmp.server.config.ConfigStore;
import net.minecraft.server.network.ServerPlayerEntity;

/** The only authority for "is this player the owner". Checked server-side on every admin packet. */
public final class OwnerAuth {
    private final ConfigStore config;
    public OwnerAuth(ConfigStore config) { this.config = config; }

    public boolean isOwner(ServerPlayerEntity p) {
        return config.owners().contains(p.getUuid().toString());
    }
}
