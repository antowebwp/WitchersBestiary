package com.witchersbestiary.entity.ai;

import com.witchersbestiary.combat.*;

import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import software.bernie.geckolib.animatable.GeoEntity;
import java.util.EnumSet;

/** Bounded path refresh and a telegraphed 6-tick windup, one hit per swing, optional second swing. */
public class ResponsiveMeleeGoal extends Goal {
    private final MobEntity mob;
    private final boolean combos;
    private LivingEntity swingTarget;
    private int age, end, repath;
    private boolean second, firstHit, secondHit;
    private net.minecraft.util.math.Vec3d facing=net.minecraft.util.math.Vec3d.ZERO;
    private CombatState state = CombatState.IDLE;
    private final CombatMotion motion=new CombatMotion();
    public ResponsiveMeleeGoal(MobEntity mob, boolean combos) {
        this.mob=mob; this.combos=combos; setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }
    public CombatState state() { return state; }
    @Override public boolean shouldRunEveryTick() { return true; }
    protected String swingAnimation(boolean followup) { return "attack"; }
    public boolean isSwinging() { return swingTarget != null; }
    @Override public boolean canStart() {
        return mob.isAlive() && !Stun.active(mob) && valid(mob.getTarget());
    }
    @Override public boolean shouldContinue() {
        return canStart() && (!isSwinging() || valid(swingTarget));
    }
    @Override public boolean canStop() { return !isSwinging(); }
    @Override public void stop() {
        if (isSwinging()) ((GeoEntity) mob).stopTriggeredAnim("action", swingAnimation(second && age >= 12));
        swingTarget = null;
        age = 0;
        state = CombatState.IDLE;
        mob.getNavigation().stop();
    }
    private boolean valid(LivingEntity target) {
        return target != null && target.isAlive() && target.getWorld() == mob.getWorld() && mob.canTarget(target);
    }
    @Override public void tick() {
        if (!shouldContinue()) { stop(); return; }
        var target = isSwinging() ? swingTarget : mob.getTarget();
        mob.getLookControl().lookAt(target,40,40);
        motion.sample(mob,target);
        if(age==0)CombatMotion.face(mob,motion.lead(target,3,.55),18);

        if(age>0) {
            int current=age++;
            boolean active=current>=6&&current<=8 || second&&current>=17&&current<=19;
            if(current<5||second&&current>10&&current<15)facing=CombatMotion.face(mob,motion.lead(target,2,.4),18);
            else CombatMotion.holdFacing(mob,facing);
            state=active?CombatState.ATTACK_ACTIVE:current<6 || second && current>9 && current<17?CombatState.ATTACK_WINDUP:CombatState.ATTACK_RECOVERY;
            if(active && !(current<10?firstHit:secondHit) && CombatMotion.contact(mob,target,facing,2.3,.1)) {
                mob.tryAttack(target);if(current<10)firstHit=true;else secondHit=true;
            }
            if(second && current==11) ((GeoEntity)mob).triggerAnim("action",swingAnimation(true));
            if(current>=end) {swingTarget=null;age=0;state=CombatState.CHASE;}
        } else if(CombatMotion.distance(mob,target)<=2.15 && CombatMotion.meleeHeight(mob,target) && mob.canSee(target)) {
            facing=net.minecraft.util.math.Vec3d.fromPolar(0,mob.getYaw());firstHit=secondHit=false; second=combos && mob.getRandom().nextFloat()<.55f; age=1; end=second?25:14; swingTarget=target;
            state=CombatState.ATTACK_WINDUP;
            ((GeoEntity)mob).triggerAnim("action",swingAnimation(false));
        } else state=mob.squaredDistanceTo(target)<9&&!mob.canSee(target)?CombatState.POSITIONING:CombatState.CHASE;
        // Keep closing distance during windup/recovery. Active swings lock aim, not an entire second of movement.
        boolean committed=age>5&&age<11||second&&age>15&&age<21;
        if(committed){repath=0;mob.getNavigation().stop();mob.setVelocity(0,mob.getVelocity().y,0);return;}
        if(--repath<=0) { repath=6; if(mob.squaredDistanceTo(target)>2.25||Math.abs(mob.getY()-target.getY())>=.9||!CombatMotion.meleeHeight(mob,target)||!mob.canSee(target)) {
            motion.pursue(mob,target,mob.isTouchingWater()?1.28:1.2);
        } else mob.getNavigation().stop(); }
    }
}
