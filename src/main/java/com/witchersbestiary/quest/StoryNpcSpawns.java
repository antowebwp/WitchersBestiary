package com.witchersbestiary.quest;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;
import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

public final class StoryNpcSpawns extends PersistentState {
    public static final EntityType<StoryNpcEntity> TYPE = Registry.register(Registries.ENTITY_TYPE,
            Identifier.of(StoryNpcEntity.TYPE_ID), EntityType.Builder.create(StoryNpcEntity::new, SpawnGroup.MISC)
                    .disableSummon().dimensions(.64f, 1.88f).eyeHeight(1.66f).maxTrackingRange(8).build(StoryNpcEntity.TYPE_ID));
    private static final Type<StoryNpcSpawns> STATE = new Type<>(StoryNpcSpawns::new, StoryNpcSpawns::read, null);
    private NbtCompound placed = new NbtCompound();

    public static void initialize() { StoryNpcEntity.initialize(); }

    private static StoryNpcSpawns state(net.minecraft.server.MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(STATE, "witchersbestiary_story_npcs");
    }

    static boolean placed(net.minecraft.server.MinecraftServer server, String profile) {
        return state(server).placed.contains(profile);
    }

    private static final class PlacementError extends IllegalArgumentException {
        private final Text text;

        PlacementError(String translation, String diagnostic, Object... args) {
            super(diagnostic);
            text = QuestServer.message(translation, args);
        }
    }

    static UUID identity(String profile) {
        return UUID.nameUUIDFromBytes(("wb.story/" + profile).getBytes(StandardCharsets.UTF_8));
    }

    static StoryNpcEntity spawn(ServerWorld world, QuestNpc profile, Vec3d position, float yaw) {
        return spawn(world, profile, position, yaw, false);
    }

    static StoryNpcEntity restoreAtRegisteredSite(ServerWorld world, QuestNpc profile, Vec3d position, float yaw) {
        return spawn(world, profile, position, yaw, true);
    }

    private static StoryNpcEntity spawn(ServerWorld world, QuestNpc profile, Vec3d position, float yaw, boolean recovery) {
        if (profile.appearance() == null) throw new IllegalArgumentException("Profile does not define a story NPC");
        var state = state(world.getServer());
        if (!recovery && state.placed.contains(profile.id())) throw new PlacementError("npc_conflict", "Story profile already placed: " + profile.id());
        var npc = TYPE.create(world);
        if (npc == null) throw new PlacementError("npc_spawn_failed", "Could not create story NPC");
        npc.setUuid(identity(profile.id()));
        npc.refreshPositionAndAngles(position.x, position.y, position.z, yaw, 0);
        var box = npc.getBoundingBox();
        long chunk = net.minecraft.util.math.ChunkPos.toLong(npc.getBlockX() >> 4, npc.getBlockZ() >> 4);
        if (!world.isChunkLoaded(chunk)) throw new PlacementError("npc_site", "Story NPC needs a loaded chunk");
        if (world.isOutOfHeightLimit(npc.getBlockPos()) || !world.getWorldBorder().contains(box)
                || !world.isSpaceEmpty(npc, box) || world.containsFluid(box) || !world.getOtherEntities(npc, box).isEmpty())
            throw new PlacementError("npc_site", "Story NPC needs a clear, dry space");
        npc.addCommandTag(profile.tag());
        npc.configure(profile.id(), profile.name(), profile.appearance());
        if (!world.spawnEntity(npc)) throw new PlacementError("npc_spawn_failed", "Could not place story NPC");
        state.placed.putUuid(profile.id(), npc.getUuid());
        state.markDirty();
        return npc;
    }

    static LiteralArgumentBuilder<ServerCommandSource> command() {
        SuggestionProvider<ServerCommandSource> profiles = (ctx, builder) -> {
            var catalog = QuestServer.service(ctx.getSource().getServer()).storyProfiles();
            return CommandSource.suggestIdentifiers(catalog.keySet().stream().map(Identifier::of), builder);
        };
        return literal("wbnpc").requires(source -> source.hasPermissionLevel(2))
                .then(literal("spawn").then(argument("profile", IdentifierArgumentType.identifier()).suggests(profiles)
                        .executes(ctx -> {
                            var source = ctx.getSource();
                            var id = IdentifierArgumentType.getIdentifier(ctx, "profile").toString();
                            var profile = QuestServer.service(source.getServer()).storyProfiles().get(id);
                            try {
                                if (profile == null) throw new PlacementError("npc_unknown", "Unknown story profile " + id, id);
                                if (QuestServer.service(source.getServer()).sites.reservesActor(id))
                                    throw new PlacementError("npc_conflict", "Profile reserved by a native quest site: " + id);
                                var npc = spawn(source.getWorld(), profile, source.getPosition(), source.getRotation().y);
                                source.sendFeedback(() -> QuestServer.message("npc_placed", npc.getDisplayName()), false);
                                return 1;
                            } catch (IllegalArgumentException e) {
                                source.sendError(e instanceof PlacementError error ? error.text : Text.literal(e.getMessage()));
                                return 0;
                            }
                        })))
                .then(literal("gesture").then(argument("target", EntityArgumentType.entity())
                        .then(argument("gesture", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .suggests((ctx, builder) -> CommandSource.suggestMatching(StoryNpcEntity.GESTURES, builder))
                                .executes(ctx -> {
                                    var entity = EntityArgumentType.getEntity(ctx, "target");
                                    String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "gesture");
                                    if (!(entity instanceof StoryNpcEntity npc) || !StoryNpcEntity.GESTURES.contains(name)) return 0;
                                    npc.gesture(name);
                                    return 1;
                                }))));
    }

    private static StoryNpcSpawns read(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        var state = new StoryNpcSpawns();
        state.placed = nbt.getCompound("Placed");
        return state;
    }

    @Override public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        nbt.put("Placed", placed.copy());
        return nbt;
    }
}
