package dev.anysmp.server.bot;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * A small A* over the block grid for a bot that is stuck: walks on solid ground, steps up one block (jump), drops down at most two,
 * opens doors and gates, and avoids lava, fire, cactus, water and fences. Cheap enough to run once in a while.
 * A cell is "standable" when the bot's feet and head cells are free and there is a full block below.
 */
final class PathFinder {
    private PathFinder() {}

    private static final class Node {
        final int x, y, z;
        double g, f;
        Node parent;
        Node(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
    }

    /** A cell the bot can be in and move through: no solid block (low things like carpet are fine), no fluid, nothing that hurts. */
    private static boolean passable(ServerWorld w, BlockPos.Mutable m, int x, int y, int z) {
        if (w.isOutOfHeightLimit(y)) return false;
        BlockState st = w.getBlockState(m.set(x, y, z));
        if (st.getBlock() instanceof DoorBlock && !st.isOf(Blocks.IRON_DOOR)) return true; // the bot opens it
        if (st.getBlock() instanceof FenceGateBlock) return true;
        if (!st.getFluidState().isEmpty()) return false; // no swimming routes, and never lava
        if (st.isOf(Blocks.FIRE) || st.isOf(Blocks.SOUL_FIRE) || st.isOf(Blocks.CACTUS) || st.isOf(Blocks.SWEET_BERRY_BUSH)
            || st.isOf(Blocks.COBWEB) || st.isOf(Blocks.POWDER_SNOW) || st.isOf(Blocks.WITHER_ROSE) || st.isOf(Blocks.MAGMA_BLOCK)) return false;
        VoxelShape shape = st.getCollisionShape(w, m);
        return shape.isEmpty() || shape.getMax(Direction.Axis.Y) <= 0.5; // carpet, snow layers, slabs from the top side
    }

    /** A block to stand on: solid, not a fence (1.5 high), nothing that burns or stings. */
    private static boolean supported(ServerWorld w, BlockPos.Mutable m, int x, int y, int z) {
        if (w.isOutOfHeightLimit(y)) return false;
        BlockState st = w.getBlockState(m.set(x, y, z));
        if (st.isOf(Blocks.MAGMA_BLOCK) || st.isOf(Blocks.CACTUS) || st.isOf(Blocks.CAMPFIRE) || st.isOf(Blocks.SOUL_CAMPFIRE)) return false;
        VoxelShape shape = st.getCollisionShape(w, m);
        return !shape.isEmpty() && shape.getMax(Direction.Axis.Y) <= 1.001;
    }

    private static boolean standable(ServerWorld w, BlockPos.Mutable m, int x, int y, int z) {
        return passable(w, m, x, y, z) && passable(w, m, x, y + 1, z) && supported(w, m, x, y - 1, z);
    }

    private static double heuristic(int x, int y, int z, int gx, int gy, int gz) {
        double dx = Math.abs(x - gx), dz = Math.abs(z - gz);
        return Math.max(dx, dz) + 0.41 * Math.min(dx, dz) + Math.abs(y - gy) * 0.5;
    }

    /**
     * Cells from start to goal (start included). If the goal cannot be reached inside the search limit it returns the path to the explored
     * cell nearest the goal (so a bot still gets round the obstacle), or null when that would not move it anywhere.
     */
    static List<BlockPos> find(ServerWorld w, BlockPos start, BlockPos goal, int maxNodes) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        Map<Long, Node> seen = new HashMap<>();
        Node s0 = new Node(start.getX(), start.getY(), start.getZ());
        s0.g = 0; s0.f = heuristic(s0.x, s0.y, s0.z, goal.getX(), goal.getY(), goal.getZ());
        open.add(s0);
        seen.put(start.asLong(), s0);
        Node best = s0;
        double bestH = s0.f;
        int expanded = 0;
        final int range = 28; // never search further than this from the start
        final int[][] dirs = { {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1} };
        while (!open.isEmpty() && expanded++ < maxNodes) {
            Node cur = open.poll();
            double h = heuristic(cur.x, cur.y, cur.z, goal.getX(), goal.getY(), goal.getZ());
            if (h < bestH) { bestH = h; best = cur; }
            if (Math.abs(cur.x - goal.getX()) <= 0 && Math.abs(cur.z - goal.getZ()) <= 0 && Math.abs(cur.y - goal.getY()) <= 1) { best = cur; break; }
            for (int[] d : dirs) {
                int nx = cur.x + d[0], nz = cur.z + d[1];
                if (Math.abs(nx - start.getX()) > range || Math.abs(nz - start.getZ()) > range) continue;
                boolean diagonal = d[0] != 0 && d[1] != 0;
                if (diagonal) { // no cutting corners through walls
                    if (!passable(w, m, cur.x + d[0], cur.y, cur.z) || !passable(w, m, cur.x + d[0], cur.y + 1, cur.z)
                        || !passable(w, m, cur.x, cur.y, cur.z + d[1]) || !passable(w, m, cur.x, cur.y + 1, cur.z + d[1])) continue;
                }
                int ny; double extra = 0;
                if (standable(w, m, nx, cur.y, nz)) { ny = cur.y; }
                else if (passable(w, m, cur.x, cur.y + 2, cur.z) && standable(w, m, nx, cur.y + 1, nz)) { ny = cur.y + 1; extra = 1.5; } // a jump
                else if (passable(w, m, nx, cur.y, nz) && passable(w, m, nx, cur.y + 1, nz)) { // walk off an edge: a drop of 1 or 2
                    ny = Integer.MIN_VALUE;
                    for (int drop = 1; drop <= 2; drop++) {
                        if (standable(w, m, nx, cur.y - drop, nz)) { ny = cur.y - drop; extra = drop * 1.5; break; }
                    }
                    if (ny == Integer.MIN_VALUE) continue;
                } else continue;
                double step = (diagonal ? 1.41 : 1.0) + extra;
                long key = BlockPos.asLong(nx, ny, nz);
                Node n = seen.get(key);
                double g = cur.g + step;
                if (n == null) {
                    n = new Node(nx, ny, nz);
                    n.g = g; n.parent = cur;
                    n.f = g + heuristic(nx, ny, nz, goal.getX(), goal.getY(), goal.getZ());
                    seen.put(key, n);
                    open.add(n);
                } else if (g < n.g) {
                    open.remove(n);
                    n.g = g; n.parent = cur;
                    n.f = g + heuristic(nx, ny, nz, goal.getX(), goal.getY(), goal.getZ());
                    open.add(n);
                }
            }
        }
        if (best == s0) return null; // nowhere better to go
        List<BlockPos> path = new ArrayList<>();
        for (Node n = best; n != null; n = n.parent) path.add(new BlockPos(n.x, n.y, n.z));
        Collections.reverse(path);
        return path.size() >= 2 ? path : null;
    }
}
