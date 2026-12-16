package com.witchersbestiary.client;

import com.witchersbestiary.entity.monster.GriffinEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public final class GriffinRenderer extends GeoEntityRenderer<GriffinEntity> {
    public GriffinRenderer(EntityRendererFactory.Context context) {
        super(context, new GriffinModel());
        shadowRadius = 2.4f;
    }

    @Override
    protected float getDeathMaxRotation(GriffinEntity griffin) {
        // The death clip already rolls the rig and keeps it above the ground.
        return 0;
    }
}
