package com.witchersbestiary.world;

import com.witchersbestiary.config.ModConfig;
import com.witchersbestiary.entity.ModEntities;
import net.minecraft.util.math.random.Random;

public final class WerewolfSpawns {
    private WerewolfSpawns() {}

    public static boolean admits(long dayTime, int moonPhase, Random random) {
        long tick = Math.floorMod(dayTime, 24000);
        return tick >= 13000 && tick < 23000 && (moonPhase == 0 || random.nextInt(3) == 0);
    }

    public static void initialize() {
        NaturalSpawns.register(ModEntities.WEREWOLF, ModConfig.werewolfSpawnWeight(), 1, 1);
    }
}
