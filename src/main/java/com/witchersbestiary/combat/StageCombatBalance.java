package com.witchersbestiary.combat;

import com.witchersbestiary.signs.SignType;
import net.minecraft.entity.LivingEntity;

public final class StageCombatBalance {
    public enum Sword {
        STEEL(8, .3), SILVER(9, .4), GRAVE(11, .45), BLOOD_LEGACY(14, .6);

        public final int base;
        public final double percent;

        Sword(int base, double percent) {
            this.base = base;
            this.percent = percent;
        }
    }

    public enum Bomb {
        GRAPESHOT(6, 3), MOON_DUST(2, 1), SAMUM(2, 0), DRAGONS_DREAM(8, 4);

        public final int base;
        public final double percent;

        Bomb(int base, double percent) {
            this.base = base;
            this.percent = percent;
        }

        public float damage(LivingEntity target) {
            return base + MonsterHealthScaling.component(target, percent / 100, 24);
        }
    }

    private StageCombatBalance() {}

    public static double signPercent(SignType sign, int form, int rank) {
        rank = Math.clamp(rank, 0, 5);
        return switch (sign) {
            case IGNI -> form == 4 ? 3 + .6 * rank : form == 2 ? .4 + .1 * rank : 2 + .5 * rank;
            case AARD -> 1.5 + .25 * rank;
            case YRDEN -> (form == 3 ? .8 : .5) + .15 * rank;
            case QUEN -> switch (form) {
                case 1 -> 1.5 + .25 * rank;
                case 2 -> .6 + .15 * rank;
                default -> 0;
            };
            case AXII -> 0;
        };
    }

    public static double signFlat(SignType sign, int form, int rank) {
        rank = Math.clamp(rank, 0, 5);
        return switch (sign) {
            case IGNI -> form == 4 ? 7 + 1.2 * rank : form == 2 ? 1 + .2 * rank : 5 + .8 * rank;
            case AARD -> (form == 4 ? 4 : 3) + .6 * rank;
            case YRDEN -> 1 + .2 * rank;
            case QUEN -> form == 1 ? 2 + .4 * rank : form == 2 ? 1 + .2 * rank : 0;
            case AXII -> 0;
        };
    }

    public static float signDamage(LivingEntity target, SignType sign, int form, int rank, float multiplier) {
        return scaledSignDamage(target, signFlat(sign, form, rank), signPercent(sign, form, rank), multiplier);
    }

    public static float burnDamage(LivingEntity target, int rank) {
        return scaledSignDamage(target, .55 + .08 * rank, .2 + .05 * rank, 1);
    }

    private static float scaledSignDamage(LivingEntity target, double flat, double percent, float multiplier) {
        if (!Float.isFinite(multiplier) || multiplier <= 0 || !Float.isFinite(target.getMaxHealth())) return 0;
        if (target instanceof com.witchersbestiary.entity.monster.HigherVampireEntity vampire && vampire.isCocooned()) return 0;
        double health = Math.max(0, target.getMaxHealth()), coefficient = 1, cap = 16;
        if (target instanceof net.minecraft.entity.player.PlayerEntity) {
            coefficient = .55;
            cap = 2;
        } else if (MonsterHealthScaling.boss(target)) {
            coefficient = .5;
            cap = com.witchersbestiary.config.ModConfig.signBossPercentCap();
        } else if (MonsterHealthScaling.elite(target)) {
            coefficient = .75;
            cap = 10;
        } else if (target instanceof CategorizedMonster) {
            coefficient = .9;
            cap = 12;
        }
        multiplier = Math.min(multiplier, 8);
        return (float)(flat * multiplier * Math.sqrt(coefficient)
            + Math.min(cap, health * percent * multiplier * coefficient / 100));
    }
}
