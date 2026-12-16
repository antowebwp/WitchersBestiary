package com.witchersbestiary.fist;

import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.projectile.thrown.ThrownItemEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.World;

import java.util.UUID;

/** A swept, single-impact projectile. No explosion, block edits or pickup. */
public final class TrollRockEntity extends ThrownItemEntity {
    private UUID riderId;
    private int life = 65;

    public TrollRockEntity(EntityType<? extends ThrownItemEntity> type, World world) { super(type, world); }

    TrollRockEntity(World world, RockTrollEntity troll, ServerPlayerEntity rider) {
        super(FistRegistry.TROLL_ROCK, troll, world);
        riderId = rider.getUuid();
    }

    @Override protected Item getDefaultItem() { return Items.COBBLESTONE; }

    @Override protected boolean canHit(net.minecraft.entity.Entity entity) {
        return (riderId == null || !entity.getUuid().equals(riderId)) && super.canHit(entity);
    }

    private static final double BLAST_RADIUS = 2.25;

    private void hitTargets(ServerWorld world, HitResult hit) {
        if (!(getOwner() instanceof RockTrollEntity troll) || riderId == null) return;
        var rider = world.getServer().getPlayerManager().getPlayer(riderId);
        if (rider == null || rider.getWorld() != world || !riderId.equals(troll.getOwnerUuid())) return;
        var origin = hit.getPos();
        if (hit instanceof BlockHitResult block)
            origin = origin.add(Vec3d.of(block.getSide().getVector()).multiply(.06));
        var direct = hit instanceof EntityHitResult entityHit ? entityHit.getEntity() : null;
        for (var target : world.getEntitiesByClass(LivingEntity.class,
                Box.of(origin, 2 * BLAST_RADIUS, 2 * BLAST_RADIUS, 2 * BLAST_RADIUS),
                entity -> TrollMountedCombat.allowed(troll, rider, entity))) {
            var contact = TrollMountedCombat.nearest(origin, target.getBoundingBox());
            double distance = origin.distanceTo(contact);
            if (distance > BLAST_RADIUS || !TrollMountedCombat.clear(troll, origin, contact)) continue;
            float damage = target == direct ? 17 : (float) (14 - 8 * distance / BLAST_RADIUS);
            var push = target.getPos().subtract(origin);
            if (target.damage(getDamageSources().thrown(this, rider), damage))
                target.takeKnockback(.5, -push.x, -push.z);
        }
    }

    @Override protected void onCollision(HitResult hit) {
        super.onCollision(hit);
        if (getWorld() instanceof ServerWorld world && !isRemoved()) {
            hitTargets(world, hit);
            var p = hit.getPos();
            world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.COBBLESTONE.getDefaultState()),
                    p.x, p.y, p.z, 14, .21, .19, .21, .055);
            playSound(SoundEvents.BLOCK_STONE_BREAK, .65f, .8f);
            discard();
        }
    }

    @Override public void tick() {
        super.tick();
        if (!getWorld().isClient && --life <= 0) discard();
    }

    @Override public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        if (riderId != null) nbt.putUuid("TrollRider", riderId);
        nbt.putInt("TrollRockLife", life);
    }

    @Override public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        riderId = nbt.containsUuid("TrollRider") ? nbt.getUuid("TrollRider") : null;
        life = Math.clamp(nbt.getInt("TrollRockLife"), 1, 65);
    }
}
