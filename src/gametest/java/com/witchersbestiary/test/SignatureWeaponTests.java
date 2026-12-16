package com.witchersbestiary.test;

import com.witchersbestiary.equipment.armory.SchoolBlades;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.equipment.armory.SchoolVenom;
import com.witchersbestiary.equipment.armory.SchoolWeaponEffects;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.signs.SignType;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

public final class SignatureWeaponTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName=ARENA)
    public void resonanceAndCrusherCommitOnHit(TestContext test) {
        var wolf = player(test);
        var blade = equip(wolf,"wolf_silver");
        var target = enemy(wolf,0,2);
        teach(wolf,SignType.IGNI);
        test.assertTrue(SignManager.cast(wolf,1) && SchoolBlades.glow(blade)==1,"Successful cast primes the rune");
        target.setFireTicks(0);
        target.setInvulnerable(true);
        hit(wolf,target);
        test.assertTrue(SchoolBlades.glow(blade)==1,"Rejected attack preserves Resonance");
        target.setInvulnerable(false);
        test.assertTrue(hit(wolf,target)>0 && SchoolBlades.glow(blade)==0 && target.isOnFire(),
                "Confirmed wolf hit triggers and consumes Resonance");
        target.discard();
        wolf.discard();

        var bear = player(test);
        var weapon = equip(bear,"bear_steel");
        mastercraft(bear,"bear");
        target = enemy(bear,0,2);
        var neighbor = enemy(bear,1,2);
        teach(bear,SignType.QUEN);
        test.assertTrue(SignManager.cast(bear,1),"Bear can cast Quen");
        var source = test.getWorld().getDamageSources().mobAttack(target);
        test.assertTrue(SignManager.protect(bear,source,5)==0 && SchoolBlades.glow(weapon)==3,
                "Five damage actually absorbed arms the runes");
        float before = neighbor.getHealth();
        test.assertTrue(com.witchersbestiary.equipment.armory.SchoolMastery.reduction(bear)>.11f,
                "Breaking Quen triggers the armor once while the sword stores the absorbed portion");
        test.assertTrue(hit(bear,target)>0 && neighbor.getHealth()<before && SchoolBlades.glow(weapon)==0,
                "Crusher hits a nearby enemy and consumes its energy");
        target.discard();
        neighbor.discard();
        bear.discard();
        test.complete();
    }

    @GameTest(templateName=ARENA)
    public void confirmedSequenceAndFailedCast(TestContext test) {
        var cat = player(test);
        equip(cat,"cat_steel");
        var target = enemy(cat,0,2);
        var neighbor = enemy(cat,1,2);
        var griffin = player(test);
        griffin.setPosition(griffin.getPos().add(6,0,0));
        equip(griffin,"griffin_silver");
        mastercraft(griffin,"griffin");
        var focusTarget = enemy(griffin,0,2);
        var catAttribute = cat.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_SPEED);
        var speedId = Identifier.of("witchersbestiary:blade_dance");
        for (int i=1;i<=4;i++) {
            int charges=i;
            test.runAtTick(4L*i,() -> {
                hit(cat,target);
                hit(cat,target);
                test.assertTrue(catAttribute.getModifier(speedId)!=null
                        && Math.abs(catAttribute.getModifier(speedId).value()-.035*charges)<.001,
                        "Same-tick contacts add a single charge");
                hit(griffin,focusTarget);
            });
        }
        test.runAtTick(20,() -> {
            float before = neighbor.getHealth();
            hit(cat,target);
            test.assertTrue(catAttribute.getModifier(speedId)==null && neighbor.getHealth()<before,
                    "Fifth cat hit spends charges and cleaves");
            for (int i=0;i<3;i++) com.witchersbestiary.equipment.armory.SchoolArmor.signCombo(griffin);
            test.assertTrue(!SignManager.cast(griffin,1),"An unlearned Sign is rejected");
            teach(griffin,SignType.QUEN);
            test.assertTrue(SignManager.cast(griffin,2),"Next legal cast succeeds");
            float passed = SignManager.protect(griffin,test.getWorld().getDamageSources().mobAttack(focusTarget),24);
            test.assertTrue(Math.abs(passed-4.32f)<.015f,"Sword adds 24% of base Quen to the master armor fourth-cast bonus exactly once");
            for (var entity : new LivingEntity[]{cat,target,neighbor,griffin,focusTarget}) entity.discard();
            test.complete();
        });
    }

    @GameTest(templateName=ARENA)
    public void griffinSwordFocusAddsToIgniDamageOnce(TestContext test) {
        var griffin = player(test);
        equip(griffin,"griffin_silver");
        mastercraft(griffin,"griffin");
        teach(griffin,SignType.IGNI);
        var chargeTarget = enemy(griffin,0,2);
        test.assertTrue(hit(griffin,chargeTarget)>0, "Griffin sword lands a real hit");
        chargeTarget.discard();

        var target = enemy(griffin,0,.7);
        var aim = target.getBoundingBox().getCenter().subtract(griffin.getEyePos());
        griffin.setYaw(0);
        griffin.setPitch((float)-Math.toDegrees(Math.atan2(aim.y,aim.horizontalLength())));
        float before = target.getHealth();
        float multiplier = com.witchersbestiary.equipment.armory.SchoolArmor.signDamage(griffin)+.06f;
        float expected = com.witchersbestiary.combat.StageCombatBalance.signDamage(target,SignType.IGNI,0,0,multiplier);
        test.assertTrue(SignManager.cast(griffin,1) && Math.abs(before-target.getHealth()-expected)<.001f,
                "Igni applies the existing Griffin armor and one sword charge to real health");
        test.assertTrue(Math.abs(SchoolWeaponEffects.signCast(griffin,SignType.IGNI)-1)<.001f,
                "The cast consumes Griffin focus exactly once");
        target.discard(); griffin.discard(); test.complete();
    }

    @GameTest(templateName=ARENA)
    public void sharedVenomAndBombElixirOil(TestContext test) {
        var viper = player(test);
        test.getWorld().onPlayerConnected(viper);
        equip(viper,"viper_silver");
        var victim = enemy(viper,0,2);
        for(int i=1;i<=3;i++) {
            int count=i;
            test.runAtTick(i*4L,() -> {
                hit(viper,victim);
                test.assertTrue(SchoolVenom.active(victim)==(count==3),"Venom threshold reached on third confirmed hit");
            });
        }
        test.runAtTick(16,() -> {
            float before=victim.getHealth();
            victim.heal(4);
            test.assertTrue(Math.abs(victim.getHealth()-before-2.2f)<.01,"Venom reduces healing");
            var manticore = player(test);
            manticore.setPosition(manticore.getPos().add(6,0,0));
            equip(manticore,"manticore_steel");
            mastercraft(manticore,"manticore");
            var ghoul=com.witchersbestiary.entity.ModEntities.GHOUL.create(test.getWorld());
            ghoul.setAiDisabled(true);
            ghoul.setNoGravity(true);
            ghoul.refreshPositionAfterTeleport(manticore.getPos().add(0,0,2));
            ghoul.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
            ghoul.setHealth(100);
            test.getWorld().spawnEntity(ghoul);
            float ordinary=hit(manticore,ghoul);
            manticore.getInventory().setStack(7,ModItems.NECROPHAGE_OIL.getDefaultStack());
            manticore.addStatusEffect(new StatusEffectInstance(ModEffects.NECROPHAGE_HUNTER,100));
            ghoul.timeUntilRegen=0;
            ((com.witchersbestiary.alchemy.WitcherBombItem)ModItems.BOMBS.getFirst())
                    .detonate(test.getWorld(),manticore,ghoul.getPos());
            test.runAtTick(24,()->{
                float prepared=hit(manticore,ghoul);
                test.assertTrue(ordinary>0 && prepared>ordinary*1.5f,"Oil, hunter elixir and bomb mark augment the attack");
                test.assertTrue(com.witchersbestiary.alchemy.InventoryOils.charges(manticore.getInventory().getStack(7))==39,
                        "Catalyst consumes one ordinary oil charge");
                manticore.discard();
                ghoul.discard();
            });
        });
        float[] afterHealing = new float[1];
        test.runAtTick(26,() -> afterHealing[0]=victim.getHealth());
        test.runAtTick(34,() -> {
            test.assertTrue(victim.getHealth() < afterHealing[0],"Periodic venom damage is delivered");
            test.getWorld().removePlayer(viper,net.minecraft.entity.Entity.RemovalReason.DISCARDED);
            victim.discard();
            test.complete();
        });
    }

    @GameTest(templateName=ARENA)
    public void viperSwordAndMasterArmorFillOnePool(TestContext test) {
        var player=player(test);
        equip(player,"viper_steel");
        mastercraft(player,"viper");
        var victim=ModEntities.GHOUL.create(test.getWorld());
        victim.setAiDisabled(true);
        victim.setNoGravity(true);
        victim.refreshPositionAfterTeleport(player.getPos().add(0,0,2));
        victim.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        victim.setHealth(100);
        test.getWorld().spawnEntity(victim);
        test.runAtTick(4,()->{
            hit(player,victim);
            hit(player,victim);
            test.assertTrue(!SchoolVenom.active(victim),"One swing deposits two shared charges at most");
        });
        test.runAtTick(8,()->{
            hit(player,victim);
            test.assertTrue(SchoolVenom.active(victim) && !victim.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.POISON),
                    "Two combined hits cross one venom threshold without a second poison effect");
            victim.discard();
            player.discard();
            test.complete();
        });
    }

    private static void mastercraft(ServerPlayerEntity player,String school) {
        var slots = new net.minecraft.entity.EquipmentSlot[]{net.minecraft.entity.EquipmentSlot.HEAD,
                net.minecraft.entity.EquipmentSlot.CHEST,net.minecraft.entity.EquipmentSlot.LEGS,net.minecraft.entity.EquipmentSlot.FEET};
        var pieces = new String[]{"helmet","chestplate","leggings","boots"};
        for (int i=0;i<slots.length;i++) player.equipStack(slots[i],Registries.ITEM.get(
                Identifier.of("witchersbestiary",school+"_mastercrafted_"+pieces[i])).getDefaultStack());
    }

    private static ServerPlayerEntity player(TestContext test) {
        var player=SignFormsTests.player(test);
        player.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_SPEED).setBaseValue(100);
        return player;
    }

    private static ItemStack equip(ServerPlayerEntity player,String name) {
        ItemStack blade=Registries.ITEM.get(Identifier.of("witchersbestiary",name+"_sword")).getDefaultStack();
        player.getInventory().setStack(player.getInventory().selectedSlot,blade);
        return blade;
    }

    private static void teach(ServerPlayerEntity player,SignType sign) {
        var state=SignManager.state(player);
        state.learn(sign);
        state.select(sign);
    }

    private static LivingEntity enemy(ServerPlayerEntity owner,double x,double z) {
        var target=EntityType.HUSK.create(owner.getServerWorld());
        target.setAiDisabled(true);
        target.setNoGravity(true);
        target.refreshPositionAfterTeleport(owner.getPos().add(x,0,z));
        target.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
        target.getAttributeInstance(EntityAttributes.GENERIC_ARMOR).setBaseValue(0);
        target.setHealth(100);
        owner.getServerWorld().spawnEntity(target);
        return target;
    }

    private static float hit(ServerPlayerEntity player,LivingEntity target) {
        player.setOnGround(true);
        player.setSprinting(true);
        player.fallDistance=0;
        // The isolated mock player does not tick between scheduled fixture actions.
        for(int tick=0;tick<4;tick++)player.tick();
        target.timeUntilRegen=0;
        float before=target.getHealth();
        player.attack(target);
        target.setVelocity(Vec3d.ZERO);
        return before-target.getHealth();
    }
}
