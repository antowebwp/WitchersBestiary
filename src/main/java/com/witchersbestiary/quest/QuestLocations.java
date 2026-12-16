package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.*;
import net.minecraft.world.PersistentState;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

final class QuestLocations extends PersistentState {
    private static final Type<QuestLocations> TYPE = new Type<>(QuestLocations::new, QuestLocations::read, null);
    private static final Set<String> TEMPLATE_BLOCKS = Set.of("minecraft:stone", "minecraft:cobblestone", "minecraft:stone_bricks",
            "minecraft:mossy_cobblestone", "minecraft:chiseled_stone_bricks", "minecraft:oak_planks", "minecraft:spruce_planks");
    private final Map<String, Anchor> entries = new TreeMap<>();

    enum Mode { EXISTING, TEMPLATE }
    record Actor(String profile, BlockPos offset) {}
    record Tile(BlockPos offset, String block) {}

    record Layout(List<Actor> actors, List<Tile> tiles) {
        static Layout parse(JsonObject row) {
            QuestJson.fields(row, "npcs", "blocks");
            var actors = QuestJson.list(row, "npcs", 0, 16, value -> {
                QuestJson.fields(value, "profile", "x", "y", "z");
                return new Actor(QuestJson.id(value, "profile"), offset(value));
            });
            var tiles = QuestJson.list(row, "blocks", 0, 64, value -> {
                QuestJson.fields(value, "block", "x", "y", "z");
                String id = QuestJson.id(value, "block");
                if (!TEMPLATE_BLOCKS.contains(id)) throw QuestJson.invalid("Unsupported template block " + id);
                return new Tile(offset(value), id);
            });
            if (actors.stream().map(Actor::profile).distinct().count() != actors.size()
                    || actors.stream().map(Actor::offset).distinct().count() != actors.size()
                    || tiles.stream().map(Tile::offset).distinct().count() != tiles.size())
                throw QuestJson.invalid("Duplicate actor, actor position or template block");
            return new Layout(actors, tiles);
        }
    }

    record Anchor(String dimension, BlockPos origin, BlockRotation rotation, Mode mode,
                  BlockPos min, BlockPos max, String fingerprint, boolean installed) {
        BlockPos transform(BlockPos local) { return origin.add(local.rotate(rotation)); }
        Box area() { return Box.enclosing(min, max); }
        Anchor complete() { return new Anchor(dimension, origin, rotation, mode, min, max, fingerprint, true); }
    }

    static BlockPos offset(JsonObject row) {
        return new BlockPos(QuestJson.number(row, "x", -64, 64), QuestJson.number(row, "y", -32, 32),
                QuestJson.number(row, "z", -64, 64));
    }

    static List<QuestScene.Site> sites(Collection<QuestDefinition.Node> nodes) {
        var sites = new ArrayList<QuestScene.Site>();
        for (var node : nodes) {
            for (var objective : node.objectives())
                if (objective.interaction() != null) sites.add(objective.interaction().site());
            node.encounters().forEach(spawn -> sites.add(spawn.site()));
        }
        return sites;
    }

    static QuestLocations get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "witchersbestiary_quest_locations");
    }

    Anchor bound(String id) {
        var entry = entries.get(id);
        return entry != null && entry.installed() ? entry : null;
    }

    boolean overlaps(String dimension, Box area) {
        return entries.values().stream().anyMatch(at -> dimension.equals(at.dimension()) && area.intersects(at.area()));
    }

    boolean overlapsHorizontal(String dimension, Box area, int buffer) {
        return entries.values().stream().anyMatch(at -> dimension.equals(at.dimension())
                && QuestWorldProtection.horizontalOverlap(at.area(), area, buffer));
    }

    static Anchor plan(ServerWorld world, BlockPos origin, BlockRotation rotation, Mode mode, QuestDefinition quest) {
        var at = new Anchor(world.getRegistryKey().getValue().toString(), origin, rotation, mode, origin, origin,
                quest.fingerprint(), false);
        var positions = new HashSet<BlockPos>();
        positions.add(origin);
        quest.location().actors().forEach(actor -> addColumn(positions, at.transform(actor.offset())));
        if (mode == Mode.TEMPLATE) quest.location().tiles().forEach(tile -> addColumn(positions, at.transform(tile.offset())));
        for (var site : sites(quest.nodes().values())) {
            if (site.anchor() == null) continue;
            addColumn(positions, at.transform(site.pos()));
        }
        int minX = origin.getX(), minY = origin.getY(), minZ = origin.getZ();
        int maxX = minX, maxY = minY, maxZ = minZ;
        for (var pos : positions) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        return new Anchor(at.dimension(), origin, rotation, mode, new BlockPos(minX, minY, minZ),
                new BlockPos(maxX, maxY, maxZ), quest.fingerprint(), false);
    }

    private static void addColumn(Set<BlockPos> positions, BlockPos pos) {
        positions.add(pos.down());
        positions.add(pos.up());
        positions.add(pos);
    }

    void check(ServerWorld world, QuestDefinition quest, Anchor at, Map<String, QuestNpc> profiles) {
        require(world != null, "Location dimension is unavailable");
        require(quest.fingerprint().equals(at.fingerprint()), "Scenario changed since preparation");
        require(world.getWorldBorder().contains(at.min()) && world.getWorldBorder().contains(at.max())
                && !world.isOutOfHeightLimit(at.min()) && !world.isOutOfHeightLimit(at.max()), "Scene extends outside the world");
        for (int x = at.min().getX() >> 4; x <= at.max().getX() >> 4; x++) {
            for (int z = at.min().getZ() >> 4; z <= at.max().getZ() >> 4; z++)
                require(world.isChunkLoaded(ChunkPos.toLong(x, z)), "Scene chunk is not loaded: " + x + ", " + z);
        }
        entries.forEach((id, entry) -> {
            if (!id.equals(quest.id()) && entry.dimension().equals(at.dimension()))
                require(!entry.area().intersects(at.area()), "Scene overlaps " + id);
        });
        var adventure = QuestServer.adventure(world.getServer());
        require(adventure == null || !adventure.overlaps(at.dimension(), at.area()), "Overlaps an adventure location");
        var template = new HashMap<BlockPos, BlockState>();
        if (at.mode() == Mode.TEMPLATE) {
            for (var tile : quest.location().tiles()) {
                var pos = at.transform(tile.offset());
                template.put(pos, Registries.BLOCK.get(Identifier.of(tile.block())).getDefaultState());
                require(world.getBlockState(pos).isAir() && world.getOtherEntities(null, new Box(pos)).isEmpty(),
                        "Template needs unoccupied air at " + pos.toShortString());
            }
            template.forEach((pos, block) -> support(world, template, pos));
        }
        var encounterSpace = new HashSet<BlockPos>();
        for (var site : sites(quest.nodes().values())) {
            if (site.anchor() == null) continue;
            var pos = at.transform(site.pos());
            if (site.block() == null) {
                room(world, template, pos);
                encounterSpace.add(pos);
                encounterSpace.add(pos.up());
            } else {
                var block = state(world, template, pos);
                require(block.getFluidState().isEmpty() && Registries.BLOCK.getId(block.getBlock()).toString().equals(site.block()),
                        "Expected " + site.block() + " at " + pos.toShortString());
                support(world, template, pos);
            }
        }
        for (var actor : quest.location().actors()) {
            require(profiles.containsKey(actor.profile()), "Unknown spawnable NPC " + actor.profile());
            require(!StoryNpcSpawns.placed(world.getServer(), actor.profile()), "NPC profile is already reserved: " + actor.profile());
            var pos = at.transform(actor.offset());
            require(!encounterSpace.contains(pos) && !encounterSpace.contains(pos.up()),
                    "NPC overlaps an encounter at " + pos.toShortString());
            room(world, template, pos);
            require(world.getOtherEntities(null, new Box(pos).stretch(0, 1, 0)).isEmpty(),
                    "NPC space contains an entity at " + pos.toShortString());
        }
    }

    private static BlockState state(ServerWorld world, Map<BlockPos, BlockState> template, BlockPos pos) {
        return template.getOrDefault(pos, world.getBlockState(pos));
    }

    private static void support(ServerWorld world, Map<BlockPos, BlockState> template, BlockPos pos) {
        var below = pos.down();
        require(state(world, template, below).isSideSolidFullSquare(world, below, Direction.UP),
                "Missing solid support at " + below.toShortString());
    }

    private static void room(ServerWorld world, Map<BlockPos, BlockState> template, BlockPos pos) {
        require(state(world, template, pos).isAir() && state(world, template, pos.up()).isAir(),
                "Scene needs two clear, dry blocks at " + pos.toShortString());
        support(world, template, pos);
    }

    private static void require(boolean condition, String diagnostic) {
        if (!condition) throw new IllegalArgumentException(diagnostic);
    }

    private void store(MinecraftServer server, String id, Anchor value) {
        if (value == null) entries.remove(id);
        else entries.put(id, value);
        markDirty();
        server.getOverworld().getPersistentStateManager().save();
    }

    void prepare(ServerWorld world, QuestDefinition quest, Anchor at, Map<String, QuestNpc> profiles) {
        require(!entries.containsKey(quest.id()), "A location is already registered for " + quest.id());
        check(world, quest, at, profiles);
        store(world.getServer(), quest.id(), at);
    }

    void bind(MinecraftServer server, QuestDefinition quest, Map<String, QuestNpc> profiles) {
        var at = entries.get(quest.id());
        require(at != null && !at.installed(), "Prepare an unbound location first");
        var world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, Identifier.of(at.dimension())));
        check(world, quest, at, profiles);
        if (at.mode() == Mode.TEMPLATE) {
            for (var tile : quest.location().tiles()) {
                var block = Registries.BLOCK.get(Identifier.of(tile.block())).getDefaultState();
                var pos = at.transform(tile.offset());
                require(world.setBlockState(pos, block, Block.NOTIFY_LISTENERS | Block.FORCE_STATE),
                        "Could not place template block at " + pos.toShortString());
            }
        }
        for (var actor : quest.location().actors()) {
            var pos = at.transform(actor.offset());
            var npc = StoryNpcSpawns.spawn(world, profiles.get(actor.profile()),
                    new Vec3d(pos.getX() + .5, pos.getY(), pos.getZ() + .5), at.rotation().ordinal() * 90f);
            npc.anchorAt(pos);
        }
        world.save(null, true, false);
        store(server, quest.id(), at.complete());
    }

    private void cancel(MinecraftServer server, String id) {
        var entry = entries.get(id);
        require(entry != null && !entry.installed(), "No pending location for " + id);
        store(server, id, null);
    }

    private enum Command { CHECK, PREPARE, BIND, CANCEL, INSPECT }

    static LiteralArgumentBuilder<ServerCommandSource> command() {
        var root = literal("location").requires(source -> source.hasPermissionLevel(2));
        for (var action : Command.values()) {
            var quest = argument("quest", IdentifierArgumentType.identifier());
            if (action == Command.CHECK || action == Command.PREPARE) {
                for (var mode : Mode.values()) {
                    quest.then(literal(mode.name().toLowerCase(Locale.ROOT)).then(argument("rotation",
                            com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 3)).executes(ctx -> execute(ctx, action, mode))));
                }
            } else {
                quest.executes(ctx -> execute(ctx, action, null));
            }
            root.then(literal(action.name().toLowerCase(Locale.ROOT)).then(quest));
        }
        root.then(literal("check_flat").then(argument("from", net.minecraft.command.argument.BlockPosArgumentType.blockPos())
                .then(argument("to", net.minecraft.command.argument.BlockPosArgumentType.blockPos()).executes(ctx -> {
                    var from = net.minecraft.command.argument.BlockPosArgumentType.getBlockPos(ctx, "from");
                    var to = net.minecraft.command.argument.BlockPosArgumentType.getBlockPos(ctx, "to");
                    return untouchedFlat(ctx.getSource().getWorld(), from, to) ? 1 : 0;
                }))));
        root.then(literal("approve").then(argument("quest", IdentifierArgumentType.identifier())
                .then(argument("location", com.mojang.brigadier.arguments.StringArgumentType.word())
                .then(argument("rotation", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 3))
                        .executes(ctx -> {
                            var source = ctx.getSource();
                            var service = QuestServer.service(source.getServer());
                            var id = IdentifierArgumentType.getIdentifier(ctx, "quest").toString();
                            var location = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "location");
                            var rotation = BlockRotation.values()[com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "rotation")];
                            try {
                                service.adventureLocations.approve(service.definition(id), location, source.getWorld(),
                                        BlockPos.ofFloored(source.getPosition()), rotation);
                                source.sendFeedback(() -> Text.literal("Approved " + id + "/" + location), false);
                                return 1;
                            } catch (IllegalArgumentException ex) {
                                source.sendError(Text.literal(ex.getMessage()));
                                return 0;
                            }
                        })))));
        root.then(literal("verify").then(argument("quest", IdentifierArgumentType.identifier())
                .executes(ctx -> verifyAdventure(ctx, false))
                .then(literal("confirm").executes(ctx -> verifyAdventure(ctx, true)))));
        return root.then(literal("list").executes(ctx -> {
            var entries = get(ctx.getSource().getServer()).entries;
            var adventure = QuestServer.service(ctx.getSource().getServer()).adventureLocations.registered();
            ctx.getSource().sendFeedback(() -> Text.literal("Quest locations: " + entries.keySet()
                    + "; multi-location scenes: " + adventure), false);
            return entries.size() + adventure.size();
        }));
    }

    // Guard the legacy demonstration function, whose terrain edits assume vanilla Classic Flat.
    private static boolean untouchedFlat(ServerWorld world, BlockPos from, BlockPos to) {
        if (!(world.getChunkManager().getChunkGenerator() instanceof net.minecraft.world.gen.chunk.FlatChunkGenerator)
                || from.getY() != -62 || to.getY() < -60 || to.getY() > -50
                || Math.abs((long) from.getX() - to.getX()) > 64 || Math.abs((long) from.getZ() - to.getZ()) > 64
                || !world.getWorldBorder().contains(from) || !world.getWorldBorder().contains(to)) return false;
        for (var pos : BlockPos.iterate(from, to)) {
            if (!world.isChunkLoaded(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4))) return false;
            var state = world.getBlockState(pos);
            boolean unchanged = switch (pos.getY()) {
                case -62 -> state.isOf(net.minecraft.block.Blocks.DIRT);
                case -61 -> state.isOf(net.minecraft.block.Blocks.GRASS_BLOCK);
                default -> state.isAir();
            };
            if (!unchanged) return false;
        }
        return true;
    }

    private static int verifyAdventure(com.mojang.brigadier.context.CommandContext<ServerCommandSource> ctx, boolean confirm)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var source = ctx.getSource();
        var id = IdentifierArgumentType.getIdentifier(ctx, "quest").toString();
        var service = QuestServer.service(source.getServer());
        try {
            var lines = service.adventureLocations.verify(id, confirm, service.definition(id));
            for (var line : lines) source.sendFeedback(() -> Text.literal(line), false);
            if (confirm) source.sendFeedback(() -> Text.literal("Confirmed scene " + id), false);
            return 1;
        } catch (java.io.IOException | IllegalArgumentException error) {
            source.sendError(Text.literal(error.getMessage()));
            return 0;
        }
    }

    private static int execute(com.mojang.brigadier.context.CommandContext<ServerCommandSource> ctx, Command action,
                               Mode mode) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var source = ctx.getSource();
        var locations = get(source.getServer());
        var id = IdentifierArgumentType.getIdentifier(ctx, "quest").toString();
        var service = QuestServer.service(source.getServer());
        try {
            if (action == Command.CANCEL) {
                locations.cancel(source.getServer(), id);
            } else if (action == Command.INSPECT) {
                var lines = service.adventureLocations.inspect(id);
                if (!lines.isEmpty()) {
                    for (var line : lines) source.sendFeedback(() -> Text.literal(line), false);
                    return lines.size();
                }
                source.sendFeedback(() -> Text.literal(id + ": " + locations.entries.get(id)), false);
                return locations.entries.containsKey(id) ? 1 : 0;
            } else {
                var quest = service.definition(id);
                require(quest != null && quest.location() != null, "Quest has no location layout: " + id);
                if (action == Command.BIND) {
                    locations.bind(source.getServer(), quest, service.storyProfiles());
                } else {
                    require(!locations.entries.containsKey(id), "A location is already registered for " + id);
                    int turn = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "rotation");
                    var at = plan(source.getWorld(), BlockPos.ofFloored(source.getPosition()), BlockRotation.values()[turn], mode, quest);
                    if (action == Command.CHECK) locations.check(source.getWorld(), quest, at, service.storyProfiles());
                    else locations.prepare(source.getWorld(), quest, at, service.storyProfiles());
                }
            }
            source.sendFeedback(() -> Text.literal("Quest location " + action.name().toLowerCase(Locale.ROOT) + ": " + id), false);
            return 1;
        } catch (IllegalArgumentException error) {
            source.sendError(Text.literal(error.getMessage()));
            return 0;
        }
    }

    static QuestLocations read(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        var state = new QuestLocations();
        for (var id : nbt.getKeys()) {
            var entry = nbt.getCompound(id);
            state.entries.put(id, new Anchor(entry.getString("Dimension"), BlockPos.fromLong(entry.getLong("Origin")),
                    BlockRotation.valueOf(entry.getString("Rotation")), Mode.valueOf(entry.getString("Mode")),
                    BlockPos.fromLong(entry.getLong("Min")), BlockPos.fromLong(entry.getLong("Max")),
                    entry.getString("Fingerprint"), entry.getBoolean("Installed")));
        }
        return state;
    }

    @Override public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        entries.forEach((id, anchor) -> {
            var entry = new NbtCompound();
            entry.putString("Dimension", anchor.dimension());
            entry.putLong("Origin", anchor.origin().asLong());
            entry.putString("Rotation", anchor.rotation().name());
            entry.putString("Mode", anchor.mode().name());
            entry.putLong("Min", anchor.min().asLong());
            entry.putLong("Max", anchor.max().asLong());
            entry.putString("Fingerprint", anchor.fingerprint());
            entry.putBoolean("Installed", anchor.installed());
            nbt.put(id, entry);
        });
        return nbt;
    }
}
