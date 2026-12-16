package dev.anysmp.server.abyss;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.Set;

/**
 * The Abyss: a dark dimension that lies under the overworld's bedrock (data/anysmp/dimension/abyss.json). Fall through a
 * hole in the overworld bedrock and you land in it; /anysmp abyss and /anysmp abyss leave do the same by command.
 */
public final class Abyss {
    private Abyss() {}

    public static final RegistryKey<World> KEY = RegistryKey.of(RegistryKeys.WORLD, Identifier.of("anysmp", "abyss"));

    public static void register() {
        AbyssFeatures.register();
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTicks() % 5 != 0) return;
            // anyone who falls out of the bottom of the overworld ends up in the Abyss instead of the void
            for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
                ServerWorld w = (ServerWorld) p.getEntityWorld();
                if (w.getRegistryKey() == World.OVERWORLD && !p.isSpectator() && p.getY() < w.getBottomY() - 6) enter(server, p);
            }
        });
    }

    /** True once the dimension has loaded (it is missing when the datapack failed to load). */
    public static boolean available(MinecraftServer server) { return server.getWorld(KEY) != null; }

    public static boolean enter(MinecraftServer server, ServerPlayerEntity p) {
        ServerWorld abyss = server.getWorld(KEY);
        if (abyss == null) { p.sendMessage(Text.literal("The Abyss did not load on this server."), false); return false; }
        int x = (int) Math.floor(p.getX()), z = (int) Math.floor(p.getZ());
        int y = standY(abyss, x, z, 205, 10);
        if (y < 0) { // solid all the way, or nothing to stand on: carve out a small ledge
            y = 120;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                abyss.setBlockState(new BlockPos(x + dx, y - 1, z + dz), Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState());
                abyss.setBlockState(new BlockPos(x + dx, y, z + dz), Blocks.AIR.getDefaultState());
                abyss.setBlockState(new BlockPos(x + dx, y + 1, z + dz), Blocks.AIR.getDefaultState());
            }
        }
        p.teleport(abyss, x + 0.5, y, z + 0.5, Set.of(), p.getYaw(), p.getPitch(), true);
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 160, 0));
        p.sendMessage(Text.literal("You fell through the bedrock into the Abyss."), true);
        return true;
    }

    public static boolean leave(MinecraftServer server, ServerPlayerEntity p) {
        ServerWorld ow = server.getOverworld();
        int x = (int) Math.floor(p.getX()), z = (int) Math.floor(p.getZ());
        int y = standY(ow, x, z, 318, ow.getBottomY() + 8);
        if (y < 0) y = 80;
        p.teleport(ow, x + 0.5, y, z + 0.5, Set.of(), p.getYaw(), p.getPitch(), true);
        p.sendMessage(Text.literal("You climbed back out."), true);
        return true;
    }

    /** First y going down from fromY with two free blocks above a solid one, or -1. Loads the chunk on the way. */
    private static int standY(ServerWorld w, int x, int z, int fromY, int toY) {
        w.getChunk(x >> 4, z >> 4);
        for (int y = fromY; y > toY; y--) {
            BlockPos at = new BlockPos(x, y, z);
            if (!w.getBlockState(at.down()).isAir() && w.getBlockState(at).isAir() && w.getBlockState(at.up()).isAir()) return y;
        }
        return -1;
    }
}
