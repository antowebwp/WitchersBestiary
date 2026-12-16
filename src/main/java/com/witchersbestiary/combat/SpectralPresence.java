package com.witchersbestiary.combat;

import com.witchersbestiary.alchemy.MoonDust;
import com.witchersbestiary.signs.SignManager;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.registry.tag.DamageTypeTags;

/** Server rules shared by specters that opt in to full incorporeality. */
public final class SpectralPresence {
    public enum Form { INCORPOREAL, MATERIALIZED }

    private SpectralPresence() {}

    public static boolean suppressed(LivingEntity entity) {
        return MoonDust.active(entity) || SignManager.yrdenExposed(entity);
    }

    public static Form form(LivingEntity entity, boolean enabled) {
        // Yrden renews its existing 15-tick exposure while the target is inside the trap.
        return enabled && !suppressed(entity) ? Form.INCORPOREAL : Form.MATERIALIZED;
    }

    public static boolean blocks(Form form, DamageSource source) {
        return form == Form.INCORPOREAL && !source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && !source.isIn(DamageTypeTags.IS_FIRE) && !source.isIn(DamageTypeTags.IS_EXPLOSION)
                && !source.isOf(DamageTypes.MAGIC) && !source.isOf(DamageTypes.INDIRECT_MAGIC)
                && !SignManager.signDamage(source)
                && (source.getAttacker() instanceof LivingEntity || source.isIn(DamageTypeTags.IS_PROJECTILE));
    }
}
