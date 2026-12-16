package com.witchersbestiary.equipment.armory;

import com.witchersbestiary.enchantment.SwordEnchantments.Hit;
import com.witchersbestiary.registry.ModDataComponents;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.signs.SignManager;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

public final class IrisCombat {
    private static final int ARM_TICKS = 80;
    private static final Map<ServerPlayerEntity, Ready> READY = new WeakHashMap<>();
    private static final Map<ServerPlayerEntity, Long> LAST_HIT = new WeakHashMap<>();
    private static final DustParticleEffect RED = new DustParticleEffect(new Vector3f(.82f, .026f, .072f), .85f);
    private static final DustParticleEffect CORE = new DustParticleEffect(new Vector3f(1f, .29f, .19f), 1.15f);

    private record Ready(ItemStack stack, ServerWorld world, int slot, long until) {
        boolean valid(ServerPlayerEntity player) {
            return world == player.getServerWorld() && world.getTime() < until && !player.hasVehicle()
                    && SignManager.allowed(player) && player.getInventory().selectedSlot == slot
                    && player.getMainHandStack() == stack && IrisItem.charge(stack) == IrisItem.FULL;
        }
    }

    public record Cue(int attacker, Vec3d origin, float yaw) implements CustomPayload {
        public static final Id<Cue> ID = new Id<>(Identifier.of("witchersbestiary", "iris_strike"));
        public static final PacketCodec<RegistryByteBuf, Cue> CODEC = PacketCodec.of(
                (cue, buf) -> { buf.writeVarInt(cue.attacker()); buf.writeVec3d(cue.origin()); buf.writeFloat(cue.yaw()); },
                buf -> new Cue(buf.readVarInt(), buf.readVec3d(), buf.readFloat()));
        @Override public Id<Cue> getId() { return ID; }
    }

    private IrisCombat() {}

    static void initialize() {
        PayloadTypeRegistry.playS2C().register(Cue.ID, Cue.CODEC);
    }

    public static boolean arm(ServerPlayerEntity player, ItemStack stack) {
        if (player.hasVehicle() || IrisItem.charge(stack) != IrisItem.FULL || READY.containsKey(player)) return false;
        if (player.getHealth() <= healthCost(player)) {
            player.sendMessage(Text.translatable("ability.witchersbestiary.iris.low_health"), true);
            return false;
        }
        var world = player.getServerWorld();
        READY.put(player, new Ready(stack, world, player.getInventory().selectedSlot, world.getTime() + ARM_TICKS));
        player.sendMessage(Text.translatable("ability.witchersbestiary.iris.armed"), true);
        world.playSound(null, player.getBlockPos(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, .45f, .65f);
        return true;
    }

    public static void clear(ServerPlayerEntity player) {
        READY.remove(player);
    }

    public static void tick(ServerPlayerEntity player) {
        Ready ready = READY.get(player);
        if (ready != null && !ready.valid(player)) clear(player);
    }

    public record Contact(ServerPlayerEntity player, ItemStack stack, boolean special) {
        public float damage(float amount) {
            return special ? amount + Math.min(amount * 1.25f, 20f) : amount;
        }
    }

    public static Contact prepare(LivingEntity victim, Hit hit, float amount) {
        if (hit == null || !hit.attack().isPrimary(victim) || !hit.weapon().isOf(ModItems.IRIS)
                || !(hit.player() instanceof ServerPlayerEntity player)
                || !SignManager.allowed(player) || !Float.isFinite(amount) || amount <= 0f) return null;
        long tick = player.getServer().getTicks();
        if (LAST_HIT.getOrDefault(player, -1L) == tick) return null;
        Ready ready = READY.get(player);
        boolean special = ready != null && ready.stack() == hit.weapon() && ready.valid(player);
        if (special && player.getHealth() <= healthCost(player)) {
            clear(player);
            player.sendMessage(Text.translatable("ability.witchersbestiary.iris.low_health"), true);
            return null;
        }
        return new Contact(player, hit.weapon(), special);
    }

    public static void confirm(LivingEntity victim, Contact hit, float actual) {
        if (hit == null || !Float.isFinite(actual) || actual <= 0f) return;
        var player = hit.player();
        var stack = hit.stack();
        long tick = player.getServer().getTicks();
        if (LAST_HIT.getOrDefault(player, -1L) == tick) return;
        LAST_HIT.put(player, tick);
        int charge = IrisItem.charge(stack);
        if (hit.special()) {
            clear(player);
            stack.remove(ModDataComponents.IRIS_CHARGE);
            // Retaliation in the damage call may already have lowered the player's health.
            if (player.isAlive()) player.setHealth(Math.max(Math.min(player.getHealth(), 1f),
                    player.getHealth() - healthCost(player)));
            victim.takeKnockback(.40, player.getX() - victim.getX(), player.getZ() - victim.getZ());
            arc(player, true);
            var world = player.getServerWorld();
            var cue = new Cue(player.getId(), player.getPos(), player.getYaw());
            for (var viewer : PlayerLookup.around(world, player.getPos(), 40)) {
                if (ServerPlayNetworking.canSend(viewer, Cue.ID)) ServerPlayNetworking.send(viewer, cue);
            }
            world.spawnParticles(ParticleTypes.SWEEP_ATTACK, victim.getX(), victim.getBodyY(.58),
                    victim.getZ(), 1, 0, 0, 0, 0);
            world.playSound(null, victim.getBlockPos(), SoundEvents.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.PLAYERS, .55f, 1.55f);
        } else if (charge < IrisItem.FULL) {
            stack.set(ModDataComponents.IRIS_CHARGE, charge + 1);
            if (charge + 1 == IrisItem.FULL) {
                player.sendMessage(Text.translatable("ability.witchersbestiary.iris.ready"), true);
                player.getServerWorld().playSound(null, player.getBlockPos(), SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE,
                        SoundCategory.PLAYERS, .52f, 1.15f);
            }
        } else {
            arc(player, false);
        }
        player.getInventory().markDirty();
    }

    private static float healthCost(ServerPlayerEntity player) {
        return player.getMaxHealth() * .10f;
    }

    private static void arc(ServerPlayerEntity player, boolean special) {
        var world = player.getServerWorld();
        var center = player.getPos().add(0, 1.05, 0);
        int points = special ? 17 : 7;
        for (int i = 0; i < points; i++) {
            double progress = i / (points - 1.0);
            double angle = Math.toRadians(140 * progress - 70);
            var forward = Vec3d.fromPolar(0, player.getYaw() + (float)Math.toDegrees(angle));
            var pos = center.add(forward.multiply(special ? 2.4 : 1.65)).add(0, (progress - .5) * .85, 0);
            world.spawnParticles(special && i % 2 == 0 ? CORE : RED, pos.x, pos.y, pos.z, 1, 0, 0, 0, 0);
        }
    }
}
