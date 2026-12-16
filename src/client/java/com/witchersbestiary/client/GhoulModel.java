package com.witchersbestiary.client;

import com.witchersbestiary.entity.monster.GhoulEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.GeoModel;

public final class GhoulModel extends GeoModel<GhoulEntity> {
    private static final String[] LIDS = {"lid_left", "lid_right"};

    @Override public Identifier getModelResource(GhoulEntity entity) {
        return Identifier.of("witchersbestiary", "geo/ghoul.geo.json");
    }

    @Override public Identifier getTextureResource(GhoulEntity entity) {
        return Identifier.of("witchersbestiary", "textures/entity/ghoul.png");
    }

    @Override public Identifier getAnimationResource(GhoulEntity entity) {
        return Identifier.of("witchersbestiary", "animations/ghoul.animation.json");
    }

    @Override
    public void setCustomAnimations(GhoulEntity ghoul, long instance, AnimationState<GhoulEntity> state) {
        super.setCustomAnimations(ghoul, instance, state);
        var processor = getAnimationProcessor();
        var controller = ghoul.getAnimatableInstanceCache().getManagerForId(instance)
                .getAnimationControllers().get("action");
        boolean acting = controller != null && controller.getTriggeredAnimation() != null;
        boolean responsive = ghoul.isAlive() && !ghoul.trackedStun() && !acting;
        var direction = state.getData(DataTickets.ENTITY_MODEL_DATA);
        var look = processor.getBone("look");
        look.setRotX(responsive && direction != null
                ? MathHelper.clamp(direction.headPitch(), -15, 19) * MathHelper.RADIANS_PER_DEGREE : 0);
        look.setRotY(responsive && direction != null
                ? MathHelper.clamp(direction.netHeadYaw(), -25, 25) * MathHelper.RADIANS_PER_DEGREE : 0);

        int phaseOffset = Math.floorMod(ghoul.getId() * 17, 79);
        float clock = ghoul.age + state.getPartialTick() + phaseOffset;
        float breath = .53f + .32f * MathHelper.sin(clock * .16f) + .15f * MathHelper.sin(clock * .31f + .8f);
        float weight = responsive ? MathHelper.clamp(1f - ghoul.groundSpeed() * 3, .22f, 1) : 0;
        var ribs = processor.getBone("ribs");
        ribs.setScaleX(1 + .068f * breath * weight);
        ribs.setScaleY(1 + .036f * breath * weight);
        ribs.setScaleZ(1 + .025f * breath * weight);

        int cycle = (int) (clock / 83);
        float blinkTime = clock % 83 - (14 + Math.floorMod(cycle * 31 + phaseOffset, 52));
        for (int i = 0; i < LIDS.length; i++) {
            var lid = processor.getBone(LIDS[i]);
            float phase = blinkTime - i * .3f;
            float blink = !ghoul.isAlive() ? 1 : !responsive ? 0
                    : MathHelper.clamp(Math.min(phase / 1.2f, (4.8f - phase) / 2), 0, 1);
            lid.setHidden(blink < .16f);
            lid.setPosY((1 - blink) * .56f);
        }
    }
}
