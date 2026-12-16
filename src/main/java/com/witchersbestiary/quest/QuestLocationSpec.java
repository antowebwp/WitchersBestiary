package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

record QuestLocationSpec(String id, QuestText name, Map<String, BlockPos> points, Existing existing,
                         Identifier structure, String from, int minDistance, int maxDistance, Set<Identifier> biomes,
                         List<Piece> pieces, Policy policy, String variant, int priority, QuestPlacementRules.Size category,
                         List<QuestLocationSpec> variants) {
    enum Policy { STRICT, OPERATOR_APPROVED }
    record Piece(Identifier structure, BlockPos offset) {}

    QuestLocationSpec(String id, QuestText name, Map<String, BlockPos> points, Existing existing, Identifier structure,
                      String from, int min, int max, Set<Identifier> biomes) {
        this(id, name, points, existing, structure, from, min, max, biomes, List.of(), Policy.STRICT, "", 0, null, List.of());
    }
    record Existing(String dimension, BlockPos origin, int rotation) {}
    record Navigation(QuestScene.Site site, boolean distance) {}

    String templateKey() { return variant.isEmpty() ? id : id + "/" + variant; }

    List<QuestLocationSpec> options() {
        if (variants.isEmpty()) return List.of(this);
        return java.util.stream.Stream.concat(java.util.stream.Stream.of(this), variants.stream())
                .sorted(Comparator.comparingInt(QuestLocationSpec::priority).thenComparing(QuestLocationSpec::variant)).toList();
    }

    QuestLocationSpec option(String key) {
        return options().stream().filter(option -> option.variant().equals(key)).findFirst()
                .orElseThrow(() -> QuestJson.invalid("Unknown placement variant " + key));
    }

    static Map<String, QuestLocationSpec> parse(JsonObject json, String lock) {
        var locations = new LinkedHashMap<String, QuestLocationSpec>();
        for (var row : QuestJson.list(json, "locations", json.has("locations") ? 1 : 0, 6, value -> value)) {
            String id = QuestJson.key(row, "id");
            var name = QuestJson.text(row, "name", 100);
            var points = points(row);
            QuestLocationSpec location;
            switch (QuestJson.string(row, "mode", 16)) {
                case "EXISTING" -> {
                    QuestJson.fields(row, "id", "name", "mode", "points", "position", "rotation");
                    var rotation = row.has("rotation") ? QuestJson.number(row, "rotation", 0, 3) : 0;
                    Existing existing;
                    if (row.has("position")) {
                        var pos = QuestJson.object(row.get("position"));
                        QuestJson.fields(pos, "dimension", "x", "y", "z");
                        existing = new Existing(QuestJson.id(pos, "dimension"), new BlockPos(
                                QuestJson.number(pos, "x", -29_999_984, 29_999_984),
                                QuestJson.number(pos, "y", -2048, 2047),
                                QuestJson.number(pos, "z", -29_999_984, 29_999_984)), rotation);
                    } else {
                        if (!locations.isEmpty()) throw QuestJson.invalid("Only the first location can use the quest giver");
                        existing = new Existing(null, null, rotation);
                    }
                    location = new QuestLocationSpec(id, name, Map.copyOf(points), existing, null, null, 0, 0, Set.of());
                }
                case "GENERATED" -> {
                    QuestJson.fields(row, "id", "name", "mode", "points", "structure", "from", "distance", "biomes", "pieces", "policy", "category", "variants");
                    String from = QuestJson.key(row, "from");
                    if (!locations.containsKey(from)) throw QuestJson.invalid("Unknown or forward location reference " + from);
                    var distance = row.has("distance") ? QuestJson.object(row.get("distance")) : null;
                    if (distance != null) QuestJson.fields(distance, "min", "max");
                    int min = distance == null ? 200 : QuestJson.number(distance, "min", 32, 1024);
                    int max = distance == null ? 800 : QuestJson.number(distance, "max", min, 1024);
                    var biomes = Set.copyOf(QuestJson.list(row, "biomes", 0, 32, biome -> {
                        QuestJson.fields(biome, "id");
                        return Identifier.of(QuestJson.id(biome, "id"));
                    }));
                    if (row.has("pieces") == row.has("structure")) throw QuestJson.invalid("Use structure or pieces");
                    var policy = row.has("policy") ? Policy.valueOf(QuestJson.string(row, "policy", 24)) : Policy.STRICT;
                    var variants = variants(row, id, name, points, from, min, max, biomes, policy);
                    location = new QuestLocationSpec(id, name, points, null,
                            row.has("structure") ? resource(row) : null, from, min, max, biomes, pieces(row), policy,
                            "", 0, category(row), variants);
                }
                default -> throw QuestJson.invalid("Unknown location mode in " + id);
            }
            if (locations.putIfAbsent(id, location) != null) throw QuestJson.invalid("Duplicate location " + id);
        }
        if (!locations.isEmpty() && (lock == null || json.has("location")))
            throw QuestJson.invalid("locations requires EXCLUSIVE access and replaces the legacy location field");
        return Collections.unmodifiableMap(locations);
    }

    private static Map<String, BlockPos> points(JsonObject row) {
        var points = new LinkedHashMap<String, BlockPos>();
        for (var point : QuestJson.list(row, "points", 1, 32, value -> value)) {
            QuestJson.fields(point, "id", "x", "y", "z");
            if (points.putIfAbsent(QuestJson.key(point, "id"), QuestLocations.offset(point)) != null)
                throw QuestJson.invalid("Duplicate point");
        }
        return Map.copyOf(points);
    }

    private static List<Piece> pieces(JsonObject row) {
        return QuestJson.list(row, "pieces", row.has("pieces") ? 1 : 0, 64, piece -> {
            QuestJson.fields(piece, "structure", "offset");
            var offset = QuestJson.object(piece.get("offset"));
            QuestJson.fields(offset, "x", "y", "z");
            return new Piece(resource(piece), new BlockPos(QuestJson.number(offset, "x", 0, 63),
                    QuestJson.number(offset, "y", 0, 31), QuestJson.number(offset, "z", 0, 63)));
        });
    }

    private static QuestPlacementRules.Size category(JsonObject row) {
        return row.has("category") ? QuestPlacementRules.Size.valueOf(QuestJson.string(row, "category", 8)) : null;
    }

    private static List<QuestLocationSpec> variants(JsonObject row, String id, QuestText name, Map<String, BlockPos> points,
                                                     String from, int min, int max, Set<Identifier> biomes, Policy policy) {
        if (!row.has("variants")) return List.of();
        if (policy != Policy.STRICT) throw QuestJson.invalid("Automatic variants require STRICT");
        var ids = new HashSet<String>();
        return QuestJson.list(row, "variants", 1, 3, option -> {
            QuestJson.fields(option, "id", "priority", "structure", "pieces", "points", "distance", "biomes",
                    "category", "position", "rotation");
            String variant = QuestJson.key(option, "id");
            if (!ids.add(variant)) throw QuestJson.invalid("Duplicate placement variant " + variant);
            var markers = option.has("points") ? points(option) : points;
            if (!markers.keySet().equals(points.keySet())) throw QuestJson.invalid("Variant must preserve named point IDs");
            int priority = option.has("priority") ? QuestJson.number(option, "priority", 1, 100) : 10;
            int kinds = (option.has("structure") ? 1 : 0) + (option.has("pieces") ? 1 : 0) + (option.has("position") ? 1 : 0);
            if (kinds != 1) throw QuestJson.invalid("Variant needs exactly one structure, pieces or position");
            Existing fixed = null;
            if (option.has("position")) {
                var pos = QuestJson.object(option.get("position"));
                QuestJson.fields(pos, "dimension", "x", "y", "z");
                fixed = new Existing(QuestJson.id(pos, "dimension"),
                        new BlockPos(QuestJson.number(pos, "x", -29_999_984, 29_999_984),
                                QuestJson.number(pos, "y", -2048, 2047), QuestJson.number(pos, "z", -29_999_984, 29_999_984)),
                        option.has("rotation") ? QuestJson.number(option, "rotation", 0, 3) : 0);
            } else if (option.has("rotation")) throw QuestJson.invalid("Variant rotation requires a fixed position");
            var distance = option.has("distance") ? QuestJson.object(option.get("distance")) : null;
            if (distance != null) QuestJson.fields(distance, "min", "max");
            int variantMin = distance == null ? min : QuestJson.number(distance, "min", 32, 1024);
            int variantMax = distance == null ? max : QuestJson.number(distance, "max", variantMin, 1024);
            var habitats = option.has("biomes") ? Set.copyOf(QuestJson.list(option, "biomes", 0, 32, biome -> {
                QuestJson.fields(biome, "id");
                return Identifier.of(QuestJson.id(biome, "id"));
            })) : biomes;
            return new QuestLocationSpec(id, name, markers, fixed, option.has("structure") ? resource(option) : null,
                    from, variantMin, variantMax, habitats, pieces(option), policy, variant, priority, category(option), List.of());
        });
    }

    private static Identifier resource(JsonObject row) {
        var id = Identifier.of(QuestJson.id(row, "structure"));
        if (Arrays.stream(id.getPath().split("/", -1))
                .anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals("..")))
            throw QuestJson.invalid("Invalid structure resource path " + id);
        return id;
    }

    static Navigation navigation(JsonObject row, String quest, Map<String, QuestLocationSpec> locations) {
        if (!row.has("navigation")) return null;
        var json = QuestJson.object(row.get("navigation"));
        QuestJson.fields(json, "site", "distance");
        var site = QuestScene.site(json, false).bind(quest, locations);
        if (site.location() == null) throw QuestJson.invalid("Navigation requires a named point");
        return new Navigation(site, json.has("distance") && QuestJson.bool(json, "distance"));
    }
}
