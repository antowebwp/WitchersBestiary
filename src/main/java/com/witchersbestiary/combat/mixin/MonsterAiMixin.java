package com.witchersbestiary.combat.mixin;

import com.witchersbestiary.combat.*;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.data.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(MobEntity.class)
public abstract class MonsterAiMixin implements TargetStatus, Stun.Control, ProgressiveEntityAccess, com.witchersbestiary.contracts.procedural.ContractTargetAccess, com.witchersbestiary.lure.LureGoalAccess {
    @org.spongepowered.asm.mixin.Unique private boolean witcher$progressiveHasHealth;
    public boolean witcher$progressiveHasHealth(){return witcher$progressiveHasHealth;}
    public void witcher$progressiveMarkLoaded(){witcher$progressiveHasHealth=true;}
    @org.spongepowered.asm.mixin.Unique private long witcher$progressivePhase=-1;
    public long witcher$progressivePhase(){return witcher$progressivePhase;}
    public void witcher$progressivePhase(long phase){witcher$progressivePhase=Math.max(0,phase);}
    @Inject(method="writeCustomDataToNbt",at=@At("TAIL"))
    private void witcher$saveProgression(net.minecraft.nbt.NbtCompound n,CallbackInfo ci){if(witcher$progressivePhase>=0)n.putLong("WitcherContractProgressivePhase",witcher$progressivePhase);}
    @Inject(method="readCustomDataFromNbt",at=@At("TAIL"))
    private void witcher$readProgression(net.minecraft.nbt.NbtCompound n,CallbackInfo ci){witcher$progressiveHasHealth=n.contains("Health",net.minecraft.nbt.NbtElement.NUMBER_TYPE);witcher$progressivePhase=n.contains("WitcherContractProgressivePhase")?Math.max(0,n.getLong("WitcherContractProgressivePhase")):n.containsUuid("WbHunt")||n.containsUuid("WitcherNamedContract")?0:-1;}
    @org.spongepowered.asm.mixin.Unique private java.util.UUID witcher$contract;
    @org.spongepowered.asm.mixin.Unique private com.witchersbestiary.contracts.procedural.ProceduralCombat witcher$combat;
    public java.util.UUID witcher$contract(){return witcher$contract;}
    public com.witchersbestiary.contracts.procedural.ProceduralCombat witcher$combat(){return witcher$combat;}
    public void witcher$bind(java.util.UUID id,com.witchersbestiary.contracts.procedural.ProceduralCombat combat){witcher$contract=id;witcher$combat=combat;}
    @Inject(method="tick",at=@At("TAIL"))
    private void witcher$huntTick(CallbackInfo ci){if(witcher$combat!=null && !Stun.active((MobEntity)(Object)this))com.witchersbestiary.contracts.procedural.ProceduralHunts.tick((MobEntity)(Object)this);}
    @Inject(method="writeCustomDataToNbt",at=@At("TAIL"))
    private void witcher$saveHunt(net.minecraft.nbt.NbtCompound n,CallbackInfo ci){if(witcher$combat!=null&&witcher$contract!=null){n.putUuid("WitcherNamedContract",witcher$contract);n.put("WitcherNamedCombat",witcher$combat.write());}}
    @Inject(method="readCustomDataFromNbt",at=@At("TAIL"))
    private void witcher$readHunt(net.minecraft.nbt.NbtCompound n,CallbackInfo ci){if(n.containsUuid("WitcherNamedContract")&&n.contains("WitcherNamedCombat")){witcher$bind(n.getUuid("WitcherNamedContract"),com.witchersbestiary.contracts.procedural.ProceduralCombat.read(n.getCompound("WitcherNamedCombat")));}}
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final protected net.minecraft.entity.ai.goal.GoalSelector goalSelector;
    @org.spongepowered.asm.mixin.Unique private boolean witchersbestiary$lureGoalAdded;
    @Override public void witchersbestiary$addLureGoal(net.minecraft.entity.ai.goal.Goal goal){if(!witchersbestiary$lureGoalAdded){witchersbestiary$lureGoalAdded=true;goalSelector.add(2,goal);}}

    @Inject(method="initialize",at=@At("RETURN"))
    private void progressiveSpawn(net.minecraft.world.ServerWorldAccess world,net.minecraft.world.LocalDifficulty difficulty,net.minecraft.entity.SpawnReason reason,net.minecraft.entity.EntityData data,CallbackInfoReturnable<net.minecraft.entity.EntityData> cir){
        ProgressiveDifficulty.freshSpawn((MobEntity)(Object)this);
    }
    @org.spongepowered.asm.mixin.Unique
    private static final TrackedData<Integer> WB_STATUS = DataTracker.registerData(MobEntity.class, TrackedDataHandlerRegistry.INTEGER);

    @Inject(method="initDataTracker", at=@At("TAIL"))
    private void wb$initStatus(DataTracker.Builder builder, CallbackInfo ci) {
        builder.add(WB_STATUS, 0);
    }

    @Override public int wb$status() {
        return ((MobEntity)(Object)this).getDataTracker().get(WB_STATUS);
    }

    @Inject(method="tick", at=@At("TAIL"))
    private void wb$updateStatus(CallbackInfo ci) {
        var mob = (MobEntity)(Object)this;
        if (mob.getWorld().isClient) return;
        var stun = mob.getStatusEffect(com.witchersbestiary.registry.ModEffects.STUNNED);
        int ticks = stun == null ? 0 : Math.clamp(stun.getDuration(), 1, 65535);
        int status = (ticks << 16) | com.witchersbestiary.equipment.armory.SchoolVenom.meter(mob);
        if (status != wb$status()) mob.getDataTracker().set(WB_STATUS, status);
    }

    @Override public void wb$interruptGoals() {
        goalSelector.getGoals().stream().filter(g -> g.isRunning()).toList().forEach(g -> g.stop());
    }

    @Inject(method="tickNewAi", at=@At("HEAD"), cancellable=true)
    private void blockStunnedAi(CallbackInfo ci) {
        var mob=(MobEntity)(Object)this;
        if(com.witchersbestiary.signs.SignManager.calmed(mob)){mob.setTarget(null);mob.getNavigation().stop();ci.cancel();return;}
        if(Stun.active(mob)) {Stun.stop(mob);ci.cancel();}
    }
    @Inject(method="tryAttack", at=@At("HEAD"), cancellable=true)
    private void blockStunnedAttack(net.minecraft.entity.Entity target, CallbackInfoReturnable<Boolean> cir) {
        if(com.witchersbestiary.signs.SignManager.calmed((MobEntity)(Object)this)||Stun.active((MobEntity)(Object)this)) cir.setReturnValue(false);
    }
    @org.spongepowered.asm.mixin.Unique private long witchersbestiary$despawnGraceUntil=Long.MIN_VALUE;
    @Inject(method="checkDespawn",at=@At("HEAD"),cancellable=true)
    private void protectActiveMonster(CallbackInfo ci){
        var mob=(MobEntity)(Object)this;
        if(!MonsterDespawnPolicy.applies(mob)||mob.getWorld().isClient||mob.getWorld().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL||mob.isPersistent()||mob.cannotDespawn())return;
        long now=mob.getWorld().getTime();
        if(witchersbestiary$despawnGraceUntil==Long.MIN_VALUE)witchersbestiary$despawnGraceUntil=now+MonsterDespawnPolicy.idleTicks(mob);
        if(mob.hurtTime>0||MonsterDespawnPolicy.engaged(mob))witchersbestiary$despawnGraceUntil=Math.max(witchersbestiary$despawnGraceUntil,now+MonsterDespawnPolicy.COMBAT_GRACE);
        if(now<witchersbestiary$despawnGraceUntil){mob.setDespawnCounter(0);ci.cancel();}
    }
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="checkDespawn",at=@At(value="INVOKE",target="Lnet/minecraft/entity/SpawnGroup;getImmediateDespawnRange()I"))
    private int monsterHardRange(int original){return MonsterDespawnPolicy.applies((MobEntity)(Object)this)?MonsterDespawnPolicy.HARD_DISTANCE:original;}
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="checkDespawn",at=@At(value="INVOKE",target="Lnet/minecraft/entity/SpawnGroup;getDespawnStartRange()I"))
    private int monsterSoftRange(int original){return MonsterDespawnPolicy.applies((MobEntity)(Object)this)?MonsterDespawnPolicy.SOFT_DISTANCE:original;}
    @ModifyConstant(method="checkDespawn",constant=@Constant(intValue=600))
    private int monsterIdleDelay(int original){var mob=(MobEntity)(Object)this;return MonsterDespawnPolicy.applies(mob)?MonsterDespawnPolicy.idleTicks(mob):original;}
    @Inject(method="writeCustomDataToNbt",at=@At("TAIL"))
    private void saveDespawnGrace(net.minecraft.nbt.NbtCompound n,CallbackInfo ci){
        var mob=(MobEntity)(Object)this;if(!MonsterDespawnPolicy.applies(mob))return;
        long left=witchersbestiary$despawnGraceUntil==Long.MIN_VALUE?MonsterDespawnPolicy.idleTicks(mob):witchersbestiary$despawnGraceUntil-mob.getWorld().getTime();
        n.putLong("WitcherDespawnGrace",Math.clamp(left,0,MonsterDespawnPolicy.idleTicks(mob)));
    }
    @Inject(method="readCustomDataFromNbt",at=@At("TAIL"))
    private void loadDespawnGrace(net.minecraft.nbt.NbtCompound n,CallbackInfo ci){
        var mob=(MobEntity)(Object)this;if(!MonsterDespawnPolicy.applies(mob))return;
        long left=n.contains("WitcherDespawnGrace")?Math.clamp(n.getLong("WitcherDespawnGrace"),0,MonsterDespawnPolicy.idleTicks(mob)):MonsterDespawnPolicy.idleTicks(mob);
        witchersbestiary$despawnGraceUntil=mob.getWorld().getTime()+left;
    }

}
