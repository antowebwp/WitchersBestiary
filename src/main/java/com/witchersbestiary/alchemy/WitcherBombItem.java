package com.witchersbestiary.alchemy;

import java.util.List;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

public final class WitcherBombItem extends Item {
    public static final List<String> IDS = List.of("grapeshot", "moon_dust", "samum", "dragons_dream",
            "dancing_star", "devils_puffball", "northern_wind", "dimeritium_bomb");
    private final int type;

    public WitcherBombItem(int type) {
        super(new Settings().maxCount(16));
        this.type = type;
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<net.minecraft.text.Text> tooltip,
                              net.minecraft.item.tooltip.TooltipType tooltipType) {
        if (type >= 4) tooltip.add(net.minecraft.text.Text.translatable(getTranslationKey() + ".description")
                .formatted(net.minecraft.util.Formatting.GRAY));
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        var stack = player.getStackInHand(hand);
        if (player.isSpectator() || com.witchersbestiary.fist.FistFights.busy(player)
                || player.getItemCooldownManager().isCoolingDown(this)) return TypedActionResult.fail(stack);
        if (world instanceof ServerWorld server && player instanceof ServerPlayerEntity owner) {
            var bomb = new com.witchersbestiary.entity.projectile.WitcherBombEntity(server, owner);
            bomb.setItem(stack.copyWithCount(1));
            bomb.setVelocity(owner, owner.getPitch(), owner.getYaw(), 0, .95f, .5f);
            if (!server.spawnEntity(bomb)) return TypedActionResult.fail(stack);
            player.getItemCooldownManager().set(this, 40);
            stack.decrementUnlessCreative(1, player);
        }
        return TypedActionResult.success(stack, world.isClient);
    }
    public void detonate(ServerWorld server, ServerPlayerEntity owner, net.minecraft.util.math.Vec3d center) {
        if (type == 3) {
            DragonGas.release(server, owner, center);
            return;
        }
        double radius = com.witchersbestiary.equipment.armory.SchoolMastery.bombRadius(owner);
        if (type >= 4) {
            ArsenalBombs.detonate(type, server, owner, center, radius);
            boostMobility(owner);
            return;
        }
        if (type == 2 && com.witchersbestiary.signs.SignManager.allowed(owner)
                && inBlast(server, owner, owner, center, radius)) {
            Samum.apply(owner);
        }
        for (var target : server.getEntitiesByClass(LivingEntity.class, new Box(center, center).expand(radius),
                entity -> com.witchersbestiary.signs.SignManager.enemy(owner, entity)
                        && inBlast(server, owner, entity, center, radius))) {
            if (type == 1) MoonDust.apply(target);
            var balance = com.witchersbestiary.combat.StageCombatBalance.Bomb.values()[type];
            boolean hit = target.damage(server.getDamageSources().thrown(null, owner),
                    balance.damage(target) * damageMultiplier(owner));
            if (hit) com.witchersbestiary.equipment.armory.SchoolWeaponEffects.bombHit(owner, target);
            if (type == 2) Samum.apply(target);
        }
        boostMobility(owner);
        BombVfx.impact(server, center, type, radius);
    }

    private static boolean inBlast(ServerWorld world, ServerPlayerEntity owner, LivingEntity target,
                                   net.minecraft.util.math.Vec3d center, double radius) {
        return target.getWorld() == world && target.squaredDistanceTo(center) <= radius * radius
                && world.raycast(new net.minecraft.world.RaycastContext(center, target.getEyePos(),
                    net.minecraft.world.RaycastContext.ShapeType.COLLIDER,
                    net.minecraft.world.RaycastContext.FluidHandling.NONE, owner))
                    .getType() == net.minecraft.util.hit.HitResult.Type.MISS;
    }

    static float damageMultiplier(ServerPlayerEntity owner) {
        return 1 + (com.witchersbestiary.signs.SchoolSkills.has(owner, "manticore_2") ? .15f : 0)
                + com.witchersbestiary.equipment.armory.SchoolMastery.bombDamage(owner);
    }

    static void boostMobility(ServerPlayerEntity owner) {
        if(com.witchersbestiary.signs.SchoolSkills.has(owner,"manticore_3"))
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED,80,0));
    }
}
