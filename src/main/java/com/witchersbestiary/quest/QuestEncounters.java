package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.Uuids;

final class QuestEncounters {
    static final String RESERVED = "reserved", RECOVERED = "recovered", ISSUED = "issued",
            DEFEATED = "defeated", REMOVED = "removed", LOST = "lost";
    private static final Set<String> TYPES = Set.of("minecraft:zombie", "minecraft:husk", "minecraft:skeleton",
            "minecraft:stray", "minecraft:spider", "minecraft:cave_spider", "minecraft:pillager", "minecraft:vindicator");

    record Spawn(String tag, String entity, QuestScene.Site site, boolean defeatAll, boolean retryRemoval) {
        Spawn(String tag, String entity, QuestScene.Site site) { this(tag, entity, site, false, false); }
    }
    record Binding(UUID owner, String quest, UUID instance, String node, String tag, boolean party) {
        Binding(UUID owner, String quest, UUID instance, String node, String tag) {
            this(owner, quest, instance, node, tag, false);
        }
        static final Codec<Binding> CODEC = RecordCodecBuilder.create(i -> i.group(
                Uuids.CODEC.fieldOf("owner").forGetter(Binding::owner),
                Codec.STRING.fieldOf("quest").forGetter(Binding::quest),
                Uuids.CODEC.fieldOf("instance").forGetter(Binding::instance),
                Codec.STRING.fieldOf("node").forGetter(Binding::node),
                Codec.STRING.fieldOf("tag").forGetter(Binding::tag),
                Codec.BOOL.optionalFieldOf("party", false).forGetter(Binding::party)
        ).apply(i, Binding::new));
        UUID entityId() { return QuestScene.unique(instance, node, "enemy", tag); }
        QuestLedger.Key key() { return new QuestLedger.Key(owner, quest, party); }
    }

    private static final AttachmentType<Binding> BINDING = AttachmentRegistry.create(
            Identifier.of("witchersbestiary", "quest_enemy"), builder -> builder.persistent(Binding.CODEC));
    private final List<Entity> pending = new ArrayList<>();
    private final QuestLedger ledger;

    QuestEncounters(QuestLedger ledger) { this.ledger = ledger; }

    static void initialize() { }

    static List<Spawn> parse(JsonObject row, String quest, Map<String, QuestLocationSpec> locations) {
        String action = QuestJson.string(row, "type", 32);
        if (action.equals("spawn_enemy")) {
            QuestJson.fields(row, "type", "tag", "entity", "site");
            return List.of(new Spawn(QuestJson.key(row, "tag"), enemyType(row),
                    QuestScene.site(row, false).bind(quest, locations)));
        }
        QuestJson.fields(row, "type", "id", "entity", "count", "points", "completion", "onDeath", "onLogout", "onRemoval");
        if (!action.equals("combat") || !QuestJson.string(row, "completion", 16).equals("defeat_all")
                || !policy(row, "onDeath", "retain") || !policy(row, "onLogout", "retain"))
            throw QuestJson.invalid("Unsupported combat policy");
        String id = QuestJson.key(row, "id");
        String type = enemyType(row);
        int count = QuestJson.number(row, "count", 1, 8);
        var points = QuestJson.list(row, "points", count, count, point -> QuestScene.site(point, false).bind(quest, locations));
        if (new HashSet<>(points).size() != count) throw QuestJson.invalid("Combat points must be distinct");
        String removal = row.has("onRemoval") ? QuestJson.string(row, "onRemoval", 24) : "retry_once";
        if (!Set.of("manual", "retry_once").contains(removal)) throw QuestJson.invalid("Unsupported removal policy");
        var spawns = new ArrayList<Spawn>();
        for (int i = 0; i < count; i++) spawns.add(new Spawn(id + "_" + (i + 1), type, points.get(i), true, removal.equals("retry_once")));
        return List.copyOf(spawns);
    }

    private static boolean policy(JsonObject row, String field, String accepted) {
        return !row.has(field) || QuestJson.string(row, field, 24).equals(accepted);
    }

    private static String enemyType(JsonObject row) {
        String id = QuestJson.id(row, "entity");
        var key = Identifier.of(id);
        if (!Registries.ENTITY_TYPE.containsId(key) || !TYPES.contains(id)
                && Registries.ENTITY_TYPE.get(key).getSpawnGroup() != net.minecraft.entity.SpawnGroup.MONSTER)
            throw QuestJson.invalid("Unsupported quest enemy " + id);
        return id;
    }

    static Binding binding(Entity entity) { return entity.getAttached(BINDING); }

    static void bind(MobEntity mob, Binding binding) {
        mob.setUuid(binding.entityId());
        mob.setAttached(BINDING, binding);
        mob.setPersistent();
    }

    static boolean active(String status) {
        return RESERVED.equals(status) || RECOVERED.equals(status) || ISSUED.equals(status);
    }

    static Entity find(MinecraftServer server, UUID id) {
        for (var world : server.getWorlds()) {
            var entity = world.getEntity(id);
            if (entity != null) return entity;
        }
        return null;
    }

    void activate(ServerPlayerEntity player, QuestLedger.Key key, QuestLedger.Run run, QuestDefinition.Node node) {
        if (!ledger.writable() || run.paused || !player.isAlive() || player.isSpectator()) return;
        var world = player.getServerWorld();
        for (var spawn : node.encounters()) {
            var current = ledger.run(key);
            var site = spawn.site().resolve(world.getServer(), current);
            String status = current.enemies.get(spawn.tag());
            boolean retry = spawn.retryRemoval() && REMOVED.equals(status) && !current.enemies.containsKey(retryKey(spawn.tag()));
            if ((status != null && !RESERVED.equals(status) && !retry) || site == null || !site.nearby(player, 24)
                    || spawn.site().village() && world.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) continue;
            var binding = new Binding(key.player(), key.quest(), run.instance, run.node, spawn.tag(), key.party());
            if (find(world.getServer(), binding.entityId()) != null) continue;
            var type = Registries.ENTITY_TYPE.get(Identifier.of(spawn.entity()));
            if (!(type.create(world) instanceof MobEntity mob)) continue;
            var pos = site.pos();
            mob.refreshPositionAndAngles(pos.toBottomCenterPos(), 0, 0);
            if (spawn.site().village() && status == null && !villageTerrain(world, mob, pos)) {
                var villages = QuestServer.villages(world.getServer());
                if (villages == null) continue;
                pos = villages.recoverCombatPoint(spawn.site(), current, world, mob);
                if (pos == null) continue;
                mob.refreshPositionAndAngles(pos.toBottomCenterPos(), 0, 0);
            }
            if (!safeGround(world, pos) || spawn.site().village() && !world.isSkyVisible(pos)
                    || !world.isSpaceEmpty(mob, mob.getBoundingBox()) || world.containsFluid(mob.getBoundingBox())
                    || !world.getOtherEntities(mob, mob.getBoundingBox()).isEmpty()) continue;
            bind(mob, binding);
            if (retry && !reserveRetry(key, current, spawn.tag())) continue;
            if (!retry && !record(key, current, spawn.tag(), status == null ? RESERVED : RECOVERED)) continue;
            if (mob instanceof net.minecraft.entity.mob.AbstractSkeletonEntity)
                mob.equipStack(net.minecraft.entity.EquipmentSlot.MAINHAND, new net.minecraft.item.ItemStack(net.minecraft.item.Items.BOW));
            if (!world.spawnEntity(mob)) QuestServer.LOG.warn("Quest enemy {} could not be inserted", binding);
        }
    }

    private static boolean villageTerrain(net.minecraft.server.world.ServerWorld world, MobEntity mob,
                                          net.minecraft.util.math.BlockPos pos) {
        return safeGround(world, pos) && world.isSkyVisible(pos) && QuestVillage.terrainClear(world, mob, mob.getBoundingBox());
    }

    private static boolean safeGround(net.minecraft.server.world.ServerWorld world, net.minecraft.util.math.BlockPos pos) {
        return !world.isOutOfHeightLimit(pos) && world.getWorldBorder().contains(pos)
                && world.getBlockState(pos.down()).isSideSolidFullSquare(world, pos.down(), net.minecraft.util.math.Direction.UP);
    }

    boolean canFight(UUID player, Entity entity, Binding binding, QuestEngine engine) {
        var run = ledger.run(binding.key());
        return engine.actorOnline(player) && engine.running(binding.key(), run)
                && run.participants.contains(player) && valid(entity, binding);
    }

    boolean valid(Entity entity, Binding binding) {
        var run = ledger.run(binding.key());
        return ledger.writable() && run != null && (!run.paused || binding.party()) && run.instance.equals(binding.instance())
                && run.node.equals(binding.node()) && binding.entityId().equals(entity.getUuid())
                && active(run.enemies.get(binding.tag()));
    }

    // An entity saved outside its origin may be in an unloaded chunk after a crash.
    // Persist that possibility before allowing Minecraft to serialize that copy.
    boolean beforeSave(Entity entity, Binding bind, QuestScene.Site origin) {
        var run = ledger.run(bind.key());
        if (!valid(entity, bind)) return false;
        if (ISSUED.equals(run.enemies.get(bind.tag()))) return true;
        var serializedWith = entity.getRootVehicle();
        if (origin != null && origin.dimension().equals(serializedWith.getWorld().getRegistryKey().getValue().toString())
                && serializedWith.getChunkPos().equals(new net.minecraft.util.math.ChunkPos(origin.pos()))) return true;
        return record(bind.key(), run, bind.tag(), ISSUED);
    }

    static boolean allowDamage(LivingEntity victim, DamageSource source) {
        var attacker = source.getAttacker();
        var enemy = binding(victim);
        var dealer = attacker == null ? null : binding(attacker);
        if (enemy != null && (!(attacker instanceof ServerPlayerEntity player)
                || !QuestServer.canTargetEncounter(player, victim))) return false;
        return dealer == null || victim instanceof ServerPlayerEntity player && QuestServer.canTargetEncounter(player, attacker);
    }

    void loaded(Entity entity) {
        var bind = binding(entity);
        if (bind != null && !valid(entity, bind)) pending.add(entity);
    }

    void flush() {
        for (var entity : pending) {
            var bind = binding(entity);
            if (bind != null && !valid(entity, bind)) entity.discard();
        }
        pending.clear();
    }

    void removed(Entity entity, boolean managed) {
        var bind = binding(entity);
        var reason = entity.getRemovalReason();
        if (bind != null && reason != null && reason.shouldDestroy() && valid(entity, bind)) {
            var run = ledger.run(bind.key());
            boolean confirmedRemoval = managed
                    ? reason == Entity.RemovalReason.DISCARDED || reason == Entity.RemovalReason.KILLED
                    : !ISSUED.equals(run.enemies.get(bind.tag())) && reason == Entity.RemovalReason.DISCARDED
                            && entity instanceof LivingEntity living && living.getHealth() > 0;
            record(bind.key(), run, bind.tag(), confirmedRemoval ? REMOVED : LOST);
        }
    }

    void cleanup(MinecraftServer server, QuestLedger.Key key, QuestLedger.Run run, QuestDefinition.Node node) {
        if (run == null || node == null) return;
        for (var spawn : node.encounters()) {
            if (!run.enemies.containsKey(spawn.tag())) continue;
            var id = new Binding(key.player(), key.quest(), run.instance, run.node, spawn.tag(), key.party()).entityId();
            if (find(server, id) instanceof MobEntity entity) {
                var bind = binding(entity);
                if (bind != null && !valid(entity, bind) && entity.isAlive()) entity.discard();
            }
        }
    }

    boolean retry(MinecraftServer server, QuestLedger.Key key, QuestDefinition definition, String tag) {
        var run = ledger.run(key);
        if (!QuestEngine.compatible(run, definition) || run.paused) return false;
        String state = run.enemies.get(tag);
        if (!REMOVED.equals(state) && !RECOVERED.equals(state)) return false;
        if (definition.nodes().get(run.node).encounters().stream().noneMatch(spawn -> spawn.tag().equals(tag))) return false;
        var id = new Binding(key.player(), key.quest(), run.instance, run.node, tag, key.party()).entityId();
        return find(server, id) == null && record(key, run, tag, RESERVED);
    }

    private static String retryKey(String tag) { return "retry/" + tag; }

    private boolean reserveRetry(QuestLedger.Key key, QuestLedger.Run run, String tag) {
        var enemies = new HashMap<>(run.enemies);
        enemies.put(tag, RESERVED);
        enemies.put(retryKey(tag), REMOVED);
        return ledger.update(key, run.update(run.progress, run.paused, run.receipts, enemies));
    }

    private boolean record(QuestLedger.Key key, QuestLedger.Run run, String tag, String status) {
        var enemies = new HashMap<>(run.enemies);
        enemies.put(tag, status);
        return ledger.update(key, run.update(run.progress, run.paused, run.receipts, enemies));
    }
}
