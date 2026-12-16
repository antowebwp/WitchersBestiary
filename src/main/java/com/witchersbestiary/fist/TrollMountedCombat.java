package com.witchersbestiary.fist;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Tameable;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.util.math.Box;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

final class TrollMountedCombat {
    static final int HOLD = 9;
    private static final int MAX_HOLD = 120;
    private static final int PUNCH_CONTACT = 8;
    private static final int THROW_CONTACT = 6;
    private static final int PUNCH_COOLDOWN = 30;
    private static final int ROCK_COOLDOWN = 100;
    private final RockTrollEntity troll;
    private Phase phase = Phase.IDLE;
    private long started, punchReady, rockReady;
    private ServerPlayerEntity rider;
    // Right, up and forward offsets from the model's contact keyframes, in blocks.
    private static final double PUNCH_REACH = 4;
    private static final double SECTOR_COSINE = .5; // Half of the 120-degree forward sector.
    private static final float PUNCH_DAMAGE = 12;
    static final Vec3d THROW_HAND = new Vec3d(1.9119, 3.3566, 2.9239);
    private Vec3d aimPoint;
    private float heading;

    private enum Phase { IDLE, HOLD, PREPARE, PUNCH, THROW, RECOVER }

    TrollMountedCombat(RockTrollEntity troll) { this.troll = troll; }

    void input(ServerPlayerEntity player, TrollRideInput.Action action) {
        long now = troll.getWorld().getTime();
        switch (action) {
            case START -> {
                if (phase != Phase.IDLE || now < Math.min(punchReady, rockReady)) return;
                rider = player;
                transition(Phase.HOLD, now, "idle");
            }
            case RELEASE -> {
                if (player != rider || (phase != Phase.HOLD && phase != Phase.PREPARE)) return;
                long elapsed = now - started;
                if (phase == Phase.PREPARE || elapsed >= HOLD) {
                    if (now < rockReady || (phase == Phase.HOLD && elapsed >= MAX_HOLD)) {
                        cancel();
                        return;
                    }
                    rockReady = now + ROCK_COOLDOWN;
                    heading = troll.getYaw();
                    aimPoint = aimFromSeat(player);
                    transition(Phase.THROW, now, "rock_throw");
                } else if (now >= punchReady) {
                    punchReady = now + PUNCH_COOLDOWN;
                    heading = troll.getYaw();
                    transition(Phase.PUNCH, now, "mount_attack");
                } else cancel();
            }
            case CANCEL -> {
                if (player == rider && (phase == Phase.HOLD || phase == Phase.PREPARE)) cancel();
            }
        }
        sync(now);
    }

    private void transition(Phase next, long now, String animation) {
        phase = next;
        started = now;
        troll.pose(animation, 0);
    }

    boolean locksHeading() { return phase == Phase.PUNCH || phase == Phase.THROW; }
    float heading() { return heading; }

    void cancel() {
        if (phase != Phase.IDLE) transition(Phase.IDLE, troll.getWorld().getTime(), "idle");
        rider = null;
        aimPoint = null;
    }

    void tick(ServerWorld world) {
        long now = world.getTime();
        if (rider != null && troll.getControllingPassenger() != rider) cancel();
        long elapsed = now - started;
        switch (phase) {
            case HOLD -> {
                if (elapsed >= MAX_HOLD) cancel();
                else if (elapsed >= HOLD && now >= rockReady) transition(Phase.PREPARE, now, "rock_prepare");
            }
            case PREPARE -> {
                if (elapsed >= MAX_HOLD - HOLD) cancel();
            }
            case PUNCH -> {
                if (elapsed == PUNCH_CONTACT) punch();
                if (elapsed >= 20) cancel();
            }
            case THROW -> {
                if (elapsed == THROW_CONTACT) throwRock(world);
                if (elapsed >= 13) transition(Phase.RECOVER, now, "rock_recover");
            }
            case RECOVER -> {
                if (elapsed >= 10) cancel();
            }
            case IDLE -> { }
        }
        sync(now);
    }

    private void sync(long now) {
        int preparation = switch (phase) {
            case HOLD -> (int) Math.clamp(now - started, 0, HOLD);
            case PREPARE -> HOLD;
            default -> 0;
        };
        troll.syncMountedCombat(remaining(punchReady, now), remaining(rockReady, now),
                preparation, phase == Phase.PREPARE || phase == Phase.THROW && now - started < THROW_CONTACT,
                phase == Phase.PUNCH || phase == Phase.THROW || phase == Phase.RECOVER);
    }

    private static int remaining(long deadline, long now) {
        return (int) Math.clamp(deadline - now, 0, ROCK_COOLDOWN);
    }

    private Vec3d transformHand(Vec3d local) {
        Vec3d forward = Vec3d.fromPolar(0, heading);
        Vec3d right = Vec3d.fromPolar(0, heading + 90);
        return troll.getPos().add(0, local.y * troll.getScale(), 0)
                .add(right.multiply(local.x * troll.getScale()))
                .add(forward.multiply(local.z * troll.getScale()));
    }

    private Vec3d aimFromSeat(ServerPlayerEntity player) {
        Vec3d eye = player.getEyePos();
        Vec3d end = player.raycast(24, 1, false).getPos();
        var hit = ProjectileUtil.raycast(player, eye, end, new Box(eye, end).expand(1),
                e -> e instanceof LivingEntity living && allowed(troll, player, living), eye.squaredDistanceTo(end));
        return hit == null ? end : hit.getPos();
    }

    static boolean clear(RockTrollEntity troll, Vec3d start, Vec3d end) {
        return troll.getWorld().raycast(new RaycastContext(start, end, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, troll)).getType() == HitResult.Type.MISS;
    }

    private void punch() {
        Vec3d forward = Vec3d.fromPolar(0, heading);
        double scale = troll.getScale();
        Vec3d chest = troll.getPos().add(0, 1.6 * scale, 0);
        Vec3d origin = chest.add(forward.multiply(.65 * scale));
        double reach = PUNCH_REACH * scale;
        var area = Box.of(origin, reach * 2, 3.2 * scale, reach * 2);
        if (!clear(troll, chest, origin)) return;
        for (var target : troll.getWorld().getEntitiesByClass(LivingEntity.class, area,
                entity -> allowed(troll, rider, entity))) {
            var box = target.getBoundingBox();
            if (!sectorHits(troll, origin, forward, reach, box)) continue;
            var delta = target.getPos().subtract(origin);
            if (target.damage(rider.getDamageSources().playerAttack(rider), PUNCH_DAMAGE))
                target.takeKnockback(.42, -delta.x, -delta.z);
        }
    }

    private static boolean sectorHits(RockTrollEntity troll, Vec3d origin, Vec3d forward, double reach, Box box) {
        double y = Math.clamp(origin.y, box.minY, box.maxY);
        var flat = new Vec3d(origin.x, y, origin.z);
        var nearest = nearest(flat, box);
        if (punchContact(troll, origin, forward, reach, nearest)) return true;
        for (double x : new double[]{box.minX, box.maxX}) for (double z : new double[]{box.minZ, box.maxZ}) {
            if (punchContact(troll, origin, forward, reach, new Vec3d(x, y, z))) return true;
        }
        // A wide box can cross the sector even when none of its corners lies within it.
        for (int angle : new int[]{-60, 0, 60}) {
            var end = flat.add(forward.rotateY((float) Math.toRadians(angle)).multiply(reach));
            var hit = box.expand(.0001).raycast(flat, end);
            if (hit.isPresent() && clear(troll, origin, hit.get())) return true;
        }
        return false;
    }

    private static boolean punchContact(RockTrollEntity troll, Vec3d origin, Vec3d forward, double reach, Vec3d point) {
        var delta = point.subtract(origin);
        double distance = delta.horizontalLength();
        return distance <= reach && delta.dotProduct(forward) >= distance * SECTOR_COSINE
                && clear(troll, origin, point);
    }

    static Vec3d nearest(Vec3d pos, Box box) {
        return new Vec3d(Math.clamp(pos.x, box.minX, box.maxX), Math.clamp(pos.y, box.minY, box.maxY),
                Math.clamp(pos.z, box.minZ, box.maxZ));
    }

    private void throwRock(ServerWorld world) {
        Vec3d hand = transformHand(THROW_HAND);
        if (!clear(troll, troll.getEyePos(), hand)) return;
        var rock = new TrollRockEntity(world, troll, rider);
        rock.setPosition(hand);
        var delta = aimPoint.subtract(hand);
        var forward = Vec3d.fromPolar(0, heading);
        if (delta.dotProduct(forward) < .25) delta = rider.getRotationVec(1).multiply(4);
        double lift = Math.min(3, delta.horizontalLengthSquared() * .0073);
        rock.setVelocity(delta.x, delta.y + lift, delta.z, 1.43f, 0);
        world.spawnEntity(rock);
    }

    static boolean allowed(RockTrollEntity troll, PlayerEntity owner, LivingEntity target) {
        if (owner == null || !owner.isAlive() || target == owner || target == troll || !target.isAlive()
                || troll.isTeammate(target) || owner.isTeammate(target) || FistFights.busy(target)
                || target instanceof Tameable pet && pet.getOwnerUuid() != null
                || target instanceof FistNpc fighter && fighter.canDuel()) return false;
        if (target instanceof ServerPlayerEntity player)
            return player.getServer().isPvpEnabled() && owner.shouldDamagePlayer(player)
                    && !player.isSpectator() && !player.isCreative();
        return target instanceof net.minecraft.entity.mob.MobEntity;
    }

    void write(NbtCompound nbt) {
        nbt.putLong("TrollPunchReady", punchReady);
        nbt.putLong("TrollRockReady", rockReady);
    }

    void read(NbtCompound nbt) {
        punchReady = nbt.getLong("TrollPunchReady");
        rockReady = nbt.getLong("TrollRockReady");
        cancel();
    }
}
