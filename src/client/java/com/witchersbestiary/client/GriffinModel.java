package com.witchersbestiary.client;

import com.witchersbestiary.entity.monster.GriffinEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.GeoModel;

public final class GriffinModel extends GeoModel<GriffinEntity> {
    private static final String[] EYELIDS = {"lid_left", "lid_right"};

    @Override
    public Identifier getModelResource(GriffinEntity entity) {
        return Identifier.of("witchersbestiary", "geo/griffin.geo.json");
    }

    @Override
    public Identifier getTextureResource(GriffinEntity entity) {
        return Identifier.of("witchersbestiary", "textures/entity/griffin.png");
    }

    @Override
    public Identifier getAnimationResource(GriffinEntity entity) {
        return Identifier.of("witchersbestiary", "animations/griffin.animation.json");
    }

    @Override
    public void setCustomAnimations(GriffinEntity entity, long instance, AnimationState<GriffinEntity> state) {
        super.setCustomAnimations(entity, instance, state);
        var processor = getAnimationProcessor();
        var modelData = state.getData(DataTickets.ENTITY_MODEL_DATA);
        var look = processor.getBone("look");
        float yaw = modelData == null ? 0 : MathHelper.clamp(modelData.netHeadYaw(), -26, 26);
        float pitch = modelData == null ? 0 : MathHelper.clamp(modelData.headPitch(), -19, 19);
        look.setRotY(entity.isAlive() ? yaw * MathHelper.RADIANS_PER_DEGREE : 0);
        look.setRotX(entity.isAlive() ? pitch * MathHelper.RADIANS_PER_DEGREE : 0);

        float turn = MathHelper.wrapDegrees(entity.getBodyYaw() - entity.prevBodyYaw);
        processor.getBone("tail_turn").setRotY(entity.isAlive()
                ? MathHelper.clamp(-turn * .58f, -10, 10) * MathHelper.RADIANS_PER_DEGREE : 0);

        float lifetime = entity.age + state.getPartialTick() + Math.floorMod(entity.getId() * 37, 233);
        boolean heavy = entity.isAttacking() || entity.isEnraged();
        float pulse = (1 + MathHelper.sin(lifetime * (heavy ? .19f : .085f))) * .5f;
        var breast = processor.getBone("breast");
        breast.setScaleX(1 + (entity.isAlive() ? pulse * (heavy ? .085f : .05f) : 0));
        breast.setScaleZ(1 + (entity.isAlive() ? pulse * (heavy ? .13f : .075f) : 0));

        int interval = 105;
        int cycle = (int) (lifetime / interval);
        float blinkAge = lifetime % interval - (20 + Math.floorMod(cycle * 59 + entity.getId() * 11, 66));
        float blink = blinkAmount(blinkAge);
        if (Math.floorMod(cycle + entity.getId(), 5) == 0)
            blink = Math.max(blink, blinkAmount(blinkAge - 9));
        var controller = entity.getAnimatableInstanceCache().getManagerForId(instance)
                .getAnimationControllers().get("griffin");
        if (!entity.isAlive()) blink = 1;
        else if (controller != null && controller.getTriggeredAnimation() != null) blink = 0;
        for (String name : EYELIDS) {
            var lid = processor.getBone(name);
            lid.setHidden(blink <= 0);
            lid.setScaleY(Math.max(.01f, blink));
        }
    }

    private static float blinkAmount(float age) {
        float closure = MathHelper.clamp(Math.min(age / 1.65f, (5.1f - age) / 2.25f), 0, 1);
        return closure * closure * (3 - 2 * closure);
    }
}
