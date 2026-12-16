package com.witchersbestiary.client;
import com.witchersbestiary.entity.monster.InfernalBasiliskEntity;
import java.util.WeakHashMap;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.constant.DataTickets;
public final class InfernalBasiliskModel extends GeoModel<InfernalBasiliskEntity> {
    private static final String[] TAIL_BONES = {"tail_0", "tail_1", "tail_2", "tail_3"};
    private final WeakHashMap<InfernalBasiliskEntity, TailTurn> tailTurns = new WeakHashMap<>();
    @Override public Identifier getModelResource(InfernalBasiliskEntity e){return Identifier.of("witchersbestiary","geo/infernal_basilisk.geo.json");}
    @Override public Identifier getTextureResource(InfernalBasiliskEntity e){return Identifier.of("witchersbestiary","textures/entity/infernal_basilisk.png");}
    @Override public Identifier getAnimationResource(InfernalBasiliskEntity e){return Identifier.of("witchersbestiary","animations/infernal_basilisk.animation.json");}
    @Override public void setCustomAnimations(InfernalBasiliskEntity entity,long id,AnimationState<InfernalBasiliskEntity> state){
        super.setCustomAnimations(entity,id,state);
        var rig=getAnimationProcessor();
        rig.getBone("saddle").setHidden(!entity.isSaddled());
        rig.getBone("seat_crest").setHidden(entity.isSaddled());
        var look=rig.getBone("look");
        var angles=state.getData(DataTickets.ENTITY_MODEL_DATA);
        var controller=entity.getAnimatableInstanceCache().getManagerForId(id).getAnimationControllers().get("action");
        boolean active=controller!=null&&controller.getTriggeredAnimation()!=null;
        boolean relaxed=entity.isAlive()&&!active;
        updateTailTurn(entity, state.getPartialTick(), relaxed);
        look.setRotY(relaxed&&angles!=null?MathHelper.clamp(angles.netHeadYaw(),-24,24)*MathHelper.RADIANS_PER_DEGREE:0);
        look.setRotX(relaxed&&angles!=null?MathHelper.clamp(angles.headPitch(),-12,12)*MathHelper.RADIANS_PER_DEGREE:0);
        float time=entity.age+state.getPartialTick()+Math.floorMod(entity.getId()*31,149);
        float breath=entity.isAlive()?(1+MathHelper.sin(time*.072f))*.5f:0;
        rig.getBone("breast").setScaleX(1+breath*.07f);
        rig.getBone("breast").setScaleY(1+breath*.11f);
        int cycle=(int)(time/127);
        float phase=time%127-(29+Math.floorMod(cycle*41+entity.getId()*13,69));
        float blink=entity.isAlive()?(active?0:MathHelper.clamp(Math.min(phase*.68f,(5-phase)*.54f),0,1)):1;
        var left=rig.getBone("lid_left");
        var right=rig.getBone("lid_right");
        left.setHidden(blink<=0);
        right.setHidden(blink<=0);
        left.setScaleY(Math.max(.01f,blink));
        right.setScaleY(Math.max(.01f,blink));
    }

    private void updateTailTurn(InfernalBasiliskEntity entity, float partialTick, boolean locomotion) {
        // GeckoLib writes the clip pose first. Only locomotion receives this additive turn.
        if (!locomotion) {
            tailTurns.remove(entity);
            return;
        }

        var turn = tailTurns.computeIfAbsent(entity, ignored -> new TailTurn());
        turn.sample(entity);
        for (int segment = 0; segment < TAIL_BONES.length; segment++) {
            var bone = getAnimationProcessor().getBone(TAIL_BONES[segment]);
            float lag = MathHelper.lerp(partialTick, turn.previous[segment], turn.current[segment]);
            bone.setRotY(bone.getRotY() + lag * MathHelper.RADIANS_PER_DEGREE);
        }
    }

    private static final class TailTurn {
        private final float[] previous = new float[TAIL_BONES.length];
        private final float[] current = new float[TAIL_BONES.length];
        private int lastTick = -1;

        private void sample(InfernalBasiliskEntity entity) {
            if (lastTick == entity.age) return;
            if (entity.age != lastTick + 1) {
                java.util.Arrays.fill(previous, 0);
                java.util.Arrays.fill(current, 0);
                lastTick = entity.age;
                return;
            }

            System.arraycopy(current, 0, previous, 0, current.length);
            float change = MathHelper.wrapDegrees(entity.getBodyYaw() - entity.prevBodyYaw);
            // The entity renderer applies 180 - bodyYaw, so local lag uses the same sign as the turn.
            float goal = MathHelper.clamp(change * .82f, -8, 8);
            for (int segment = 0; segment < current.length; segment++) {
                // Sample the preceding segment from the previous tick to carry the turn down the chain.
                float incoming = segment == 0 ? goal : previous[segment - 1] * .9f;
                current[segment] = MathHelper.lerp(.42f, previous[segment], incoming);
            }
            lastTick = entity.age;
        }
    }
}
