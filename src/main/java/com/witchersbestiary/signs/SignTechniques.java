package com.witchersbestiary.signs;

/** Shared technique timings and prices for gameplay and the loadout display. */
public final class SignTechniques {
    public static final int REFORGED = 4;
    public static final int HOLD_TICKS = 8;

    private SignTechniques() {}

    public static String specialization(SignType sign) {
        return sign.name().toLowerCase(java.util.Locale.ROOT) + "_technique";
    }

    public static int cost(SignType sign, int form, int rank) {
        return Math.max(8, sign.cost - 2 * rank + (form == 0 ? 0 : form == REFORGED ? 8 : 4));
    }

    public static int cooldown(SignType sign, int form, boolean recovery) {
        int base = sign.cooldown;
        return Math.max(20, base - (recovery ? 10 : 0));
    }

    public static int stormDuration(int rank) {
        return 80 + 20 * rank;
    }

    public static double stormRadius(int rank) {
        return 3.5 + .35 * rank;
    }

    public static double drain(SignType sign, int rank, boolean sustained) {
        return Math.max(.10, (sign == SignType.QUEN ? .45 : .25) - .02 * rank - (sustained ? .08 : 0));
    }

    public static float shieldCapacity(int power) {
        return 12 + 2 * power;
    }
}
