package com.witchersbestiary.test;

import com.witchersbestiary.combat.StageCombatBalance;
import com.witchersbestiary.signs.*;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.*;
import net.minecraft.util.Identifier;

public final class SignReforgedTests implements FabricGameTest {
    private static final String ARENA = "witchersbestiary:village_board_arena";
    private final SignTests fixtures = new SignTests();

    private static void intent(ServerPlayerEntity player, long sequence, int action, int sign) {
        try {
            var method = SignManager.class.getDeclaredMethod("runtime", ServerPlayerEntity.class);
            method.setAccessible(true);
            var runtime = method.invoke(null, player);
            var field = runtime.getClass().getDeclaredField("session");
            field.setAccessible(true);
            SignManager.intent(player, new SignPackets.Intent((UUID) field.get(runtime), sequence, action, sign,
                player.getWorld().getRegistryKey().getValue().toString()));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void unlockAndEquip(TestContext c, ServerPlayerEntity player, SignType sign) {
        var state = SignManager.state(player);
        state.select(sign);
        if (FabricLoader.getInstance().isModLoaded("puffish_skills")) {
            var category = net.puffish.skillsmod.api.SkillsAPI
                .getCategory(Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow();
            var node = category.getSkill(SignTechniques.specialization(sign)).orElseThrow();
            intent(player, 1, 5, sign.ordinal() * 16 + 9);
            c.assertTrue(state.form(sign, 1) == 0, "Locked specialization is rejected by server");
            node.unlock(player);
        } else {
            state.award(100);
            for (var upgrade : SignPlayerState.Upgrade.values()) state.upgrade(sign, upgrade);
            c.assertTrue(state.unlock(sign, 2), "Fallback branch has its existing unlock path");
        }
        intent(player, 2, 5, sign.ordinal() * 16 + 9);
        c.assertTrue(state.form(sign, 1) == 4 && SignPlayerState.read(state.write()).form(sign, 1) == 4,
            "Unlocked hold slot persists in per-player data");
    }

    @GameTest(templateName=ARENA)
    public void igniScalesAndHitsVanillaHostiles(TestContext c) {
        var player = fixtures.player(c);
        var zombie = fixtures.target(c, player);
        var skeleton = EntityType.SKELETON.create(c.getWorld());
        skeleton.refreshPositionAndAngles(player.getX()+1, player.getY(), player.getZ()+3, 180, 0);
        skeleton.setAiDisabled(true);
        skeleton.setNoGravity(true);
        c.getWorld().spawnEntity(skeleton);
        c.assertTrue(Math.abs(StageCombatBalance.signDamage(zombie, SignType.IGNI, 0, 0, 1) - 5.4f) < .001,
            "Exact zombie raw damage");
        c.assertTrue(Math.abs(StageCombatBalance.signDamage(zombie, SignType.IGNI, 0, 1, 1) - 6.3f) < .001,
            "Upgrade raises flat and max-health damage");
        intent(player, 1, SignPackets.PRESS, SignType.IGNI.ordinal());
        intent(player, 2, SignPackets.RELEASE, SignType.IGNI.ordinal());
        c.assertTrue(zombie.getHealth()<16 && skeleton.getHealth()<16, "Igni burst hits zombie and skeleton");
        zombie.discard(); skeleton.discard(); player.discard(); c.complete();
    }

    @GameTest(templateName=ARENA, batchId="igni-hit-volume")
    public void closeIgniHitsTheBodyAndRespectsCover(TestContext c) {
        for (int form : new int[]{0, 1, 3}) {
            var player = fixtures.player(c);
            var zombie = fixtures.target(c, player);
            zombie.setBaby(false);
            zombie.setPosition(player.getPos().add(0, 0, .55));
            var covered = fixtures.target(c, player);
            covered.setPosition(player.getPos().add(1, 0, 3));
            var wall = player.getBlockPos().add(1, 0, 2);
            for (int y = 0; y < 3; y++)
                c.getWorld().setBlockState(wall.up(y), net.minecraft.block.Blocks.STONE.getDefaultState());
            var aim = zombie.getBoundingBox().getCenter().subtract(player.getEyePos());
            player.setPitch((float)-Math.toDegrees(Math.atan2(aim.y, aim.horizontalLength())));
            var tree = net.puffish.skillsmod.api.SkillsAPI
                .getCategory(Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow();
            tree.getSkill("igni_power").orElseThrow().unlock(player);
            if (form != 0) {
                tree.getSkill("igni_technique_" + form).orElseThrow().unlock(player);
                intent(player, 1, 5, form);
            }
            zombie.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ARMOR).setBaseValue(0);
            float before = zombie.getHealth();
            float expected = StageCombatBalance.signDamage(zombie, SignType.IGNI, form, 1, 1);
            intent(player, 2, SignPackets.PRESS, SignType.IGNI.ordinal());
            intent(player, 3, SignPackets.RELEASE, SignType.IGNI.ordinal());
            c.assertTrue(Math.abs(before - zombie.getHealth() - expected) < .001f && zombie.isOnFire(),
                "Igni form " + form + " must apply its ranked damage on the aimed body");
            c.assertTrue(covered.getHealth() == 20 && !covered.isOnFire(), "Cover blocks Igni form " + form);
            zombie.discard(); covered.discard(); player.discard();
        }
        c.complete();
    }

    @GameTest(templateName=ARENA)
    public void igniRespectsKatakanFormAndBurnOwner(TestContext c) {
        var p=fixtures.player(c);
        var katakan=com.witchersbestiary.entity.ModEntities.KATAKAN.create(c.getWorld());
        katakan.refreshPositionAndAngles(p.getX(),p.getY(),p.getZ()+2.5,180,0);
        katakan.setAiDisabled(true);
        katakan.setPersistent();
        c.getWorld().spawnEntity(katakan);
        float max=katakan.getMaxHealth();
        katakan.setHealth(max*.62f);
        float before=katakan.getHealth();
        intent(p,1,SignPackets.PRESS,SignType.IGNI.ordinal());
        intent(p,2,SignPackets.RELEASE,SignType.IGNI.ordinal());
        c.assertTrue(katakan.getHealth()<before&&katakan.isOnFire(),"Real Igni tap damages and ignites beast form");
        if(katakan.getHealth()>=max*.55f)katakan.setHealth(max*.50f);
        c.assertTrue(katakan.beginBatForm()&&katakan.getHealth()==8,"The same burning entity enters its eight HP bat form");
        p.changeGameMode(net.minecraft.world.GameMode.SPECTATOR);
        c.assertTrue(!katakan.damage(c.getWorld().getDamageSources().onFire(),3)
                &&katakan.isBatForm()&&katakan.getHealth()==8&&!katakan.isOnFire(),
                "An invalid Igni owner cannot damage or intercept the transformed Katakan");
        katakan.discard(); p.discard(); c.complete();
    }

    @GameTest(templateName=ARENA)
    public void igniCapsThePercentComponentAgainstBosses(TestContext c) {
        var boss=com.witchersbestiary.entity.ModEntities.HIGHER_VAMPIRE.create(c.getWorld());
        boss.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(1024);
        float damage=StageCombatBalance.signDamage(boss,SignType.IGNI,0,3,8);
        double cap=com.witchersbestiary.config.ModConfig.signBossPercentCap();
        double expected=StageCombatBalance.signFlat(SignType.IGNI,0,3)*8*Math.sqrt(.5)+cap;
        c.assertTrue(Math.abs(damage-expected)<.001,"Boss HP never bypasses the separate percent damage cap");
        c.complete();
    }

    @GameTest(templateName=ARENA, tickLimit=95)
    public void firestormUsesOneBudgetAndHoldDoesNotAlsoCastTap(TestContext c) {
        var player = fixtures.player(c);
        var untrack = SignTests.trackOnline(player);
        var zombie = fixtures.target(c, player);
        zombie.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ARMOR).setBaseValue(0);
        unlockAndEquip(c, player, SignType.IGNI);
        intent(player, 3, SignPackets.PRESS, SignType.IGNI.ordinal());
        c.runAtTick(6, () -> intent(player, 4, SignPackets.KEEP_HOLD, SignType.IGNI.ordinal()));
        c.runAtTick(11, () -> {
            intent(player, 5, SignPackets.RELEASE, SignType.IGNI.ordinal());
            c.assertTrue(zombie.getHealth()<20 && zombie.getHealth()>16 && !zombie.isOnFire(),
                "Hold emits one storm pulse without the burst");
        });
        c.runAtTick(88, () -> {
            untrack.run();
            c.assertTrue(zombie.getHealth()>10 && zombie.getHealth()<15, "Exposure uses one finite budget");
            zombie.discard(); player.discard(); c.complete();
        });
    }

    @GameTest(templateName=ARENA, tickLimit=45)
    public void heldQuenChargesAndReleases(TestContext c) {
        var player = fixtures.player(c);
        var untrack = SignTests.trackOnline(player);
        unlockAndEquip(c, player, SignType.QUEN);
        intent(player, 3, SignPackets.PRESS, SignType.QUEN.ordinal());
        c.runAtTick(6, () -> intent(player, 4, SignPackets.KEEP_HOLD, SignType.QUEN.ordinal()));
        c.runAtTick(11, () -> {
            untrack.run();
            var damage = c.getWorld().getDamageSources().generic();
            var state = SignManager.state(player);
            var remaining = state.concentration();
            c.assertTrue(remaining<55 && SignManager.protect(player, damage, 3)==0
                && SignManager.protect(player, damage, 3)==0 && state.concentration()<remaining,
                "Sustained guard pays to absorb repeated hits");
            intent(player, 5, SignPackets.RELEASE, SignType.QUEN.ordinal());
            c.assertTrue(SignManager.protect(player, damage, 3)==3 && state.cooldown(SignType.QUEN)>0,
                "Release ends protection while preserving cooldown");
            player.discard(); c.complete();
        });
    }

    @GameTest(templateName=ARENA, tickLimit=85)
    public void axiiPvPDropsSelectedStackOnce(TestContext c) {
        var caster = fixtures.player(c);
        var victim = fixtures.player(c);
        victim.refreshPositionAndAngles(caster.getX(), caster.getY(), caster.getZ()+3, 180, 0);
        victim.getInventory().setStack(0, new ItemStack(Items.DIAMOND, 64));
        unlockAndEquip(c, caster, SignType.AXII);
        boolean pvp = caster.getServer().isPvpEnabled();
        caster.getServer().setPvpEnabled(false);
        try {
            c.assertTrue(!SignManager.cast(caster, 1, 1), "PvP disabled prevents targeting");
        } finally {
            caster.getServer().setPvpEnabled(pvp);
        }
        caster.getServer().setPvpEnabled(true);
        try {
            c.assertTrue(SignManager.cast(caster, 2, 1), "PvP permits casting at the target");
            c.assertTrue(SignManager.disarmed(victim) && victim.hasStatusEffect(StatusEffects.SLOWNESS),
                "Eligible player is briefly disarmed and slowed");
            c.assertTrue(!SignManager.cast(caster, 3, 1), "Caster cannot reapply during cooldown");
            c.assertTrue(!caster.damage(c.getWorld().getDamageSources().playerAttack(victim), 4),
                "The disarmed player's attributed melee damage is rejected");
            c.assertTrue(victim.getMainHandStack().isEmpty() && c.getWorld().getEntitiesByClass(
                net.minecraft.entity.ItemEntity.class, victim.getBoundingBox().expand(4),
                item -> item.getStack().isOf(Items.DIAMOND)).stream().mapToInt(item -> item.getStack().getCount()).sum() == 64,
                "Exactly one full stack leaves the selected slot");
        } finally {
            caster.getServer().setPvpEnabled(pvp);
        }
        c.runAtTick(45, () -> {
            caster.getServer().setPvpEnabled(true);
            try {
                c.assertTrue(!SignManager.disarmed(victim)
                    && caster.damage(c.getWorld().getDamageSources().playerAttack(victim), 4),
                    "Offensive actions recover after the disable expires");
            } finally {
                caster.getServer().setPvpEnabled(pvp);
            }
            caster.discard(); victim.discard(); c.complete();
        });
    }

    @GameTest(templateName=ARENA)
    public void installedSkillTreesKeepSeparatePoints(TestContext c) {
        if (FabricLoader.getInstance().isModLoaded("puffish_skills")) {
            var player = fixtures.player(c);
            var api = net.puffish.skillsmod.api.SkillsAPI.getCategory(Identifier.of("witchersbestiary:mastery_of_signs")).orElseThrow();
            var rpg = net.puffish.skillsmod.api.SkillsAPI.getCategory(Identifier.of("skill_tree_rpgs:weapon_skills"));
            c.assertTrue(api.streamSkills().count()==75,"All 75 Mastery of Signs nodes register on the real API");
            api.addExtraPoints(player, 3);
            var root = api.getSkill("intensity").orElseThrow();
            var branch = api.getSkill("igni_power").orElseThrow();
            c.assertTrue(root.getState(player)==net.puffish.skillsmod.api.Skill.State.AFFORDABLE
                && branch.getState(player)==net.puffish.skillsmod.api.Skill.State.LOCKED, "Tree points and prerequisites");
            root.unlock(player);
            c.assertTrue(branch.getState(player)==net.puffish.skillsmod.api.Skill.State.AFFORDABLE
                && api.getPointsLeft(player)==2, "Root consumes one point and reveals branch");
            c.assertTrue(rpg.isEmpty() || rpg.get().getExtraPoints(player)==0, "RPG tree uses independent points");
            player.discard();
        }
        c.complete();
    }
}
