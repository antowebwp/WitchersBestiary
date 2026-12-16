package com.witchersbestiary.quest;

import com.mojang.authlib.GameProfile;
import com.witchersbestiary.signs.*;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.*;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;

public final class QuestHardeningTests implements FabricGameTest {
    static final String MILL = "witchersbestiary:blood_at_old_mill";
    private static final BlockPos GUARD = new BlockPos(126, -60, 103);
    private static final BlockPos CASTER = GUARD.north(2);

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe04c-layout", tickLimit = 120)
    public void locationValidationAndPersistence(TestContext test) throws Exception {
        var world = test.getWorld();
        var server = world.getServer();
        QuestDefinition quest;
        QuestNpc keeper;
        try (var input = getClass().getResourceAsStream("/quest-fixtures/anchored_practice.json");
             var profile = getClass().getResourceAsStream("/quest-fixtures/anchor_keeper.npc.json")) {
            quest = QuestCatalog.decode(Objects.requireNonNull(input));
            keeper = QuestNpc.parse(QuestJson.document(QuestCatalog.readSource(Objects.requireNonNull(profile))));
        }
        var profiles = Map.of(keeper.id(), keeper);
        var origin = test.getAbsolutePos(new BlockPos(2, 3, 2));
        var locations = QuestLocations.get(server);
        var at = QuestLocations.plan(world, origin, BlockRotation.CLOCKWISE_90, QuestLocations.Mode.TEMPLATE, quest);
        test.assertTrue(at.transform(new BlockPos(2, 0, 0)).equals(origin.south(2)), "Rotated coordinates");
        for (var pos : List.of(origin, origin.south(2), origin.south(4), origin.south(7))) {
            world.setBlockState(pos.down(), Blocks.STONE.getDefaultState());
            world.setBlockState(pos, Blocks.AIR.getDefaultState());
            world.setBlockState(pos.up(), Blocks.AIR.getDefaultState());
        }
        var occupied = origin.south(2);
        world.setBlockState(occupied, Blocks.DIAMOND_BLOCK.getDefaultState());
        rejects(test, () -> locations.prepare(world, quest, at, profiles), "Occupied template refused");
        test.assertTrue(world.getBlockState(occupied).isOf(Blocks.DIAMOND_BLOCK), "Existing block preserved");
        world.setBlockState(occupied, Blocks.AIR.getDefaultState());
        locations.prepare(world, quest, at, profiles);
        test.assertTrue(locations.bound(quest.id()) == null && world.isAir(occupied), "Preparation does not touch geometry");
        rejects(test, () -> locations.prepare(world, quest, at, profiles), "Duplicate reservation refused");
        locations.bind(server, quest, profiles);
        test.assertTrue(world.getBlockState(occupied).isOf(Blocks.CHISELED_STONE_BRICKS), "Template filled free air");
        var restored = QuestLocations.read(locations.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
        test.assertTrue(at.complete().equals(restored.bound(quest.id())), "Bound anchor round-trips exactly");
        rejects(test, () -> locations.bind(server, quest, profiles), "Installed scene cannot be duplicated");
        test.assertTrue(QuestScene.site(QuestJson.document("""
                {"site":{"dimension":"minecraft:overworld","x":9,"y":10,"z":11}}
                """), false).resolve(server).pos().equals(new BlockPos(9, 10, 11)), "Old absolute sites unchanged");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe04c-attribution", tickLimit = 280)
    public void boundDamageSourcesAndSigns(TestContext test) throws Exception {
        var world = test.getWorld();
        var guard = test.getAbsolutePos(new BlockPos(4, 3, 4));
        for (var pos : BlockPos.iterate(guard.add(-4, -1, -5), guard.add(4, -1, 4)))
            world.setBlockState(pos, Blocks.STONE.getDefaultState());
        var yrdenOwner = new java.util.concurrent.atomic.AtomicReference<ServerPlayerEntity>();
        var igniOwner = new java.util.concurrent.atomic.AtomicReference<ServerPlayerEntity>();
        test.runAtTick(100, () -> {
            var owner = player(test, UUID.randomUUID(), true);
            yrdenOwner.set(owner);
            var stranger = player(test, UUID.randomUUID(), false);
            var first = startBattle(test, owner, guard);
            var registry = world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.DAMAGE_TYPE);
            var ownArrow = new net.minecraft.entity.damage.DamageSource(registry.entryOf(DamageTypes.ARROW), first, owner);
            var foreignArrow = new net.minecraft.entity.damage.DamageSource(registry.entryOf(DamageTypes.ARROW), first, stranger);
            test.assertTrue(!first.damage(foreignArrow, 1000) && !first.damage(first.getDamageSources().fall(), 1000)
                    && !SignManager.enemy(stranger, first), "Foreign projectiles, foreign Axii targeting and fall damage are blocked");
            test.assertTrue(first.damage(ownArrow, 1000), "Owner-attributed projectile accepted");
            assertDefeated(test, owner, "projectile");

            var aard = startBattle(test, owner, guard);
            aard.setHealth(.01f);
            select(owner, SignType.AARD);
            test.assertTrue(SignManager.cast(owner, 1), "Cast Aard");
            assertDefeated(test, owner, "Aard");

            var quen = startBattle(test, owner, guard);
            quen.setHealth(.01f);
            var state = select(owner, SignType.QUEN);
            state.award(100);
            for (var upgrade : SignPlayerState.Upgrade.values()) state.upgrade(SignType.QUEN, upgrade);
            test.assertTrue(state.unlock(SignType.QUEN, 1) && state.equip(SignType.QUEN, 1, 1)
                    && SignManager.cast(owner, 2, 1), "Cast explosive Quen form");
            owner.timeUntilRegen = 0;
            owner.damage(owner.getDamageSources().mobAttack(quen), 30);
            assertDefeated(test, owner, "Quen explosion");

            var yrden = startBattle(test, owner, guard);
            yrden.setHealth(.01f);
            for (int tick = 0; tick < 65; tick++) state.tick();
            select(owner, SignType.YRDEN);
            test.assertTrue(SignManager.cast(owner, 3), "Cast Yrden");
        });
        test.runAtTick(128, () -> {
            var owner = yrdenOwner.get();
            assertDefeated(test, owner, "Yrden tick");
            track(owner, false);
            var caster = player(test, UUID.randomUUID(), true);
            igniOwner.set(caster);
            var igni = startBattle(test, caster, guard);
            igni.getAttributeInstance(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ARMOR).setBaseValue(0);
            igni.setHealth(com.witchersbestiary.combat.StageCombatBalance.signDamage(igni, SignType.IGNI, 0, 0, 1)
                    + SignManager.burnDamage(igni, caster) * .5f);
            select(caster, SignType.IGNI);
            test.assertTrue(SignManager.cast(caster, 1) && igni.isAlive() && igni.isOnFire(), "Direct Igni leaves the target burning");
        });
        test.runAtTick(198, () -> {
            var caster = igniOwner.get();
            assertDefeated(test, caster, "Igni periodic damage");
            track(caster, false);
            test.complete();
        });
    }

    private static SignPlayerState select(ServerPlayerEntity player, SignType sign) {
        var state = SignManager.state(player);
        state.learn(sign);
        state.select(sign);
        return state;
    }

    private static void rejects(TestContext test, Runnable operation, String label) {
        try {
            operation.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        test.assertTrue(false, label);
    }

    private static MobEntity startBattle(TestContext test, ServerPlayerEntity owner, BlockPos guard) {
        var world = test.getWorld();
        var server = world.getServer();
        owner.refreshPositionAndAngles(guard.getX() + .5, guard.getY(), guard.getZ() - 1.5, 0, 12);
        try {
            var quest = QuestServer.service(server).definition(MILL);
            var ledger = QuestLedger.get(server);
            var key = new QuestLedger.Key(owner.getUuid(), MILL);
            // This fixture exercises damage and credit. The recovery fixture owns the real mill spawn and lock.
            var run = new QuestLedger.Run(UUID.randomUUID(), quest.fingerprint(), quest.revision(), null, "battle",
                    new int[] {0, 1}, Map.of(), false, Set.of(),
                    Map.of("mill_guard_1", QuestEncounters.ISSUED, "mill_guard_2", QuestEncounters.DEFEATED));
            test.assertTrue(ledger.start(key, run), "Start isolated sign encounter");
            var binding = new QuestEncounters.Binding(key.player(), MILL, run.instance, run.node, "mill_guard_1");
            var mob = Objects.requireNonNull(net.minecraft.entity.EntityType.HUSK.create(world));
            mob.refreshPositionAndAngles(guard.getX() + .5, guard.getY(), guard.getZ() + .5, 0, 0);
            QuestEncounters.bind(mob, binding);
            mob.setAiDisabled(true);
            test.assertTrue(world.spawnEntity(mob), "Insert isolated sign guard");
            return mob;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertDefeated(TestContext test, ServerPlayerEntity owner, String method) {
        var ledger = QuestLedger.get(test.getWorld().getServer());
        var key = new QuestLedger.Key(owner.getUuid(), MILL);
        var run = ledger.run(key);
        test.assertTrue(run.progress[0] == 1 && QuestEncounters.DEFEATED.equals(run.enemies.get("mill_guard_1")), method + " credits its owner");
        var id = new QuestEncounters.Binding(key.player(), MILL, run.instance, run.node, "mill_guard_1").entityId();
        var enemy = QuestEncounters.find(test.getWorld().getServer(), id);
        if (enemy != null) enemy.discard();
        ledger.abandon(key);
    }

    static ServerPlayerEntity player(TestContext test, UUID id, boolean join) {
        return player(test, id, "quest" + id.toString().substring(0, 8), join);
    }

    public static ServerPlayerEntity player(TestContext test, UUID id, String name, boolean join) {
        var world = test.getWorld();
        var profile = new GameProfile(id, name);
        var server = world.getServer();
        var data = ConnectedClientData.createDefault(profile, false);
        var player = new ServerPlayerEntity(server, world, profile, data.syncedOptions());
        var connection = new ClientConnection(NetworkSide.SERVERBOUND);
        player.networkHandler = new ServerPlayNetworkHandler(server, connection, player, data);
        player.changeGameMode(GameMode.SURVIVAL);
        for (int i = 0; i < 61; i++) player.tick();
        player.refreshPositionAndAngles(CASTER.getX() + .5, CASTER.getY(), CASTER.getZ() + .5, 0, 12);
        if (join) track(player, true);
        return player;
    }

    // The GameTest login does not negotiate the client-only Cardinal Components packets.
    // Sign ticks still use the real server player list and UUID lookup.
    @SuppressWarnings("unchecked")
    public static void track(ServerPlayerEntity player, boolean add) {
        var manager = player.getServer().getPlayerManager();
        try {
            var field = net.minecraft.server.PlayerManager.class.getDeclaredField("playerMap");
            field.setAccessible(true);
            var index = (Map<UUID, ServerPlayerEntity>) field.get(manager);
            if (add) {
                index.put(player.getUuid(), player);
                manager.getPlayerList().add(player);
            } else {
                manager.getPlayerList().remove(player);
                index.remove(player.getUuid());
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
