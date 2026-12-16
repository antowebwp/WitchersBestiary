package com.witchersbestiary.client;
import com.witchersbestiary.entity.monster.WraithEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.GeoModel;
public final class WraithModel extends GeoModel<WraithEntity>{
 @Override public Identifier getModelResource(WraithEntity e){return Identifier.of("witchersbestiary","geo/wraith.geo.json");}
 @Override public Identifier getTextureResource(WraithEntity e){return Identifier.of("witchersbestiary","textures/entity/wraith.png");}
 @Override public Identifier getAnimationResource(WraithEntity e){return Identifier.of("witchersbestiary","animations/wraith.animation.json");}
 @Override
 public void setCustomAnimations(WraithEntity entity,long id,AnimationState<WraithEntity> state){
  super.setCustomAnimations(entity,id,state);
  var turn=getAnimationProcessor().getBone("shroud_turn");
  if(turn==null)return;
  float yawStep=MathHelper.wrapDegrees(entity.bodyYaw-entity.prevBodyYaw);
  float trail=entity.isAlive()?MathHelper.clamp(yawStep*.65f,-12,12)*MathHelper.RADIANS_PER_DEGREE:0;
  turn.setRotY(-trail);
  turn.setRotZ(trail*.36f);
 }
}
