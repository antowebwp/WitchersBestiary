package com.witchersbestiary.world;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.witchersbestiary.WitchersBestiary;
import com.witchersbestiary.entity.ModEntities;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.SpawnRestriction;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

/** Bounded, opt-in counting. All live counters are owned by the selected server thread. */
public final class FogletSpawnProbe {
    private static final boolean ENABLED = Boolean.getBoolean("witchersbestiary.fogletSpawnProbe");
    private static Session session;

    private static final class Session {
        private final ServerWorld world;
        private final long end;
        private final Map<String, Integer> results = new TreeMap<>();
        private int samples;
        private int atCap;
        private boolean sampling;

        private Session(ServerWorld world, long end) {
            this.world = world;
            this.end = end;
        }
    }

    private FogletSpawnProbe() {}

    static void register() {
        if (!ENABLED) return;
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(
                literal("wbfogletprobe").requires(source -> source.hasPermissionLevel(4))
                        .then(literal("start").then(argument("seconds", IntegerArgumentType.integer(5, 600))
                                .executes(ctx -> begin(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "seconds")))))
                        .then(literal("stop").executes(ctx -> finish()))
                        .then(literal("at").then(argument("position", BlockPosArgumentType.blockPos()).executes(ctx ->
                                inspect(ctx.getSource(), BlockPosArgumentType.getLoadedBlockPos(ctx, "position")))))));
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            var active = session;
            if (active == null || active.world != world) return;
            var info = world.getChunkManager().getSpawnInfo();
            if (info != null && world.getTime() % 20 == 0) {
                int limit = SpawnGroup.MONSTER.getCapacity() * info.getSpawningChunkCount() / 289;
                active.samples++;
                if (info.getGroupToCount().getInt(SpawnGroup.MONSTER) >= limit) active.atCap++;
            }
            if (world.getTime() >= active.end) finish();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (session != null && session.world.getServer() == server) finish();
        });
    }

    public static void record(ServerWorld world, BlockPos pos, String reason) {
        if (!ENABLED || session == null || session.world != world) return;
        var active = session;
        String biome = world.getBiome(pos).getKey().map(key -> key.getValue().toString()).orElse("unregistered");
        long time = Math.floorMod(world.getTimeOfDay(), 24000L);
        String period = time >= 13000 && time < 23000 ? "night" : "day";
        String key = (active.sampling ? "sample" : "natural") + "/" + biome + "/" + period + "/" + reason;
        if (active.results.size() < 512 || active.results.containsKey(key)) active.results.merge(key, 1, Integer::sum);
        else active.results.merge("overflow", 1, Integer::sum);
    }

    static boolean reject(ServerWorld world, BlockPos pos, String reason) {
        record(world, pos, reason);
        return false;
    }

    private static int begin(ServerCommandSource source, int seconds) {
        finish();
        var world = source.getWorld();
        session = new Session(world, world.getTime() + 20L * seconds);
        source.sendFeedback(() -> Text.literal("Foglet probe started for " + seconds + " game seconds"), false);
        return 1;
    }

    private static int finish() {
        if (session == null) return 0;
        var active = session;
        session = null;
        WitchersBestiary.LOGGER.info("Foglet probe: global MONSTER cap samples {}/{} at limit; counters {}",
                active.atCap, active.samples, active.results);
        return 1;
    }

    private static int inspect(ServerCommandSource source, BlockPos pos) {
        var world = source.getWorld();
        var biome = world.getBiome(pos);
        var pool = biome.value().getSpawnSettings().getSpawnEntries(SpawnGroup.MONSTER).getEntries();
        int total = pool.stream().mapToInt(entry -> entry.getWeight().getValue()).sum();
        var foglets = pool.stream().filter(entry -> entry.type == ModEntities.FOGLET)
                .map(entry -> entry.getWeight().getValue() + "×" + entry.minGroupSize + "–" + entry.maxGroupSize).toList();
        var previous = session;
        var sample = new Session(world, world.getTime());
        sample.sampling = true;
        session = sample;
        boolean location;
        int passes = 0;
        try {
            location = SpawnRestriction.isSpawnPosAllowed(ModEntities.FOGLET, world, pos);
            var random = Random.create(0xF061E7L);
            for (int i = 0; location && i < 64; i++)
                if (SpawnRestriction.canSpawn(ModEntities.FOGLET, world, SpawnReason.NATURAL, pos, random)) passes++;
        } finally {
            session = previous;
        }
        final int accepted = passes;
        source.sendFeedback(() -> Text.literal("Foglet inspect " + pos.toShortString() + " "
                + biome.getKey().orElseThrow().getValue() + " pool=" + foglets + "/" + total
                + " height=" + world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ())
                + " block/sky=" + world.getLightLevel(LightType.BLOCK, pos) + "/" + world.getLightLevel(LightType.SKY, pos)
                + " location=" + location + " predicate=" + accepted + "/64 " + sample.results), false);
        return 1;
    }
}
