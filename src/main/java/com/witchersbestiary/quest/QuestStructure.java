package com.witchersbestiary.quest;

import java.io.IOException;
import java.util.*;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.*;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;

record QuestStructure(Vec3i size, Map<BlockPos, BlockState> blocks, String resourceVersion, List<Part> parts) {
    record Part(String version, BlockPos offset, Vec3i size) {}
    static final int MAX_BLOCKS = 32768;
    static final int MAX_CHUNKS = 25;

    static QuestStructure load(MinecraftServer server, Identifier id) throws IOException {
        var path = id.withPath(p -> "structure/" + p + ".nbt");
        var resource = server.getResourceManager().getResource(path)
                .orElseThrow(() -> new IOException("Missing structure resource " + id));
        byte[] bytes;
        try (var stream = resource.getInputStream()) {
            bytes = stream.readNBytes(8 * 1024 * 1024 + 1);
        }
        require(bytes.length <= 8 * 1024 * 1024, "Compressed template too large");
        var decoded = decode(NbtIo.readCompressed(new java.io.ByteArrayInputStream(bytes),
                NbtSizeTracker.of(32L * 1024 * 1024)), server.getRegistryManager());
        return new QuestStructure(decoded.size(), decoded.blocks(), id + "@" + hash(bytes), List.of());
    }

    static QuestStructure load(MinecraftServer server, QuestLocationSpec spec) throws IOException {
        var pieces = spec.pieces();
        if (pieces.isEmpty()) return validatePolicy(load(server, spec.structure()), spec);
        var blocks = new LinkedHashMap<BlockPos, BlockState>();
        var versions = new StringJoiner("\n");
        int x = 0, y = 0, z = 0;
        var extents = new ArrayList<net.minecraft.util.math.Box>();
        var parts = new ArrayList<Part>();
        for (var piece : pieces) {
            var template = load(server, piece.structure());
            var offset = piece.offset();
            var limit = offset.add(template.size());
            var bounds = new net.minecraft.util.math.Box(offset.getX(), offset.getY(), offset.getZ(),
                    limit.getX(), limit.getY(), limit.getZ());
            require(extents.stream().noneMatch(bounds::intersects), "Overlapping piece extents at " + offset.toShortString());
            extents.add(bounds);
            x = Math.max(x, limit.getX());
            y = Math.max(y, limit.getY());
            z = Math.max(z, limit.getZ());
            require(x <= 64 && y <= 32 && z <= 64 && blocks.size() + template.blocks().size() <= MAX_BLOCKS,
                    "Composite exceeds 64 × 32 × 64 or " + MAX_BLOCKS + " blocks");
            template.blocks().forEach((at, state) -> blocks.put(offset.add(at), state));
            versions.add(offset.toShortString() + " " + template.resourceVersion());
            parts.add(new Part(template.resourceVersion(), offset, template.size()));
        }
        return validatePolicy(new QuestStructure(new Vec3i(x, y, z), Collections.unmodifiableMap(blocks),
                "composite@" + hash(versions.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)), List.copyOf(parts)), spec);
    }

    private static QuestStructure validatePolicy(QuestStructure structure, QuestLocationSpec spec) {
        var size = structure.size();
        require(!structure.blocks().isEmpty(), "Empty structure");
        var actual = QuestPlacementRules.Size.classify(size, structure.blocks().size());
        require(spec.category() == null || spec.category() == actual, "Declared placement category differs from " + actual);
        require(spec.policy() != QuestLocationSpec.Policy.STRICT
                || size.getX() <= 12 && size.getY() <= 16 && size.getZ() <= 12, "Large templates require OPERATOR_APPROVED");
        return structure;
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static QuestStructure decode(NbtCompound nbt, net.minecraft.registry.RegistryWrapper.WrapperLookup registries) {
        require(nbt.getInt("DataVersion") == 3955, "Re-export template in Minecraft 1.21.1");
        require(nbt.contains("size", NbtElement.LIST_TYPE) && nbt.contains("palette", NbtElement.LIST_TYPE)
                && nbt.contains("blocks", NbtElement.LIST_TYPE) && !nbt.contains("palettes")
                && (!nbt.contains("entities") || nbt.get("entities") instanceof NbtList list && list.isEmpty()),
                "Expected one palette and no entities");
        var size = vector(nbt, "size");
        require(size.getX() >= 1 && size.getX() <= 64 && size.getZ() >= 1 && size.getZ() <= 64
                && size.getY() >= 1 && size.getY() <= 32, "Template size must fit 64 × 32 × 64");
        var palette = new ArrayList<BlockState>();
        var lookup = registries.getWrapperOrThrow(RegistryKeys.BLOCK);
        for (var element : nbt.getList("palette", NbtElement.COMPOUND_TYPE)) {
            var row = (NbtCompound) element;
            var id = Identifier.tryParse(row.getString("Name"));
            require(id != null && id.getNamespace().equals("minecraft")
                    && QuestStructureMaterials.contains(id.getPath()), "Unsupported template block " + id);
            require(lookup.getOptional(net.minecraft.registry.RegistryKey.of(RegistryKeys.BLOCK, id)).isPresent(),
                    "Unknown block " + id);
            var state = NbtHelper.toBlockState(lookup, row);
            if (row.contains("Properties")) {
                require(row.contains("Properties", NbtElement.COMPOUND_TYPE), "Invalid block properties " + id);
                var props = row.getCompound("Properties");
                var normalized = NbtHelper.fromBlockState(state).getCompound("Properties");
                for (var name : props.getKeys()) require(props.contains(name, NbtElement.STRING_TYPE)
                        && normalized.contains(name, NbtElement.STRING_TYPE)
                        && props.getString(name).equals(normalized.getString(name)), "Invalid block state " + id + "/" + name);
            }
            require(state.getFluidState().isEmpty(), "Wet block state " + id);
            palette.add(state);
        }
        var blocks = new LinkedHashMap<BlockPos, BlockState>();
        var visited = new HashSet<BlockPos>();
        for (var element : nbt.getList("blocks", NbtElement.COMPOUND_TYPE)) {
            var row = (NbtCompound) element;
            var pos = vector(row, "pos");
            int state = row.getInt("state");
            require(!row.contains("nbt") && row.contains("state", NbtElement.INT_TYPE)
                    && contains(size, pos) && state >= 0 && state < palette.size()
                    && visited.add(pos), "Invalid block record at " + pos.toShortString());
            var block = palette.get(state);
            if (!block.isAir() && !block.isOf(net.minecraft.block.Blocks.STRUCTURE_VOID)) blocks.put(pos, block);
        }
        require(blocks.size() <= MAX_BLOCKS, "Oversized structure");
        return new QuestStructure(size, Collections.unmodifiableMap(blocks), "", List.of());
    }

    void validate(QuestLocationSpec spec, Collection<QuestScene.Site> sites) {
        spec.points().forEach((id, pos) -> require(contains(size, pos), "Point outside template: " + spec.id() + "/" + id));
        for (var site : sites) {
            if (!spec.id().equals(site.location())) continue;
            var point = spec.points().get(site.point());
            if (site.block() == null) {
                require(contains(size, point.up()) && !blocks.containsKey(point)
                        && !blocks.containsKey(point.up())
                        && (point.getY() == 0 || blocks.containsKey(point.down())),
                        "Enemy point requires supported standing room: " + spec.id() + "/" + site.point());
                continue;
            }
            var block = blocks.get(point);
            require(block != null && net.minecraft.registry.Registries.BLOCK.getId(block.getBlock()).toString().equals(site.block()),
                    "Point " + spec.id() + "/" + site.point() + " requires " + site.block());
        }
    }

    private static boolean contains(Vec3i size, BlockPos pos) {
        return pos.getX() >= 0 && pos.getX() < size.getX() && pos.getY() >= 0 && pos.getY() < size.getY()
                && pos.getZ() >= 0 && pos.getZ() < size.getZ();
    }

    private static BlockPos vector(NbtCompound row, String key) {
        var list = row.getList(key, NbtElement.INT_TYPE);
        require(list.size() == 3, "Invalid " + key + " vector");
        return new BlockPos(list.getInt(0), list.getInt(1), list.getInt(2));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw QuestJson.invalid(message);
    }
}
