package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import com.witchersbestiary.notes.NoteContent;
import com.witchersbestiary.notes.NoteHandler;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.RaycastContext;

final class QuestScene {
    record Site(String dimension, BlockPos pos, String block, String anchor, String legacyBlock,
                String quest, String location, String point) {
        Site(String dimension, BlockPos pos, String block, String anchor) {
            this(dimension, pos, block, anchor, null, null, null, null);
        }

        Site bind(String quest, Map<String, QuestLocationSpec> locations) {
            if (location == null) return this;
            if (village()) return new Site(null, pos, null, null, null, quest, location, point);
            var spec = locations.get(location);
            if (spec == null || !spec.points().containsKey(point))
                throw QuestJson.invalid("Unknown point " + location + "/" + point);
            return new Site(null, spec.points().get(point), block, null, legacyBlock, quest, location, point);
        }
        boolean village() { return "$village".equals(location); }

        Site resolve(net.minecraft.server.MinecraftServer server, QuestLedger.Run run) {
            return village() ? QuestServer.villagePoint(server, this, run) : resolve(server);
        }

        Site resolve(net.minecraft.server.MinecraftServer server) {
            if (village()) return null;
            Site target = this;
            if (location != null) {
                var adventure = QuestServer.adventure(server);
                return adventure == null ? null : adventure.resolve(this);
            }
            if (anchor != null) {
                var at = QuestServer.location(server, anchor);
                if (at == null) return null;
                target = new Site(at.dimension(), at.transform(pos), block, null, legacyBlock, null, null, null);
            }
            if (legacyBlock == null) return target;
            var key = net.minecraft.registry.RegistryKey.of(net.minecraft.registry.RegistryKeys.WORLD,
                    Identifier.of(target.dimension()));
            var world = server.getWorld(key);
            if (world == null) return target;
            var above = target.pos().up();
            if (world.isChunkLoaded(net.minecraft.util.math.ChunkPos.toLong(above))
                    && legacyBlock.equals(Registries.BLOCK.getId(world.getBlockState(above).getBlock()).toString()))
                return new Site(target.dimension(), above, legacyBlock, null);
            return target;
        }

        boolean nearby(ServerPlayerEntity player, double range) {
            var world = player.getServerWorld();
            return dimension.equals(world.getRegistryKey().getValue().toString())
                    && player.getEyePos().squaredDistanceTo(pos.toCenterPos()) <= range * range
                    && world.isChunkLoaded(net.minecraft.util.math.ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4))
                    && matchesBlock(world);
        }

        private boolean matchesBlock(net.minecraft.world.World world) {
            var actual = Registries.BLOCK.getId(world.getBlockState(pos).getBlock()).toString();
            return block == null || block.equals(actual);
        }

        boolean aimed(ServerPlayerEntity player) {
            if (!player.isAlive() || player.isSpectator() || !nearby(player, 4.5)) return false;
            var eye = player.getEyePos();
            var ray = player.getServerWorld().raycast(new RaycastContext(eye,
                    eye.add(player.getRotationVector().multiply(4.5)), RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, player));
            return ray.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK
                    && acceptsHit(player.getServerWorld(), ray.getBlockPos());
        }

        boolean tallDoor(net.minecraft.world.World world) {
            var state = world.getBlockState(pos);
            return state.getBlock() instanceof net.minecraft.block.DoorBlock
                    && state.get(net.minecraft.state.property.Properties.DOUBLE_BLOCK_HALF) == net.minecraft.block.enums.DoubleBlockHalf.LOWER
                    && world.getBlockState(pos.up()).isOf(state.getBlock())
                    && world.getBlockState(pos.up()).get(net.minecraft.state.property.Properties.DOUBLE_BLOCK_HALF)
                        == net.minecraft.block.enums.DoubleBlockHalf.UPPER;
        }

        boolean acceptsHit(net.minecraft.world.World world, BlockPos hit) {
            return pos.equals(hit) || pos.up().equals(hit) && tallDoor(world);
        }
    }

    enum Visual { BLOOD, DRAG_MARKS, GASH, DEBRIS, TRACE }

    record Interaction(String type, String id, Site site, int order, Document document,
                       Visual visual, QuestText feedback, boolean highlight, QuestText effect, QuestText repeatFeedback) {}

    record Document(NoteContent fallback, Map<String, NoteContent> translations) {
        NoteContent forPlayer(ServerPlayerEntity player) {
            String locale = player.getClientOptions().language().toLowerCase(Locale.ROOT);
            return translations.getOrDefault(locale, fallback);
        }
    }

    private static NoteContent manuscript(JsonObject row, String id) {
        String title = QuestJson.string(row, "title", NoteContent.MAX_TITLE);
        var pages = List.of(QuestJson.string(row, "text", NoteContent.MAX_PAGE));
        if (!NoteContent.valid(title, pages)) throw QuestJson.invalid("Invalid document text");
        return new NoteContent(title, pages, true, Optional.of(Identifier.of(id)));
    }

    static Site site(JsonObject owner, boolean blockRequired) {
        var json = QuestJson.object(owner.get("site"));
        if (json.has("villagePoint")) {
            QuestJson.fields(json, "villagePoint");
            return new Site(null, BlockPos.ORIGIN, null, null, null, null, "$village", QuestJson.key(json, "villagePoint"));
        }
        QuestJson.fields(json, "dimension", "anchor", "x", "y", "z", "block", "location", "point");
        String block = blockRequired ? QuestJson.id(json, "block") : null;
        if (blockRequired != json.has("block") || (block != null && (block.equals("minecraft:air")
                || !Registries.BLOCK.containsId(Identifier.of(block)))))
            throw new IllegalArgumentException("Invalid block at quest site");
        if (json.has("location") || json.has("point")) {
            QuestJson.fields(json, "location", "point", "block");
            return new Site(null, BlockPos.ORIGIN, block, null, null, null,
                    QuestJson.key(json, "location"), QuestJson.key(json, "point"));
        }
        if (json.has("anchor") == json.has("dimension")) throw QuestJson.invalid("Use either dimension or anchor");
        boolean relative = json.has("anchor");
        return new Site(relative ? null : QuestJson.id(json, "dimension"),
                relative ? QuestLocations.offset(json) : new BlockPos(QuestJson.number(json, "x", -29_999_984, 29_999_984),
                        QuestJson.number(json, "y", -2048, 2047), QuestJson.number(json, "z", -29_999_984, 29_999_984)),
                block, relative ? QuestJson.id(json, "anchor") : null);
    }

    static Document document(JsonObject row, String id) {
        QuestJson.fields(row, "title", "text", "translations");
        var translations = new HashMap<String, NoteContent>();
        for (var entry : row.has("translations") ? QuestJson.object(row.get("translations")).entrySet()
                : java.util.Collections.<Map.Entry<String, com.google.gson.JsonElement>>emptySet()) {
            if (!entry.getKey().matches("[a-z]{2,3}_[a-z]{2,4}")) throw QuestJson.invalid("Invalid document locale");
            var translation = QuestJson.object(entry.getValue());
            QuestJson.fields(translation, "title", "text");
            translations.put(entry.getKey(), manuscript(translation, id));
        }
        return new Document(manuscript(row, id), Map.copyOf(translations));
    }

    static Interaction interaction(JsonObject json, String quest, Map<String, QuestLocationSpec> locations) {
        String type = QuestJson.string(json, "type", 128);
        if (!Set.of("interact_with_object", "investigate_clue", "read_document").contains(type)) return null;
        String id = QuestJson.id(json, "target");
        Document doc = null;
        if (type.equals("read_document")) doc = document(QuestJson.object(json.get("document")), id);
        int order = json.has("order") ? QuestJson.number(json, "order", 1, 8) : 0;
        var site = site(json, true).bind(quest, locations);
        if (json.has("legacyBlock")) {
            var legacy = QuestJson.id(json, "legacyBlock");
            if (legacy.equals("minecraft:air") || !Registries.BLOCK.containsId(Identifier.of(legacy)))
                throw QuestJson.invalid("Invalid legacy clue surface");
            if (site.location() != null) throw QuestJson.invalid("legacyBlock is only supported on legacy sites");
            site = new Site(site.dimension(), site.pos(), site.block(), site.anchor(), legacy, null, null, null);
        }
        var visual = json.has("visual") ? Visual.valueOf(QuestJson.string(json, "visual", 16)) : Visual.GASH;
        var feedback = json.has("feedback") ? QuestJson.text(json, "feedback", 500) : null;
        boolean highlight = type.equals("investigate_clue") || json.has("highlight") && QuestJson.bool(json, "highlight");
        var effect = json.has("effect") ? QuestJson.text(json, "effect", 500) : null;
        var repeatFeedback = json.has("repeatFeedback") ? QuestJson.text(json, "repeatFeedback", 500) : feedback;
        return new Interaction(type, id, site, order, doc, visual, feedback, highlight, effect, repeatFeedback);
    }

    static UUID unique(UUID instance, String node, String type, String target) {
        return UUID.nameUUIDFromBytes((instance + "/" + node + "/" + type + "/" + target).getBytes(StandardCharsets.UTF_8));
    }

    static boolean openDocument(ServerPlayerEntity player, NoteContent note) {
        var opening = new NoteHandler.Open(UUID.randomUUID(), note);
        return player.openHandledScreen(new ExtendedScreenHandlerFactory<NoteHandler.Open>() {
            @Override public NoteHandler.Open getScreenOpeningData(ServerPlayerEntity viewer) { return opening; }
            @Override public Text getDisplayName() { return opening.content().title().isEmpty()
                    ? QuestServer.message("document") : Text.literal(opening.content().title()); }
            @Override public ScreenHandler createMenu(int syncId, PlayerInventory inventory, PlayerEntity viewer) {
                return new NoteHandler(syncId, inventory, opening);
            }
        }).isPresent();
    }

    private QuestScene() {}
}
