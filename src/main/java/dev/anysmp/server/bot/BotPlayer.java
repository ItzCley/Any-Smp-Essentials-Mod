package dev.anysmp.server.bot;

import com.mojang.authlib.GameProfile;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.common.SyncedClientOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Uuids;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.network.NetworkSide;

import java.util.ArrayDeque;
import java.util.Optional;
import java.util.Set;

/**
 * A real server-side player with no client behind it (no Carpet needed). Everything a human does is done
 * through the same vanilla code paths: ServerPlayerEntity.attack for hits (so criticals and mace smashes are
 * the real thing), the interaction manager for using items and placing blocks, and normal movement physics.
 */
public final class BotPlayer extends ServerPlayerEntity {
    private static final ArrayDeque<BotPlayer> LEAVING = new ArrayDeque<>();

    private float forward, strafe;
    private boolean sneak, sprint, holdUse, holdJump, jumpOnce;
    private boolean leaving;
    /** Set for Nulls: they leave without a chat message. */
    public boolean silent;
    /** Set when the bot died: even a silent one (a Null) then leaves with a "left the game" message. */
    private boolean died;
    /** Knockback is applied by the client in vanilla; a bot has none, so we keep it and apply it ourselves. */
    private Vec3d pendingKnockback;
    /** Edge guard: a bot sneaks and stops at the edge of a drop of 4+ blocks, lava or the void. BotManager turns it off while flying. */
    public volatile boolean edgeSafe = true;
    /** Where its eyes were over the last ticks. A player's screen draws a bot about 3 ticks behind the server. */
    private final ArrayDeque<Vec3d> eyeTrail = new ArrayDeque<>();
    private static final int SEEN_LAG = 3;
    private static final double MAX_REACH = 3.0;

    /** True when the block column at (x, z) is no safe place to step: 3+ blocks of air below, lava, fire, magma, a cactus or the void. */
    private boolean dangerousAt(ServerWorld w, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        int by = (int) Math.floor(getY() - 0.001); // the block we stand on
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int dy = 1; dy <= 2; dy++) { // feet and head level: never walk into lava, fire, cactus, berry bushes or powder snow
            BlockState a = w.getBlockState(pos.set(bx, by + dy, bz));
            if (a.getFluidState().isIn(FluidTags.LAVA) || a.isOf(Blocks.FIRE) || a.isOf(Blocks.SOUL_FIRE) || a.isOf(Blocks.CACTUS)
                || a.isOf(Blocks.SWEET_BERRY_BUSH) || a.isOf(Blocks.POWDER_SNOW) || a.isOf(Blocks.WITHER_ROSE)) return true;
        }
        for (int dy = 0; dy <= 2; dy++) { // careful: only a step down of up to 2 blocks is fine, 3 or more is a real drop
            int y = by - dy;
            if (y < w.getBottomY()) return true;
            BlockState st = w.getBlockState(pos.set(bx, y, bz));
            if (st.getFluidState().isIn(FluidTags.LAVA) || st.isOf(Blocks.MAGMA_BLOCK) || st.isOf(Blocks.CACTUS)
                || st.isOf(Blocks.CAMPFIRE) || st.isOf(Blocks.SOUL_CAMPFIRE) || st.isOf(Blocks.FIRE) || st.isOf(Blocks.SOUL_FIRE)) return true;
            if (st.getFluidState().isIn(FluidTags.WATER)) return false; // water breaks the fall
            if (!st.getCollisionShape(w, pos).isEmpty()) return false;  // something to land on
        }
        return true;
    }

    /** 0 = free to walk, 1 = a dangerous drop is close ahead (sneak), 2 = right at the edge (do not step further). */
    private int edgeState(ServerWorld w, float fwd, float str) {
        if (!edgeSafe || (fwd == 0 && str == 0) || !isOnGround() || isGliding() || hasVehicle()
            || isTouchingWater() || isClimbing() || getAbilities().flying || isSpectator()) return 0;
        double yaw = Math.toRadians(getYaw());
        double dx = -Math.sin(yaw) * fwd + Math.cos(yaw) * str;
        double dz = Math.cos(yaw) * fwd + Math.sin(yaw) * str;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4) return 0;
        dx /= len; dz /= len;
        if (dangerousAt(w, getX() + dx * 0.45, getZ() + dz * 0.45)) return 2;
        return dangerousAt(w, getX() + dx * (isSprinting() ? 1.2 : 0.8), getZ() + dz * (isSprinting() ? 1.2 : 0.8)) ? 1 : 0;
    }

    // ---------- stuck: find a real way round ----------

    private java.util.List<BlockPos> navPath;
    private int navIdx, navTicks, navCd, stuckTicks;
    private net.minecraft.util.math.Vec3d stuckAnchor;
    private float navFwd, navStr;

    /** Stuck detection: it wants to walk but has not moved for a second. Then an A* path round whatever is in the way. */
    private void checkStuck(ServerWorld w, boolean wantsToMove) {
        if (navCd > 0) navCd--;
        if (navPath != null || !wantsToMove) { stuckAnchor = null; stuckTicks = 0; return; }
        net.minecraft.util.math.Vec3d here = new net.minecraft.util.math.Vec3d(getX(), getY(), getZ());
        if (stuckAnchor == null || here.squaredDistanceTo(stuckAnchor) > 0.36) { stuckAnchor = here; stuckTicks = 0; return; }
        if (++stuckTicks < 20 || navCd > 0) return;
        stuckTicks = 0; stuckAnchor = null;
        double yaw = Math.toRadians(getYaw());
        double dx = -Math.sin(yaw) * forward + Math.cos(yaw) * strafe, dz = Math.cos(yaw) * forward + Math.sin(yaw) * strafe;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4) return;
        BlockPos start = BlockPos.ofFloored(getX(), getY() + 0.05, getZ());
        BlockPos goal = BlockPos.ofFloored(getX() + dx / len * 14, getY(), getZ() + dz / len * 14); // where it was heading
        java.util.List<BlockPos> path = PathFinder.find(w, start, goal, 1800);
        if (path == null) { navCd = 60; return; } // boxed in: the old stuck logic (digging) takes over
        navPath = path; navIdx = 1; navTicks = 0;
    }

    /** Follows the path with plain walking inputs (relative to where the bot looks). True while it does. */
    private boolean followPath() {
        if (navPath == null) return false;
        while (navIdx < navPath.size()) {
            BlockPos wp = navPath.get(navIdx);
            double hx = wp.getX() + 0.5 - getX(), hz = wp.getZ() + 0.5 - getZ();
            if (hx * hx + hz * hz < 0.4 * 0.4 && Math.abs(wp.getY() - getY()) < 1.3) navIdx++; else break;
        }
        if (navIdx >= navPath.size() || ++navTicks > 140 || !isOnGround() && navTicks > 100) { navPath = null; navCd = 20; return false; }
        BlockPos wp = navPath.get(navIdx);
        double hx = wp.getX() + 0.5 - getX(), hz = wp.getZ() + 0.5 - getZ();
        double d = Math.sqrt(hx * hx + hz * hz);
        if (d > 6) { navPath = null; navCd = 20; return false; } // knocked off the route
        if (d > 1.0E-4) { hx /= d; hz /= d; }
        double yaw = Math.toRadians(getYaw());
        navFwd = (float) (hx * -Math.sin(yaw) + hz * Math.cos(yaw));
        navStr = (float) (hx * Math.cos(yaw) + hz * Math.sin(yaw));
        if (wp.getY() > BlockPos.ofFloored(getX(), getY() + 0.05, getZ()).getY() && isOnGround() && d < 1.4) jump();
        return true;
    }

    // ---------- sprint-jumping and doors ----------

    private int hopCd = 10;
    private float swayPhase;
    private int pauseTicks;

    /** True when a drop or hazard lies d blocks ahead in the direction of the inputs (a sprint-jump travels about 4 blocks). */
    private boolean dropAhead(ServerWorld w, float fwd, float str, double d) {
        double yaw = Math.toRadians(getYaw());
        double dx = -Math.sin(yaw) * fwd + Math.cos(yaw) * str, dz = Math.cos(yaw) * fwd + Math.sin(yaw) * str;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4) return false;
        return dangerousAt(w, getX() + dx / len * d, getZ() + dz / len * d);
    }

    private final java.util.ArrayList<BlockPos> openedPos = new java.util.ArrayList<>();
    private final java.util.ArrayList<Integer> openedAt = new java.util.ArrayList<>();

    private void openedDoor(ServerWorld w, BlockPos dp) {
        if (openedPos.size() >= 6) { openedPos.remove(0); openedAt.remove(0); }
        openedPos.add(dp.toImmutable());
        openedAt.add(w.getServer().getTicks());
    }

    /** Like a polite player: closes a door or gate it opened once it has walked through and away from it. */
    private void closeDoors(ServerWorld w) {
        if (openedPos.isEmpty()) return;
        int now = w.getServer().getTicks();
        for (int i = openedPos.size() - 1; i >= 0; i--) {
            BlockPos dp = openedPos.get(i);
            double d2 = squaredDistanceTo(dp.getX() + 0.5, dp.getY() + 0.5, dp.getZ() + 0.5);
            if (now - openedAt.get(i) > 1200 || d2 > 48 * 48) { openedPos.remove(i); openedAt.remove(i); continue; } // forgotten
            if (now - openedAt.get(i) < 40 || d2 < 9.0) continue; // not yet through, or still next to it
            BlockState st = w.getBlockState(dp);
            if (st.getBlock() instanceof net.minecraft.block.DoorBlock door && st.get(net.minecraft.block.DoorBlock.OPEN)) {
                door.setOpen(this, w, st, dp, false);
            } else if (st.getBlock() instanceof net.minecraft.block.FenceGateBlock && st.get(net.minecraft.block.FenceGateBlock.OPEN)) {
                w.setBlockState(dp, st.with(net.minecraft.block.FenceGateBlock.OPEN, false), 10);
                w.playSound(null, dp, net.minecraft.sound.SoundEvents.BLOCK_FENCE_GATE_CLOSE, net.minecraft.sound.SoundCategory.BLOCKS, 1f, 1f);
            }
            openedPos.remove(i); openedAt.remove(i);
        }
    }

    // ---------- fall distance for a player with no client ----------

    private double trackedFall, lastY = Double.NaN;

    /**
     * A real client reports its falling to the server; a bot has no client, so its fall distance can stay 0. Without it there are no
     * critical hits and no mace smashes (same bug as Carpet's fake players). This measures the fall itself from the real movement and only
     * ever raises fallDistance (max, so a vanilla value is never counted twice); it clears on the ground, in water and on ladders.
     */
    private void trackFall() {
        double y = getY();
        if (isOnGround() || isTouchingWater() || isClimbing() || hasVehicle()) {
            trackedFall = 0;
            fallDistance = 0;
        } else if (isGliding()) {
            trackedFall = 0; // the elytra has its own rules
        } else if (!Double.isNaN(lastY)) {
            double drop = lastY - y;
            if (drop > 0 && drop <= 4.5) { // more than that in one tick is a teleport, not a fall
                trackedFall += drop;
                fallDistance = (float) Math.max(fallDistance, trackedFall);
            }
        }
        lastY = y;
    }

    // ---------- walls: see them and walk around ----------

    private int detourDir, detourClear, detourFlips, detourCd; // +1 = around to the left, -1 = to the right
    private float detFwd, detStr;

    private static boolean solidAt(ServerWorld w, double x, double y, double z) {
        BlockPos p = BlockPos.ofFloored(x, y, z);
        return !w.getBlockState(p).getCollisionShape(w, p).isEmpty();
    }

    /** A wall in the way at (x, z): it hits the head, or a block that cannot be jumped (something above it). A 1-block step is not a wall. */
    private boolean wallAt(ServerWorld w, double x, double z) {
        double y = getY();
        BlockPos fp = BlockPos.ofFloored(x, y + 0.1, z);
        net.minecraft.util.shape.VoxelShape fs = w.getBlockState(fp).getCollisionShape(w, fp);
        boolean foot = !fs.isEmpty();
        boolean tall = foot && fs.getMax(net.minecraft.util.math.Direction.Axis.Y) > 1.001; // fences, walls and closed gates are 1.5 high: no jumping over those
        boolean head = solidAt(w, x, y + 1.1, z), above = solidAt(w, x, y + 2.1, z);
        return head || tall || foot && above;
    }

    /** A closed door or fence gate right ahead (not iron): opens it like a player would, so the bot walks through instead of round. */
    private boolean openDoorAhead(ServerWorld w, double fx, double fz) {
        double x = getX() + fx * 0.8, z = getZ() + fz * 0.8;
        for (double dy : new double[] { 0.1, 1.1 }) {
            BlockPos dp = BlockPos.ofFloored(x, getY() + dy, z);
            BlockState st = w.getBlockState(dp);
            if (st.getBlock() instanceof net.minecraft.block.DoorBlock door && !st.isOf(Blocks.IRON_DOOR) && !st.get(net.minecraft.block.DoorBlock.OPEN)) {
                door.setOpen(this, w, st, dp, true);
                openedDoor(w, dp);
                swingHand(net.minecraft.util.Hand.MAIN_HAND);
                return true;
            }
            if (st.getBlock() instanceof net.minecraft.block.FenceGateBlock && !st.get(net.minecraft.block.FenceGateBlock.OPEN)) {
                w.setBlockState(dp, st.with(net.minecraft.block.FenceGateBlock.OPEN, true), 10);
                w.playSound(null, dp, net.minecraft.sound.SoundEvents.BLOCK_FENCE_GATE_OPEN, net.minecraft.sound.SoundCategory.BLOCKS, 1f, 1f);
                openedDoor(w, dp);
                swingHand(net.minecraft.util.Hand.MAIN_HAND);
                return true;
            }
        }
        return false;
    }

    private boolean wallAhead(ServerWorld w, double fx, double fz, double lx, double lz) {
        double x = getX() + fx * 0.8, z = getZ() + fz * 0.8;
        return wallAt(w, x, z) || wallAt(w, x + lx * 0.3, z + lz * 0.3) || wallAt(w, x - lx * 0.3, z - lz * 0.3); // centre and both shoulders
    }

    /** Which way round a wall is shorter: the first spot along it (up to 8 blocks) with nothing ahead. +1 = left, -1 = right. */
    private int pickSide(ServerWorld w, double fx, double fz, double lx, double lz) {
        int best = 0, bestScore = Integer.MAX_VALUE;
        for (int dir = 1; dir >= -1; dir -= 2) {
            int score = 100; // no way round found: a bad score, but a side that stays open for longer is better
            int open = 0;
            for (int k = 1; k <= 8; k++) {
                double sx = getX() + lx * dir * k, sz = getZ() + lz * dir * k;
                if (wallAt(w, sx, sz)) break;
                open = k;
                double ax = sx + fx * 0.8, az = sz + fz * 0.8; // is the way ahead free from here (body width: centre and both shoulders)?
                if (!wallAt(w, ax, az) && !wallAt(w, ax + lx * 0.3, az + lz * 0.3) && !wallAt(w, ax - lx * 0.3, az - lz * 0.3)) { score = k; break; }
            }
            if (score == 100) score = 100 - open;
            if (score < bestScore || score == bestScore && random.nextBoolean()) { bestScore = score; best = dir; }
        }
        return best;
    }

    /** Walking forward into a wall: slides along it to the nearer end, then walks on. True while it is doing that (detFwd / detStr are the inputs). */
    private boolean steerAround(ServerWorld w) {
        if (detourCd > 0) detourCd--;
        double yaw = Math.toRadians(getYaw());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw), lx = Math.cos(yaw), lz = Math.sin(yaw);
        boolean ahead = wallAhead(w, fx, fz, lx, lz);
        if (ahead && detourDir == 0 && openDoorAhead(w, fx, fz)) return false; // a door or gate: open it and walk on through
        if (detourDir == 0) {
            if (!ahead || detourCd > 0) return false;
            detourDir = pickSide(w, fx, fz, lx, lz);
            detourClear = 0; detourFlips = 0;
            if (detourDir == 0) return false;
        }
        if (ahead) {
            detourClear = 0;
            if (wallAt(w, getX() + lx * detourDir * 0.8, getZ() + lz * detourDir * 0.8)) { // the wall goes on that way: try the other way
                if (++detourFlips > 2) { detourDir = 0; detourCd = 40; return false; } // boxed in: leave it to the stuck logic
                detourDir = -detourDir;
            }
            detFwd = 0f; detStr = detourDir;
            return true;
        }
        if (++detourClear > 6) { detourDir = 0; return false; } // past the corner
        detFwd = 1f; detStr = detourDir * 0.6f;                  // round the corner, still stepping aside a little
        return true;
    }

    private BotPlayer(MinecraftServer server, ServerWorld world, GameProfile profile) {
        super(server, world, profile, SyncedClientOptions.createDefault());
    }

    public static BotPlayer spawn(MinecraftServer server, ServerWorld world, String name, Vec3d at) {
        GameProfile profile = new GameProfile(Uuids.getOfflinePlayerUuid(name), name);
        BotPlayer bot = new BotPlayer(server, world, profile);
        server.getPlayerManager().onPlayerConnect(new BotConnection(), bot,
            new ConnectedClientData(profile, 0, SyncedClientOptions.createDefault(), false));
        bot.teleport(world, at.x, at.y, at.z, Set.of(), 0f, 0f, true);
        bot.changeGameMode(GameMode.SURVIVAL);
        bot.setHealth(20f);
        return bot;
    }

    /** Bots that died or were told to leave are removed here, outside of any entity loop. */
    public static void flushLeaving(MinecraftServer server) {
        BotPlayer b;
        while ((b = LEAVING.poll()) != null) {
            if (!b.silent || b.died) server.getPlayerManager().broadcast(Text.translatable("multiplayer.player.left", b.getDisplayName()).formatted(Formatting.YELLOW), false);
            server.getPlayerManager().remove(b);
        }
    }

    public void leave() {
        if (leaving) return;
        leaving = true;
        LEAVING.add(this);
    }

    @Override
    public void takeKnockback(double strength, double x, double z) {
        super.takeKnockback(strength, x, z);
        // the attacker's code puts the old velocity back right after this (the client is supposed to apply the
        // knockback), so remember the new one and apply it at the start of our next tick
        pendingKnockback = getVelocity();
    }

    @Override
    public void onDeath(DamageSource source) {
        super.onDeath(source);
        died = true;
        BotManager.markDied(getNameForScoreboard());
        leave();
    }

    @Override
    public void tick() {
        ServerWorld world = (ServerWorld) getEntityWorld();
        try {
            if (world.getServer().getTicks() % 10 == 0) world.getChunkManager().updatePosition(this);
            if (pendingKnockback != null) {
                setVelocity(pendingKnockback);
                pendingKnockback = null;
            }
            float fwdIn = forward, strIn = strafe;
            boolean steering = false;
            boolean canWalk = isOnGround() && !isGliding() && !hasVehicle() && !isTouchingWater() && !isSpectator();
            checkStuck(world, canWalk && !sneak && (forward != 0 || strafe != 0));
            if (canWalk && followPath()) { // stuck before: walking a real path round the obstacle
                steering = true; fwdIn = navFwd; strIn = navStr; detourDir = 0;
            } else if (forward > 0 && canWalk) {
                steering = steerAround(world);
                if (steering) { fwdIn = detFwd; strIn = detStr + strafe; } // a wall ahead: walk around it
            } else detourDir = 0;
            if (fwdIn > 0 && strafe == 0 && !steering && !sneak && isOnGround()) { // nobody walks a ruler-straight line: a slow, small sway
                swayPhase += 0.07f + random.nextFloat() * 0.03f;
                strIn += (float) Math.sin(swayPhase) * 0.16f;
            }
            // now and then a person just stops for a moment: looks at something, stumbles, loses the rhythm
            if (pauseTicks > 0) { pauseTicks--; fwdIn = 0; strIn = 0; }
            else if (fwdIn > 0 && !steering && isOnGround() && random.nextInt(700) == 0) pauseTicks = 5 + random.nextInt(10);
            int edge = edgeState(world, fwdIn, strIn); // never walk or jump off a real drop: shift at the edge instead
            boolean shift = sneak || edge > 0;
            float v = shift ? 0.3f : 1f;
            forwardSpeed = edge == 2 ? 0f : fwdIn * v;
            sidewaysSpeed = edge == 2 ? 0f : strIn * v;
            setSneaking(shift);
            setSprinting(sprint && !shift && navPath == null);
            // like a player holding space in water: keeps the head above the surface (and gets out of lava), so a bot never sinks and drowns
            boolean swim = isSubmergedIn(FluidTags.WATER) || isInLava();
            setJumping(holdJump && edge == 0 || swim);
            if (jumpOnce) {
                if (isOnGround() && edge == 0) jump();
                jumpOnce = false;
            }
            // players sprint-jump when they run: a hop every 7 to 15 ticks, but never towards a drop, a wall, or while blocking
            if (sprint && !shift && fwdIn > 0 && !steering && edge == 0 && isOnGround() && !isUsingItem() && !holdUse && !isTouchingWater()
                    && !hasVehicle() && --hopCd <= 0 && !dropAhead(world, fwdIn, strIn, 2.4) && !dropAhead(world, fwdIn, strIn, 3.8)) {
                jump();
                hopCd = 7 + random.nextInt(9);
            }
            closeDoors(world);
            if (holdUse && !isUsingItem()) startHolding();
            super.tick();
            playerTick();
            trackFall();
            eyeTrail.addLast(getEyePos());
            while (eyeTrail.size() > SEEN_LAG + 1) eyeTrail.removeFirst();
            if (world.getServer().getTicks() % 100 == 0) getHungerManager().setFoodLevel(20);
        } catch (NullPointerException ignored) {}
    }

    // ---------- actions (same words as before: "attack once", "jump once", "move forward", ...) ----------

    public void act(String action) {
        String[] p = action.trim().split(" ");
        String arg = p.length > 1 ? p[1] : "";
        switch (p[0]) {
            case "stop" -> {
                forward = 0; strafe = 0; sneak = false; sprint = false; holdUse = false; holdJump = false;
                if (isUsingItem()) stopUsingItem();
            }
            case "hotbar" -> getInventory().setSelectedSlot(Math.max(0, Math.min(8, Integer.parseInt(arg) - 1)));
            case "move" -> {
                switch (arg) {
                    case "forward" -> forward = 1;
                    case "backward" -> forward = -1;
                    case "left" -> strafe = 1;
                    case "right" -> strafe = -1;
                    case "straight" -> strafe = 0; // stop strafing but keep walking forward
                    default -> { forward = 0; strafe = 0; }
                }
            }
            case "sprint" -> { sprint = true; sneak = false; }
            case "unsprint" -> sprint = false;
            case "sneak" -> { sneak = true; sprint = false; }
            case "unsneak" -> sneak = false;
            case "jump" -> { if (arg.equals("continuous")) holdJump = true; else jumpOnce = true; }
            case "use" -> {
                if (arg.equals("continuous")) { holdUse = true; if (!isUsingItem()) startHolding(); }
                else useItem();
            }
            case "attack" -> attackOnce(arg.equals("crit"));
            case "glide" -> { if (!isOnGround() && !isGliding()) startGliding(); }
            case "fire" -> useItemOnly();
            case "look" -> setPitch(arg.equals("up") ? -90f : 90f);
            case "dismount" -> stopRiding();
            case "kill" -> leave();
            default -> {}
        }
    }

    /** True when a hit right now would be a real critical hit (falling, not sprinting is handled on swing). */
    public boolean critReady() {
        return fallDistance > 0 && !isOnGround() && !isClimbing() && !isTouchingWater() && !hasVehicle()
            && getAttackCooldownProgress(0.5f) > 0.9f;
    }

    /** Starts holding right click. A shield in the offhand goes up unless the main hand holds food or a potion. */
    private void startHolding() {
        ItemStack off = getStackInHand(Hand.OFF_HAND);
        if (off.isOf(Items.SHIELD) && !getMainHandStack().contains(DataComponentTypes.CONSUMABLE)) {
            interactionManager.interactItem(this, (ServerWorld) getEntityWorld(), off, Hand.OFF_HAND);
        } else useItem();
    }

    private boolean useItem() {
        ServerWorld world = (ServerWorld) getEntityWorld();
        Hand hand = Hand.MAIN_HAND;
        ItemStack stack = getStackInHand(hand);
        // holding right click with a bucket in hand would dump water wherever it looks: buckets are only emptied by BotManager
        if (stack.isEmpty() || stack.getItem() instanceof net.minecraft.item.BucketItem) return false;
        HitResult hit = raycast(4.5, 1f, false);
        if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
            ActionResult r = interactionManager.interactBlock(this, world, stack, hand, block);
            if (r.isAccepted()) { swingHand(hand); return true; }
        }
        ActionResult r = interactionManager.interactItem(this, world, stack, hand);
        if (r.isAccepted()) { swingHand(hand); return true; }
        return false;
    }

    /** Uses the held item without touching blocks (a firework rocket while gliding must not be launched off the ground). */
    private void useItemOnly() {
        ItemStack stack = getStackInHand(Hand.MAIN_HAND);
        if (stack.isEmpty()) return;
        if (interactionManager.interactItem(this, (ServerWorld) getEntityWorld(), stack, Hand.MAIN_HAND).isAccepted()) swingHand(Hand.MAIN_HAND);
    }

    /**
     * True when a cobweb is on the line between two points. A real player's crosshair hits the cobweb first, so nobody can
     * be hit through one (a cobweb has no collision box, which is why this has to be checked by hand).
     */
    public boolean webBetween(Vec3d from, Vec3d to) {
        ServerWorld w = (ServerWorld) getEntityWorld();
        Vec3d delta = to.subtract(from);
        int steps = (int) Math.ceil(delta.length() / 0.05);
        for (int i = 0; i <= steps; i++) {
            Vec3d at = steps == 0 ? from : from.add(delta.multiply((double) i / steps));
            if (w.getBlockState(BlockPos.ofFloored(at)).isOf(Blocks.COBWEB)) return true;
        }
        return false;
    }

    /** Sword, axe, mace or spear: the only things a bot may hit with. */
    private static boolean isWeapon(ItemStack stack) {
        if (stack.isOf(Items.MACE)) return true;
        String id = net.minecraft.registry.Registries.ITEM.getId(stack.getItem()).getPath();
        return id.endsWith("_sword") || id.endsWith("_axe") || id.endsWith("_spear");
    }

    private boolean attackOnce(boolean crit) {
        if (!isWeapon(getMainHandStack())) { // still holding an apple, bucket, pearl...: get the sword out instead of punching
            if (!isUsingItem()) getInventory().setSelectedSlot(0);
            return false;
        }
        Vec3d eye = getEyePos();
        Vec3d look = getRotationVec(1f);
        double reach = Math.min(MAX_REACH, getEntityInteractionRange());
        Vec3d seen = eyeTrail.isEmpty() ? eye : eyeTrail.peekFirst(); // where the target still sees this bot
        Vec3d end = eye.add(look.multiply(reach));
        Box area = getBoundingBox().stretch(look.multiply(reach)).expand(1.0);
        Entity best = null;
        double bestDist = reach * reach;
        for (Entity e : getEntityWorld().getOtherEntities(this, area, en -> !en.isSpectator() && en.canHit())) {
            Box box = e.getBoundingBox().expand(e.getTargetingMargin());
            Vec3d point = eye;
            if (!box.contains(eye)) {
                Optional<Vec3d> at = box.raycast(eye, end);
                if (at.isEmpty()) continue;
                point = at.get();
            }
            if (webBetween(eye, point)) continue; // the crosshair would be on the cobweb
            // in reach on the target's screen too, or a hit on the run looks like 4-5 blocks
            double sx = seen.x - Math.max(box.minX, Math.min(seen.x, box.maxX));
            double sy = seen.y - Math.max(box.minY, Math.min(seen.y, box.maxY));
            double sz = seen.z - Math.max(box.minZ, Math.min(seen.z, box.maxZ));
            if (sx * sx + sy * sy + sz * sz > reach * reach) continue;
            double d = eye.squaredDistanceTo(point);
            if (d <= bestDist) { best = e; bestDist = d; }
        }
        if (best == null) { swingHand(Hand.MAIN_HAND); return false; }
        if (crit) setSprinting(false); // a sprinting hit can never be a critical
        attack(best);
        swingHand(Hand.MAIN_HAND);
        return true;
    }
}
