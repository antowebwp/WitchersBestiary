package com.witchersbestiary.client;

import com.witchersbestiary.entity.monster.DrownerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.GeoModel;

public final class DrownerModel extends GeoModel<DrownerEntity> {
    private static final String[] LIDS = {"lid_left", "lid_right"};

    @Override public Identifier getModelResource(DrownerEntity entity) {
        return Identifier.of("witchersbestiary", "geo/drowner.geo.json");
    }

    @Override public Identifier getTextureResource(DrownerEntity entity) {
        return Identifier.of("witchersbestiary", "textures/entity/drowner.png");
    }

    @Override public Identifier getAnimationResource(DrownerEntity entity) {
        return Identifier.of("witchersbestiary", "animations/drowner.animation.json");
    }

    @Override public void setCustomAnimations(DrownerEntity entity, long instance, AnimationState<DrownerEntity> state) {
        super.setCustomAnimations(entity, instance, state);
        var processor = getAnimationProcessor();
        var data = state.getData(DataTickets.ENTITY_MODEL_DATA);
        boolean tracking = entity.isAlive() && !entity.trackedStun() && data != null;
        float turn = tracking ? MathHelper.wrapDegrees(entity.getBodyYaw() - entity.prevBodyYaw) : 0;
        float yaw = tracking ? MathHelper.clamp(data.netHeadYaw(), -27, 27) : 0;
        float pitch = tracking ? MathHelper.clamp(data.headPitch(), -22, 23) : 0;
        var look = processor.getBone("look");
        look.setRotY((yaw + MathHelper.clamp(turn * .5f, -9, 9)) * MathHelper.RADIANS_PER_DEGREE);
        look.setRotX(pitch * MathHelper.RADIANS_PER_DEGREE);
        var steering = processor.getBone("steering");
        steering.setRotY(MathHelper.clamp(-turn * .52f, -9, 9) * MathHelper.RADIANS_PER_DEGREE);
        boolean afloat = switch (entity.waterPose()) {
            case STROKE, TREAD -> true;
            default -> false;
        };
        steering.setRotX((afloat ? pitch * .35f : 0) * MathHelper.RADIANS_PER_DEGREE);
        steering.setRotZ((afloat ? MathHelper.clamp(turn, -9, 9) : 0) * MathHelper.RADIANS_PER_DEGREE);

        var actions = entity.getAnimatableInstanceCache().getManagerForId(instance)
                .getAnimationControllers().get("action");
        boolean acting = actions != null && actions.getTriggeredAnimation() != null;
        float age = entity.age + state.getPartialTick() + Math.floorMod(entity.getId() * 37, 113);
        float breath = .48f + .40f * MathHelper.sin(age * .185f) + .12f * MathHelper.sin(age * .29f + 1.2f);
        float depth = !entity.isAlive() || entity.trackedStun() || acting ? 0
                : entity.isSwimming() ? .23f : state.isMoving() ? .58f : 1;
        var ribs = processor.getBone("ribcage");
        ribs.setScaleX(1 + breath * depth * .10f);
        ribs.setScaleY(1 + breath * depth * .035f);
        ribs.setScaleZ(1 + breath * depth * .18f);

        int cycle = (int) (age / 71);
        float time = age % 71 - (9 + Math.floorMod(cycle * 47 + entity.getId() * 13, 45));
        for (int i = 0; i < LIDS.length; i++) {
            var lid = processor.getBone(LIDS[i]);
            float phase = time - i * .25f;
            float blink = !entity.isAlive() ? 1 : acting ? 0
                    : MathHelper.clamp(Math.min(phase / 1.55f, (5.5f - phase) / 2.1f), 0, 1);
            lid.setHidden(blink < .18f);
            lid.setPosY((1 - blink) * .57f);
        }
    }
}
