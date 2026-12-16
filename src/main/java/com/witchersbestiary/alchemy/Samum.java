package com.witchersbestiary.alchemy;

import com.mojang.serialization.Codec;
import com.witchersbestiary.signs.SignManager;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.Identifier;

public final class Samum {
    private static final int BLINDNESS_TICKS = 60;
    private static final double BLIND_RANGE_SQUARED = 9;
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Long> DAZZLED =
            AttachmentRegistry.createPersistent(Identifier.of("witchersbestiary", "samum_dazzled"), Codec.LONG);

    private Samum() {}

    static void apply(LivingEntity target) {
        if (target.getType().isIn(SignManager.CONTROL_IMMUNE)) return;
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 80, 2));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, BLINDNESS_TICKS));
        if (target instanceof MobEntity && target.hasStatusEffect(StatusEffects.BLINDNESS)) {
            target.setAttached(DAZZLED, target.getWorld().getTime() + BLINDNESS_TICKS);
        }
    }

    public static boolean losesSightOf(LivingEntity viewer, Entity target) {
        return viewer instanceof MobEntity && !viewer.getWorld().isClient
                && viewer.squaredDistanceTo(target) > BLIND_RANGE_SQUARED
                && viewer.hasStatusEffect(StatusEffects.BLINDNESS)
                && viewer.getAttachedOrElse(DAZZLED, 0L) > viewer.getWorld().getTime();
    }
}
