package dev.anysmp.server.abyss;

import com.mojang.serialization.Codec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.util.FeatureContext;

/**
 * The creepy things the Abyss is decorated with. They are registered here and switched on by the worldgen json in
 * data/anysmp/worldgen (configured_feature + placed_feature + the abyss biome). Everything sits at most about 12 blocks
 * from the middle of its chunk, so it never reaches a chunk that is not ready yet.
 */
public final class AbyssFeatures {
    private AbyssFeatures() {}

    /** The Abyss is 256 blocks tall, from y=0 (bedrock floor) to y=255 (bedrock roof). */
    static final int MIN_Y = 0, MAX_Y = 255;

    public static void register() {
        reg("bedrock_stalactite", new Stalactite(DefaultFeatureConfig.CODEC));
        reg("obelisk", new Obelisk(DefaultFeatureConfig.CODEC));
        reg("crypt", new Crypt(DefaultFeatureConfig.CODEC));
        reg("altar", new Altar(DefaultFeatureConfig.CODEC));
        reg("dead_trunk", new DeadTrunk(DefaultFeatureConfig.CODEC));
    }

    private static void reg(String id, Feature<DefaultFeatureConfig> f) {
        Registry.register(Registries.FEATURE, Identifier.of("anysmp", id), f);
    }

    // ---------- helpers ----------

    private static void set(StructureWorldAccess w, int x, int y, int z, BlockState s) {
        if (y < MIN_Y + 5 || y > MAX_Y - 5) return; // never touch the bedrock floor and roof
        w.setBlockState(new BlockPos(x, y, z), s, Block.NOTIFY_LISTENERS);
    }

    private static boolean air(StructureWorldAccess w, int x, int y, int z) {
        return w.getBlockState(new BlockPos(x, y, z)).isAir();
    }

    /** The first spot going down from startY where there is air above a solid block: the y to stand (and build) on, or -1. */
    private static int floorY(StructureWorldAccess w, int x, int z, int startY) {
        for (int y = Math.min(startY, MAX_Y - 12); y > MIN_Y + 8; y--) {
            if (air(w, x, y, z) && !air(w, x, y - 1, z)) return y;
        }
        return -1;
    }

    private static int cx(BlockPos o) { return (o.getX() & ~15) + 8; }
    private static int cz(BlockPos o) { return (o.getZ() & ~15) + 8; }

    private static BlockState bricks(Random r) {
        return r.nextInt(5) == 0 ? Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.getDefaultState()
            : r.nextInt(14) == 0 ? Blocks.GILDED_BLACKSTONE.getDefaultState()
            : Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState();
    }

    // ---------- the giant bedrock stalactite hanging from the roof ----------

    static final class Stalactite extends Feature<DefaultFeatureConfig> {
        Stalactite(Codec<DefaultFeatureConfig> codec) { super(codec); }

        @Override
        public boolean generate(FeatureContext<DefaultFeatureConfig> ctx) {
            StructureWorldAccess w = ctx.getWorld();
            Random r = ctx.getRandom();
            int cx = cx(ctx.getOrigin()), cz = cz(ctx.getOrigin());
            // the underside of the roof above this spot: first air going down from the top
            int top = -1;
            for (int y = MAX_Y - 6; y > 90; y--) if (air(w, cx, y, cz)) { top = y + 1; break; }
            if (top < 0) return false;
            int radius = 7 + r.nextInt(6);            // 7 to 12 blocks wide at the roof
            int length = 38 + r.nextInt(46);          // 38 to 83 blocks long
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz) / radius;
                    if (d >= 1.0) continue;
                    int depth = (int) (length * Math.pow(1.0 - d, 1.15)) + r.nextInt(3); // a jagged cone
                    for (int y = top; y > top - depth && y > MIN_Y + 8; y--) set(w, cx + dx, y, cz + dz, Blocks.BEDROCK.getDefaultState());
                }
            }
            // a cluster of small bedrock teeth around it
            int teeth = 4 + r.nextInt(5);
            for (int i = 0; i < teeth; i++) {
                int tx = cx + r.nextInt(25) - 12, tz = cz + r.nextInt(25) - 12;
                int tr = 1 + r.nextInt(3), tl = 6 + r.nextInt(16);
                for (int dx = -tr; dx <= tr; dx++) for (int dz = -tr; dz <= tr; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz) / (tr + 0.5);
                    if (d >= 1.0) continue;
                    int depth = (int) (tl * (1.0 - d));
                    for (int y = top; y > top - depth; y--) set(w, tx + dx, y, tz + dz, Blocks.BEDROCK.getDefaultState());
                }
            }
            return true;
        }
    }

    // ---------- a broken obelisk with a skull on top ----------

    static final class Obelisk extends Feature<DefaultFeatureConfig> {
        Obelisk(Codec<DefaultFeatureConfig> codec) { super(codec); }

        @Override
        public boolean generate(FeatureContext<DefaultFeatureConfig> ctx) {
            StructureWorldAccess w = ctx.getWorld();
            Random r = ctx.getRandom();
            int x = cx(ctx.getOrigin()) + r.nextInt(7) - 3, z = cz(ctx.getOrigin()) + r.nextInt(7) - 3;
            int y0 = floorY(w, x, z, ctx.getOrigin().getY());
            if (y0 < 0) return false;
            int height = 10 + r.nextInt(14);
            // a wide base that sinks into the ground
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
                for (int y = y0 - 3; y <= y0; y++) set(w, x + dx, y, z + dz, bricks(r));
                if (Math.abs(dx) < 2 && Math.abs(dz) < 2) set(w, x + dx, y0 + 1, z + dz, bricks(r));
            }
            for (int i = 0; i < height; i++) set(w, x, y0 + 2 + i, z, bricks(r)); // the shaft
            for (int i = 0; i < 3; i++) { // iron bars around the middle, like a cage
                int y = y0 + 2 + height / 2 + i;
                set(w, x + 1, y, z, Blocks.IRON_BARS.getDefaultState()); set(w, x - 1, y, z, Blocks.IRON_BARS.getDefaultState());
                set(w, x, y, z + 1, Blocks.IRON_BARS.getDefaultState()); set(w, x, y, z - 1, Blocks.IRON_BARS.getDefaultState());
            }
            set(w, x, y0 + 2 + height, z, Blocks.WITHER_SKELETON_SKULL.getDefaultState());
            set(w, x + 2, y0 + 1, z + 2, Blocks.SOUL_LANTERN.getDefaultState()); // the only light
            set(w, x - 2, y0 + 1, z - 2, Blocks.SOUL_LANTERN.getDefaultState());
            return true;
        }
    }

    // ---------- a sealed crypt with a sarcophagus ----------

    static final class Crypt extends Feature<DefaultFeatureConfig> {
        Crypt(Codec<DefaultFeatureConfig> codec) { super(codec); }

        @Override
        public boolean generate(FeatureContext<DefaultFeatureConfig> ctx) {
            StructureWorldAccess w = ctx.getWorld();
            Random r = ctx.getRandom();
            int x = cx(ctx.getOrigin()), z = cz(ctx.getOrigin());
            int y0 = floorY(w, x, z, ctx.getOrigin().getY());
            if (y0 < 0) return false;
            int door = r.nextInt(4);
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    boolean edge = Math.abs(dx) == 4 || Math.abs(dz) == 4;
                    for (int y = y0 - 5; y < y0; y++) if (air(w, x + dx, y, z + dz)) set(w, x + dx, y, z + dz, bricks(r)); // foundation
                    set(w, x + dx, y0 - 1, z + dz, bricks(r));                                                    // floor
                    for (int y = y0; y <= y0 + 3; y++) set(w, x + dx, y, z + dz, edge ? bricks(r) : Blocks.AIR.getDefaultState());
                    set(w, x + dx, y0 + 4, z + dz, bricks(r));                                                    // roof
                }
            }
            // the doorway
            int ddx = door == 0 ? 4 : door == 1 ? -4 : 0, ddz = door == 2 ? 4 : door == 3 ? -4 : 0;
            set(w, x + ddx, y0, z + ddz, Blocks.AIR.getDefaultState());
            set(w, x + ddx, y0 + 1, z + ddz, Blocks.AIR.getDefaultState());
            // the sarcophagus: three slabs, a skull at the head, bones around it
            for (int dx = -1; dx <= 1; dx++) set(w, x + dx, y0, z, Blocks.BLACKSTONE_SLAB.getDefaultState());
            set(w, x + 1, y0 + 1, z, Blocks.SKELETON_SKULL.getDefaultState());
            set(w, x, y0, z + 2, Blocks.BONE_BLOCK.getDefaultState());
            set(w, x - 2, y0, z - 2, Blocks.BONE_BLOCK.getDefaultState());
            set(w, x + 2, y0, z - 1, Blocks.BONE_BLOCK.getDefaultState());
            // one dim light and cobwebs in the corners
            set(w, x - 3, y0, z + 3, Blocks.SOUL_LANTERN.getDefaultState());
            for (int sx = -3; sx <= 3; sx += 6) for (int sz = -3; sz <= 3; sz += 6) set(w, x + sx, y0 + 3, z + sz, Blocks.COBWEB.getDefaultState());
            return true;
        }
    }

    // ---------- a ring of skulls around a soul fire ----------

    static final class Altar extends Feature<DefaultFeatureConfig> {
        Altar(Codec<DefaultFeatureConfig> codec) { super(codec); }

        @Override
        public boolean generate(FeatureContext<DefaultFeatureConfig> ctx) {
            StructureWorldAccess w = ctx.getWorld();
            Random r = ctx.getRandom();
            int x = cx(ctx.getOrigin()), z = cz(ctx.getOrigin());
            int y0 = floorY(w, x, z, ctx.getOrigin().getY());
            if (y0 < 0) return false;
            for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > 4.7) continue;
                set(w, x + dx, y0 - 1, z + dz, d < 2.2 ? Blocks.SOUL_SAND.getDefaultState() : bricks(r));
                for (int y = y0; y <= y0 + 3; y++) if (!air(w, x + dx, y, z + dz)) set(w, x + dx, y, z + dz, Blocks.AIR.getDefaultState());
                if (d > 3.2 && r.nextInt(4) == 0) set(w, x + dx, y0, z + dz, Blocks.BONE_BLOCK.getDefaultState());
            }
            set(w, x, y0, z, Blocks.SOUL_CAMPFIRE.getDefaultState());
            for (int i = 0; i < 8; i++) { // eight short pillars, each with a skull
                double a = i * Math.PI / 4;
                int px = x + (int) Math.round(Math.cos(a) * 4), pz = z + (int) Math.round(Math.sin(a) * 4);
                set(w, px, y0, pz, Blocks.BLACKSTONE_WALL.getDefaultState());
                set(w, px, y0 + 1, pz, Blocks.BLACKSTONE_WALL.getDefaultState());
                set(w, px, y0 + 2, pz, i % 2 == 0 ? Blocks.SKELETON_SKULL.getDefaultState() : Blocks.WITHER_SKELETON_SKULL.getDefaultState());
            }
            return true;
        }
    }

    // ---------- the old world: bare oak trunks standing in the grass, no leaves ----------

    static final class DeadTrunk extends Feature<DefaultFeatureConfig> {
        DeadTrunk(Codec<DefaultFeatureConfig> codec) { super(codec); }

        @Override
        public boolean generate(FeatureContext<DefaultFeatureConfig> ctx) {
            StructureWorldAccess w = ctx.getWorld();
            Random r = ctx.getRandom();
            BlockPos o = ctx.getOrigin();
            BlockState below = w.getBlockState(o.down());
            if (!w.getBlockState(o).isAir() || !(below.isOf(Blocks.GRASS_BLOCK) || below.isOf(Blocks.DIRT) || below.isOf(Blocks.SAND))) return false;
            int h = 4 + r.nextInt(6);
            for (int i = 0; i < h; i++) {
                BlockPos at = o.up(i);
                if (!w.getBlockState(at).isAir()) break;
                w.setBlockState(at, Blocks.OAK_LOG.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
            return true;
        }
    }
}
