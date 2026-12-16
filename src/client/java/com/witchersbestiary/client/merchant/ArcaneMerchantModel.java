package com.witchersbestiary.client.merchant;

import com.witchersbestiary.merchant.ArcaneMerchant;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.GeoModel;

final class ArcaneMerchantModel extends GeoModel<ArcaneMerchant> {
    private static final Identifier GEOMETRY = Identifier.of("witchersbestiary:geo/arcane_merchant.geo.json");
    private static final Identifier ANIMATION = Identifier.of("witchersbestiary:animations/arcane_merchant.animation.json");
    private static final Identifier[] TEXTURES = {
            Identifier.of("witchersbestiary:textures/entity/arcane_merchant.png"),
            Identifier.of("witchersbestiary:textures/entity/arcane_merchant_herbalist.png"),
            Identifier.of("witchersbestiary:textures/entity/arcane_merchant_relic.png")
    };
    private static final String[] LIDS = {"lid_left", "lid_right"};
    private static final String[] EQUIPMENT = {"outfit_northern","outfit_herbalist","outfit_relic"};

    @Override public Identifier getModelResource(ArcaneMerchant entity) { return GEOMETRY; }
    @Override public Identifier getTextureResource(ArcaneMerchant entity) { return TEXTURES[entity.outfit().ordinal()]; }
    @Override public Identifier getAnimationResource(ArcaneMerchant entity) { return ANIMATION; }

    @Override public void setCustomAnimations(ArcaneMerchant entity, long instance, AnimationState<ArcaneMerchant> state) {
        super.setCustomAnimations(entity, instance, state);
        int outfit = entity.outfit().ordinal();
        var rig = getAnimationProcessor();
        for (int i=0; i<EQUIPMENT.length; i++) rig.getBone(EQUIPMENT[i]).setHidden(i != outfit);
        var gaze = rig.getBone("look");
        var facing = state.getData(DataTickets.ENTITY_MODEL_DATA);
        gaze.setRotX(facing == null ? 0 : MathHelper.clamp(facing.headPitch(),-25,23)*MathHelper.RADIANS_PER_DEGREE);
        gaze.setRotY(facing == null ? 0 : MathHelper.clamp(facing.netHeadYaw(),-42,42)*MathHelper.RADIANS_PER_DEGREE);

        int offset = Math.floorMod(entity.getId() * 23, 103);
        float age = entity.age + state.getPartialTick() + offset;
        float breath = .52f + .38f * MathHelper.sin(age * .091f) + .10f * MathHelper.sin(age * .203f + .6f);
        float depth = MathHelper.clamp(1 - entity.groundSpeed() * 6, .24f, 1);
        var torso = rig.getBone("torso");
        torso.setScaleY(1 + breath * depth * .017f);
        torso.setScaleZ(1 + breath * depth * .044f);

        int cycle = (int)(age / 94);
        float blink = age % 94 - (12 + Math.floorMod(cycle * 41 + offset, 57));
        for (int i=0; i<LIDS.length; i++) {
            float t = blink - i * .22f;
            float closed = MathHelper.clamp(Math.min(t / 1.3f, (4.4f - t) / 1.7f), 0, 1);
            var lid = rig.getBone(LIDS[i]);
            lid.setHidden(closed < .12f);
            lid.setScaleY(Math.max(.12f, closed));
        }
    }
}
