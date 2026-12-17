package dev.anysmp.server.abyss;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.NetherPortalBlock;
import net.minecraft.item.BlockItem;
import net.minecraft.item.BucketItem;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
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

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The Abyss: a dark dimension that lies under the overworld's bedrock (data/anysmp/dimension/abyss.json). Fall through a
 * hole in the overworld bedrock and you land in it; /anysmp abyss and /anysmp abyss leave do the same by command.
 */
public final class Abyss {
    private Abyss() {}

    public static final RegistryKey<World> KEY = RegistryKey.of(RegistryKeys.WORLD, Identifier.of("anysmp", "abyss"));
    /** The old world: below the hole in the library floor, with the terrain of the old days and bare tree trunks. */
    public static final RegistryKey<World> OLD_KEY = RegistryKey.of(RegistryKeys.WORLD, Identifier.of("anysmp", "old_world"));

    /** Floor of the library in the Abyss (it is built around x=0, z=0 and exists once, nowhere else). */
    static final int LIB_Y = 96;
    /** Floor of the portal chamber in the overworld: right on top of the bedrock at x=0, z=0. */
    static final int OW_Y = -59;

    private static final Box OW_PORTAL = new Box(-1, OW_Y, 0.3, 1, OW_Y + 3, 0.7);            // the portal blocks in the overworld chamber
    private static final Box LIB_PORTAL = new Box(-1, LIB_Y, -8.7, 1, LIB_Y + 3, -8.3);       // the portal blocks in the library
    private static final Map<UUID, Boolean> HIDDEN = new HashMap<>();
    private static boolean built = false;

    public static void register() {
        AbyssFeatures.register();
        ServerLifecycleEvents.SERVER_STARTED.register(server -> { built = false; ensureBuilt(server); });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { built = false; HIDDEN.clear(); });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
                ServerWorld w = (ServerWorld) p.getEntityWorld();
                boolean inAbyss = w.getRegistryKey() == KEY;

                // coordinates and direction are hidden (the F3 screen goes into its reduced mode) while a player is in the Abyss
                boolean was = HIDDEN.getOrDefault(p.getUuid(), false);
                if (inAbyss != was || (inAbyss && server.getTicks() % 100 == 0)) {
                    p.networkHandler.sendPacket(new EntityStatusS2CPacket(p, (byte) (inAbyss ? 22 : 23)));
                    HIDDEN.put(p.getUuid(), inAbyss);
                }

                // the two portals: stepping into one takes you straight to the other, before the vanilla portal can do anything
                if (p.isSpectator()) continue;
                if (w.getRegistryKey() == World.OVERWORLD && OW_PORTAL.intersects(p.getBoundingBox())) toLibrary(server, p);
                else if (inAbyss && LIB_PORTAL.intersects(p.getBoundingBox())) toChamber(server, p);

                // the hole in the library floor: fall out of the bottom of the Abyss and you come out above the old world
                if (inAbyss && p.getY() < -2 && !p.isSpectator()) { toOldWorld(server, p); continue; }
                // and falling out of the bottom of the old world drops you back into the library
                if (w.getRegistryKey() == OLD_KEY && p.getY() < w.getBottomY() - 6 && !p.isSpectator()) { backToLibrary(server, p); continue; }

                // anyone who falls out of the bottom of the overworld ends up in the Abyss instead of the void
                if (server.getTicks() % 5 == 0 && w.getRegistryKey() == World.OVERWORLD && p.getY() < w.getBottomY() - 6) enter(server, p);
            }
        });

        // nothing can be mined or built down there (creative players can, so the place can still be edited)
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, be) -> !(world.getRegistryKey() == KEY && !player.isCreative()));
        AttackBlockCallback.EVENT.register((player, world, hand, pos, dir) -> world.getRegistryKey() == KEY && !player.isCreative() ? ActionResult.FAIL : ActionResult.PASS);
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (world.getRegistryKey() != KEY || player.isCreative()) return ActionResult.PASS;
            ItemStack st = player.getStackInHand(hand);
            if (st.getItem() instanceof BlockItem || st.getItem() instanceof BucketItem) { deny(player); return ActionResult.FAIL; }
            return ActionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.getRegistryKey() != KEY || player.isCreative()) return ActionResult.PASS;
            if (player.getStackInHand(hand).getItem() instanceof BucketItem) { deny(player); return ActionResult.FAIL; }
            return ActionResult.PASS;
        });
    }

    private static void deny(net.minecraft.entity.player.PlayerEntity p) {
        p.sendMessage(Text.literal("The Abyss does not allow it."), true);
    }

    // ---------- the portal pair ----------

    private static void toLibrary(MinecraftServer server, ServerPlayerEntity p) {
        ServerWorld abyss = server.getWorld(KEY);
        if (abyss == null) return;
        ensureBuilt(server);
        p.teleport(abyss, 0.0, LIB_Y, -7.0, Set.of(), 0f, 0f, true); // in front of the library portal, facing into the room
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 120, 0));
    }

    private static void toChamber(MinecraftServer server, ServerPlayerEntity p) {
        ServerWorld ow = server.getOverworld();
        ensureBuilt(server);
        p.teleport(ow, 0.0, OW_Y, 2.0, Set.of(), 0f, 0f, true);
    }

    /** Falling out of the library hole: you appear high above the old world, at the same x and z, and float down gently. */
    private static void toOldWorld(MinecraftServer server, ServerPlayerEntity p) {
        ServerWorld old = server.getWorld(OLD_KEY);
        if (old == null) { backToLibrary(server, p); p.sendMessage(Text.literal("The old world did not load on this server."), false); return; }
        int x = (int) Math.floor(p.getX()), z = (int) Math.floor(p.getZ());
        old.getChunk(x >> 4, z >> 4);
        int top = 63;
        for (int y = 318; y > old.getBottomY() + 4; y--) if (!old.getBlockState(new BlockPos(x, y, z)).isAir()) { top = Math.max(top, y); break; }
        p.teleport(old, x + 0.5, top + 45, z + 0.5, Set.of(), p.getYaw(), p.getPitch(), true);
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 500, 0)); // no fall damage on the way down
    }

    private static void backToLibrary(MinecraftServer server, ServerPlayerEntity p) {
        ServerWorld abyss = server.getWorld(KEY);
        if (abyss == null) return;
        ensureBuilt(server);
        p.teleport(abyss, 0.5, LIB_Y, 4.5, Set.of(), 0f, 0f, true); // next to the hole
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 120, 0));
    }

    /** A 3x3 shaft from the library floor all the way through the bedrock at the bottom, with a ring of crying obsidian around the rim. */
    private static void carveHole(ServerWorld w) {
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) for (int y = LIB_Y - 1; y >= 0; y--) put(w, x, y, z, Blocks.AIR.getDefaultState());
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) if (Math.max(Math.abs(x), Math.abs(z)) == 2) put(w, x, LIB_Y - 1, z, Blocks.CRYING_OBSIDIAN.getDefaultState());
    }

    /** Builds the overworld portal chamber and the library once (they are recognised by their obsidian frames). */
    public static void ensureBuilt(MinecraftServer server) {
        if (built) return;
        built = true;
        ServerWorld ow = server.getOverworld();
        for (int cx = -1; cx <= 0; cx++) for (int cz = -1; cz <= 0; cz++) ow.getChunk(cx, cz);
        if (!ow.getBlockState(new BlockPos(-2, OW_Y, 0)).isOf(Blocks.OBSIDIAN)) buildChamber(ow);
        ServerWorld abyss = server.getWorld(KEY);
        if (abyss != null) {
            for (int cx = -2; cx <= 1; cx++) for (int cz = -2; cz <= 1; cz++) abyss.getChunk(cx, cz);
            if (!abyss.getBlockState(new BlockPos(-2, LIB_Y, -9)).isOf(Blocks.OBSIDIAN)) buildLibrary(abyss);
            if (!abyss.getBlockState(new BlockPos(0, LIB_Y - 1, 0)).isAir()) carveHole(abyss); // also for libraries built before the hole existed
        }
    }

    private static void put(ServerWorld w, int x, int y, int z, BlockState s) { w.setBlockState(new BlockPos(x, y, z), s, Block.NOTIFY_LISTENERS); }
    private static BlockState portalX() { return Blocks.NETHER_PORTAL.getDefaultState().with(NetherPortalBlock.AXIS, Direction.Axis.X); }

    /** A portal frame standing across the x axis: 4 wide, 5 tall, interior x=-1..0, y0..y0+2, at the given z. */
    private static void portalFrame(ServerWorld w, int y0, int z) {
        BlockState ob = Blocks.OBSIDIAN.getDefaultState();
        for (int x = -1; x <= 0; x++) { put(w, x, y0 - 1, z, ob); put(w, x, y0 + 3, z, ob); }
        for (int y = y0; y <= y0 + 2; y++) { put(w, -2, y, z, ob); put(w, 1, y, z, ob); }
        for (int x = -1; x <= 0; x++) for (int y = y0; y <= y0 + 2; y++) put(w, x, y, z, portalX());
    }

    /** Overworld: a small sealed crypt on top of the bedrock at 0,0 with a portal that leads down to the library. */
    private static void buildChamber(ServerWorld w) {
        Random r = new Random(7);
        BlockState deep = Blocks.DEEPSLATE_BRICKS.getDefaultState(), floor = Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState(), air = Blocks.AIR.getDefaultState();
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            boolean wall = Math.abs(x) == 5 || Math.abs(z) == 5;
            put(w, x, OW_Y - 1, z, floor);
            for (int y = OW_Y; y <= OW_Y + 4; y++) put(w, x, y, z, wall ? (r.nextInt(6) == 0 ? Blocks.CRACKED_DEEPSLATE_BRICKS.getDefaultState() : deep) : air);
            put(w, x, OW_Y + 5, z, deep);
        }
        portalFrame(w, OW_Y, 0);
        put(w, -4, OW_Y, 4, Blocks.SOUL_LANTERN.getDefaultState());
        put(w, 4, OW_Y, 4, Blocks.SOUL_LANTERN.getDefaultState());
        put(w, -4, OW_Y, -4, Blocks.BONE_BLOCK.getDefaultState());
        put(w, 3, OW_Y, -3, Blocks.BONE_BLOCK.getDefaultState());
        put(w, -4, OW_Y + 4, 4, Blocks.COBWEB.getDefaultState());
        put(w, 4, OW_Y + 4, -4, Blocks.COBWEB.getDefaultState());
    }

    /** Abyss: the library. 21 x 21, one door in the south wall, bookshelves everywhere, a portal up in the north wall. */
    private static void buildLibrary(ServerWorld w) {
        Random r = new Random(11);
        final int y0 = LIB_Y;
        BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState(), cracked = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.getDefaultState();
        BlockState air = Blocks.AIR.getDefaultState(), shelf = Blocks.BOOKSHELF.getDefaultState();
        for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++) {
            boolean wall = Math.abs(x) == 10 || Math.abs(z) == 10;
            foundation(w, x, z, y0 - 1);
            put(w, x, y0 - 1, z, brick);
            for (int y = y0; y <= y0 + 11; y++) put(w, x, y, z, wall ? (r.nextInt(5) == 0 ? cracked : brick) : air);
            put(w, x, y0 + 12, z, brick);
        }
        // the door and a short path out of the mountain
        for (int x = -1; x <= 0; x++) for (int y = y0; y <= y0 + 3; y++) put(w, x, y, 10, air);
        for (int z = 11; z <= 18; z++) for (int x = -2; x <= 1; x++) {
            foundation(w, x, z, y0 - 1);
            put(w, x, y0 - 1, z, brick);
            for (int y = y0; y <= y0 + 3; y++) put(w, x, y, z, air);
        }
        // bookshelves: along the east and west walls, and two double rows with a gap to cross through
        for (int z = -8; z <= 8; z++) for (int y = y0; y <= y0 + 4; y++) { put(w, -9, y, z, shelf); put(w, 9, y, z, shelf); }
        for (int z = -6; z <= 6; z++) {
            if (z >= -1 && z <= 1) continue;
            for (int y = y0; y <= y0 + 3; y++) { put(w, -4, y, z, shelf); put(w, 4, y, z, shelf); put(w, -5, y, z, shelf); put(w, 5, y, z, shelf); }
        }
        // reading lecterns near the portal, dim lanterns hanging from the roof, cobwebs in the corners
        put(w, -3, y0, -6, Blocks.LECTERN.getDefaultState());
        put(w, 3, y0, -6, Blocks.LECTERN.getDefaultState());
        BlockState lantern = Blocks.SOUL_LANTERN.getDefaultState().with(Properties.HANGING, true);
        for (int x : new int[]{-7, 0, 7}) for (int z : new int[]{-6, 0, 6}) put(w, x, y0 + 11, z, lantern);
        for (int sx = -9; sx <= 9; sx += 18) for (int sz = -9; sz <= 9; sz += 18) { put(w, sx, y0 + 11, sz, Blocks.COBWEB.getDefaultState()); put(w, sx, y0 + 10, sz, Blocks.COBWEB.getDefaultState()); }
        portalFrame(w, y0, -9); // the portal up, against the north wall
    }

    /** Fills blackstone downward from y until it reaches solid ground (at most 60 blocks), so nothing floats. */
    private static void foundation(ServerWorld w, int x, int z, int y) {
        for (int yy = y - 1; yy > y - 60 && yy > 8; yy--) {
            BlockPos at = new BlockPos(x, yy, z);
            if (!w.getBlockState(at).isAir()) return;
            w.setBlockState(at, Blocks.BLACKSTONE.getDefaultState(), Block.NOTIFY_LISTENERS);
        }
    }

    /** /anysmp real_coords: the true position and direction, since the F3 screen shows nothing down there. */
    public static String realCoords(ServerPlayerEntity p) {
        Direction d = p.getHorizontalFacing();
        String face = switch (d) {
            case NORTH -> "north (towards -Z)";
            case SOUTH -> "south (towards +Z)";
            case EAST -> "east (towards +X)";
            default -> "west (towards -X)";
        };
        return String.format(java.util.Locale.ROOT, "X %.1f   Y %.1f   Z %.1f  ·  facing %s  ·  %s", p.getX(), p.getY(), p.getZ(), face,
            p.getEntityWorld().getRegistryKey().getValue());
    }

    /** True once the dimension has loaded (it is missing when the datapack failed to load). */
    public static boolean available(MinecraftServer server) { return server.getWorld(KEY) != null; }

    public static boolean enter(MinecraftServer server, ServerPlayerEntity p) {
        ServerWorld abyss = server.getWorld(KEY);
        if (abyss == null) { p.sendMessage(Text.literal("The Abyss did not load on this server."), false); return false; }
        int x = (int) Math.floor(p.getX()), z = (int) Math.floor(p.getZ());
        abyss.getChunk(x >> 4, z >> 4);
        int y = -1;
        for (int yy = 250; yy > 100; yy--) if (abyss.getBlockState(new BlockPos(x, yy, z)).isAir()) { y = yy; break; } // just under the roof, straight below where you fell
        if (y < 0) y = standY(abyss, x, z, 205, 10);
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
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 400, 0)); // the Abyss is a long way down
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
