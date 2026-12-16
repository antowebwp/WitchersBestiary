package com.witchersbestiary.alchemy;


import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.AreaEffectCloudEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

/** Server-authoritative visual cues. The client owns geometry, animation and budgets. */
public final class BombVfx {
    public enum Kind { GRAPESHOT, MOON_DUST, SAMUM, GAS, IGNITION, SUPPRESSION, FIRE, POISON, FROST, FROZEN, ANTIMAGIC, MAGIC_LOCK }
    private static final Kind[] TYPES = Kind.values();
    static final DustParticleEffect GAS = new DustParticleEffect(new Vector3f(.53f, .62f, .09f), .01f);

    private BombVfx() {}

    public record Cue(Kind type, Vec3d center, int entityId, int ticks, long seed, float radius) implements CustomPayload {
        public static final Id<Cue> ID = new Id<>(Identifier.of("witchersbestiary", "bomb_fx_v3"));
        public static final PacketCodec<RegistryByteBuf, Cue> CODEC = PacketCodec.of((cue, buf) -> {
            buf.writeEnumConstant(cue.type);
            buf.writeVec3d(cue.center);
            buf.writeVarInt(cue.entityId);
            buf.writeVarInt(cue.ticks);
            buf.writeLong(cue.seed);
            buf.writeFloat(cue.radius);
        }, buf -> new Cue(buf.readEnumConstant(Kind.class), buf.readVec3d(), buf.readVarInt(),
                buf.readVarInt(), buf.readLong(), buf.readFloat()));

        @Override public Id<Cue> getId() { return ID; }
    }

    public static void initialize() {
        PayloadTypeRegistry.playS2C().register(Cue.ID, Cue.CODEC);
        EntityTrackingEvents.START_TRACKING.register((entity, player) -> {
            if (entity instanceof AreaEffectCloudEntity cloud) {
                var kind = DragonGas.isGas(cloud) ? Kind.GAS : ArsenalBombs.zoneKind(cloud);
                int remaining = cloud.getDuration() - cloud.age;
                if (kind != null && remaining > 0) send(player, new Cue(kind, cloud.getPos(), cloud.getId(),
                        remaining, cloud.getUuid().getLeastSignificantBits(), cloud.getRadius()));
            } else if (entity instanceof LivingEntity target) {
                sendMarker(player, target, Kind.SUPPRESSION, MoonDust.remaining(target));
                sendMarker(player, target, Kind.FROZEN, ArsenalBombs.frostRemaining(target));
                sendMarker(player, target, Kind.MAGIC_LOCK, ArsenalBombs.magicRemaining(target));
            }
        });
    }

    static void impact(ServerWorld world, Vec3d center, int type, double radius) {
        emit(world, TYPES[type], center, -1, 0, radius);
        if (type == 0) world.playSound(null, BlockPos.ofFloored(center), SoundEvents.ENTITY_GENERIC_EXPLODE.value(),
                SoundCategory.PLAYERS, .7f, 1.3f);
    }

    static void ignition(ServerWorld world, Vec3d center, double radius) {
        emit(world, Kind.IGNITION, center, -1, 0, radius);
    }

    static void emit(ServerWorld world, Kind kind, Vec3d center, int entityId, int ticks, double radius) {
        var cue = new Cue(kind, center, entityId, ticks, world.random.nextLong(), (float)radius);
        for (var player : PlayerLookup.around(world, center, 48)) send(player, cue);
    }

    static void suppression(ServerWorld world, LivingEntity target, int ticks) {
        mark(world, target, Kind.SUPPRESSION, ticks);
    }

    static void mark(ServerWorld world, LivingEntity target, Kind kind, int ticks) {
        for (var player : PlayerLookup.tracking(target)) sendMarker(player, target, kind, ticks);
        if (target instanceof ServerPlayerEntity player) sendMarker(player, target, kind, ticks);
    }

    private static void sendMarker(ServerPlayerEntity player, LivingEntity target, Kind kind, int ticks) {
        if (ticks > 0) send(player, new Cue(kind, target.getPos(), target.getId(), ticks,
                target.getUuid().getLeastSignificantBits(), target.getWidth()));
    }

    private static void send(ServerPlayerEntity player, Cue cue) {
        if (ServerPlayNetworking.canSend(player, Cue.ID)) ServerPlayNetworking.send(player, cue);
    }
}
