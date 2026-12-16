package com.witchersbestiary.world;

import com.witchersbestiary.entity.ModEntities;

public final class DrownerSpawns {
    private DrownerSpawns() {}

    public static void initialize() {
        DrownerSpawnConfig.load();
        NaturalSpawns.register(ModEntities.DROWNER, DrownerSpawnConfig.weight(), 2, 4);
    }
}
