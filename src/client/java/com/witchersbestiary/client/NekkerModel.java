package com.witchersbestiary.client;

import com.witchersbestiary.entity.monster.NekkerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.GeoModel;

public final class NekkerModel extends GeoModel<NekkerEntity> {
    private static final Identifier MODEL = Identifier.of("witchersbestiary", "geo/nekker.geo.json");
    private static final Identifier TEXTURE = Identifier.of("witchersbestiary", "textures/entity/nekker.png");
    private static final Identifier ANIMATION = Identifier.of("witchersbestiary", "animations/nekker.animation.json");
    private static final String[] MASKS = {"skull_horned", "skull_long", "skull_broken", "skull_heavy"};
    private static final String[] LIDS = {"lid_left", "lid_right"};

    @Override public Identifier getModelResource(NekkerEntity entity) { return MODEL; }
    @Override public Identifier getTextureResource(NekkerEntity entity) { return TEXTURE; }
    @Override public Identifier getAnimationResource(NekkerEntity entity) { return ANIMATION; }

    @Override public void setCustomAnimations(NekkerEntity entity, long instance, AnimationState<NekkerEntity> state) {
        super.setCustomAnimations(entity, instance, state);
        var processor = getAnimationProcessor();
        int skull = entity.headVariant().ordinal() - 1;
        for (int i = 0; i < MASKS.length; i++) processor.getBone(MASKS[i]).setHidden(i != skull);

        var controller = entity.getAnimatableInstanceCache().getManagerForId(instance)
                .getAnimationControllers().get("action");
        boolean relaxed = entity.isAlive() && !entity.trackedStun()
                && (controller == null || controller.getTriggeredAnimation() == null);
        var direction = state.getData(DataTickets.ENTITY_MODEL_DATA);
        var look = processor.getBone("look");
        look.setRotX(relaxed && direction != null
                ? MathHelper.clamp(direction.headPitch(), -19, 23) * MathHelper.RADIANS_PER_DEGREE : 0);
        look.setRotY(relaxed && direction != null
                ? MathHelper.clamp(direction.netHeadYaw(), -29, 29) * MathHelper.RADIANS_PER_DEGREE : 0);

        int offset = Math.floorMod(entity.getId() * 23, 83);
        float age = entity.age + state.getPartialTick() + offset;
        float breath = .52f + .31f * MathHelper.sin(age * .16f) + .17f * MathHelper.sin(age * .29f + 1);
        float depth = relaxed ? MathHelper.clamp(1 - entity.groundSpeed() * 3, .2f, 1) : 0;
        var ribs = processor.getBone("ribs");
        ribs.setScaleX(1 + .07f * breath * depth);
        ribs.setScaleY(1 + .03f * breath * depth);
        ribs.setScaleZ(1 + .04f * breath * depth);
        float blink = age % 77 - (12 + Math.floorMod((int)(age / 77) * 43 + offset, 48));
        for (int i = 0; i < LIDS.length; i++) {
            float phase = blink - i * .28f;
            float closed = !entity.isAlive() ? 1 : !relaxed ? 0
                    : MathHelper.clamp(Math.min(phase / 1.25f, (4.6f - phase) / 1.9f), 0, 1);
            var lid = processor.getBone(LIDS[i]);
            lid.setHidden(closed < .18f);
            lid.setPosY((1 - closed) * .44f);
        }
    }
}
