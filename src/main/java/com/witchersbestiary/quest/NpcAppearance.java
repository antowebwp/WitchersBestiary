package com.witchersbestiary.quest;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record NpcAppearance(String body, String face, String hair, String outfit, List<String> accessories,
                            String beard, String headwear) {
    private static final String NONE = "none";
    private static final Catalog CATALOG = Catalog.load();
    public static final Set<String> HAIR = Set.copyOf(CATALOG.hair());
    public static final Set<String> OUTFITS = Set.copyOf(CATALOG.outfits());
    public static final Set<String> ACCESSORIES = Set.copyOf(CATALOG.accessories());
    private static final Set<String> BEARDS = Set.copyOf(CATALOG.beards());
    private static final Set<String> HEADWEAR = Set.copyOf(CATALOG.headwear());
    private static final Set<String> BODIES = Set.of("male", "female");
    private static final int MAX_ACCESSORIES = 4;
    static final NpcAppearance DEFAULT = new NpcAppearance("male", "male_01", "loose_brown", "peasant", List.of());

    public NpcAppearance(String body, String face, String hair, String outfit, List<String> accessories) {
        this(body, face, hair, outfit, accessories, defaultBeard(face), NONE);
    }

    public NpcAppearance {
        require("body", body, BODIES);
        require("face", face, CATALOG.faces(body));
        require("hair", hair, HAIR);
        require("outfit", outfit, OUTFITS);
        require("beard", beard, BEARDS);
        require("headwear", headwear, HEADWEAR);
        accessories = List.copyOf(accessories);
        if (!outfitAllowed(body, outfit) || !beardAllowed(face, beard)
                || accessories.size() > MAX_ACCESSORIES || Set.copyOf(accessories).size() != accessories.size())
            throw new IllegalArgumentException("Invalid Story NPC combination");
        Set<String> occupied = new LinkedHashSet<>();
        for (String accessory : accessories) {
            require("accessory", accessory, ACCESSORIES);
            if (!accessoryAllowed(hair, outfit, headwear, accessory) || !occupied.add(accessorySlot(accessory)))
                throw new IllegalArgumentException("Conflicting Story NPC accessory: " + accessory);
        }
    }

    static NpcAppearance parse(JsonObject json) {
        QuestJson.fields(json, "body", "face", "hair", "outfit", "accessories", "beard", "headwear");
        var accessories = new ArrayList<String>();
        if (json.has("accessories")) {
            var elements = json.get("accessories");
            if (!elements.isJsonArray() || elements.getAsJsonArray().size() > MAX_ACCESSORIES)
                throw new IllegalArgumentException("Expected up to four NPC accessories");
            for (var element : elements.getAsJsonArray()) {
                if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString())
                    throw new IllegalArgumentException("Expected an NPC accessory ID");
                accessories.add(element.getAsString());
            }
        }
        String face = optionalId(json, "face");
        return resolve(optionalId(json, "body"), face, optionalId(json, "hair"), optionalId(json, "outfit"),
                accessories, optionalId(json, "beard"), optionalId(json, "headwear"));
    }

    private static String optionalId(JsonObject json, String slot) {
        if (!json.has(slot)) return null;
        var value = json.get(slot);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("Expected a Story NPC " + slot + " ID");
        return value.getAsString();
    }

    private static NpcAppearance resolve(String body, String face, String hair, String outfit,
                                         List<String> accessories, String beard, String headwear) {
        String inferredBody = CATALOG.femaleFaces().contains(Objects.toString(face, "")) ? "female" : "male";
        body = choose("body", body, inferredBody, BODIES);
        face = choose("face", face, body + "_01", CATALOG.faces(body));
        hair = choose("hair", hair, DEFAULT.hair(), HAIR);
        outfit = choose("outfit", outfit, DEFAULT.outfit(), OUTFITS);
        if (!outfitAllowed(body, outfit)) outfit = fallback("outfit", outfit, DEFAULT.outfit());
        beard = choose("beard", beard, defaultBeard(face), BEARDS);
        if (!beardAllowed(face, beard)) beard = fallback("beard", beard, defaultBeard(face));
        headwear = choose("headwear", headwear, NONE, HEADWEAR);
        var selected = new ArrayList<String>();
        Set<String> occupied = new LinkedHashSet<>();
        for (String accessory : accessories) {
            if (selected.size() < MAX_ACCESSORIES && ACCESSORIES.contains(accessory)
                    && accessoryAllowed(hair, outfit, headwear, accessory) && occupied.add(accessorySlot(accessory))) {
                selected.add(accessory);
            } else {
                fallback("accessory", accessory, NONE);
            }
        }
        return new NpcAppearance(body, face, hair, outfit, selected, beard, headwear);
    }

    private static String choose(String slot, String value, String defaultValue, Set<String> legal) {
        if (value == null) return defaultValue;
        return legal.contains(value) ? value : fallback(slot, value, defaultValue);
    }

    private static String fallback(String slot, String requested, String replacement) {
        String safe = requested.replaceAll("[^a-zA-Z0-9_.-]", "?");
        QuestServer.LOG.warn("Story NPC {} '{}' unavailable or incompatible; using '{}'",
                slot, safe.substring(0, Math.min(64, safe.length())), replacement);
        return replacement;
    }

    private static String defaultBeard(String face) { return "male_02".equals(face) ? "gray_fork" : NONE; }

    private static boolean outfitAllowed(String body, String outfit) {
        return !outfit.equals("candlekeeper") || body.equals("male");
    }

    private static boolean beardAllowed(String face, String beard) {
        return !beard.equals("gray_fork") || face.equals("male_02");
    }

    private static boolean accessoryAllowed(String hair, String outfit, String headwear, String accessory) {
        return switch (accessory) {
            case "scarf" -> headwear.equals(NONE) && !hair.equals("hood");
            case "satchel" -> Set.of("peasant", "traveler", "candlekeeper").contains(outfit);
            case "leather_bag", "herb_pouch" -> !CATALOG.longCoats().contains(outfit);
            case "brooch" -> !outfit.equals("guard") && !CATALOG.raisedFronts().contains(outfit);
            case "spectacles" -> headwear.equals(NONE) && !hair.equals("hood");
            default -> true;
        };
    }

    private static String accessorySlot(String accessory) {
        return switch (accessory) {
            case "scarf", "brooch" -> "neck";
            case "satchel", "leather_bag", "herb_pouch" -> "bag";
            default -> accessory;
        };
    }

    public String visibleHair() { return headwear.equals(NONE) ? hair : NONE; }

    private static void require(String slot, String value, Set<String> legal) {
        if (value == null || !legal.contains(value))
            throw new IllegalArgumentException("Invalid NPC " + slot + ": " + value);
    }

    String packed() {
        String legacy = String.join("|", body, face, hair, outfit, String.join(",", accessories));
        if (beard.equals(defaultBeard(face)) && headwear.equals(NONE)) return legacy;
        return String.join("|", legacy, beard, headwear);
    }

    static NpcAppearance unpack(String encoded) {
        var slots = encoded.split("\\|", -1);
        if (slots.length != 5 && slots.length != 7) {
            QuestServer.LOG.warn("Unexpected Story NPC appearance format; using the default");
            return DEFAULT;
        }
        return resolve(slots[0], slots[1], slots[2], slots[3],
                slots[4].isEmpty() ? List.of() : List.of(slots[4].split(",", -1)),
                slots.length == 7 ? slots[5] : null, slots.length == 7 ? slots[6] : null);
    }

    private record Catalog(Set<String> maleFaces, Set<String> femaleFaces, Set<String> hair, Set<String> outfits,
                           Set<String> accessories, Set<String> beards, Set<String> headwear,
                           Set<String> longCoats, Set<String> raisedFronts) {
        Set<String> faces(String body) { return body.equals("female") ? femaleFaces : maleFaces; }

        static Catalog load() {
            String path = "/assets/witchersbestiary/story_npc/appearance_catalog.json";
            try (var reader = new InputStreamReader(
                    Objects.requireNonNull(NpcAppearance.class.getResourceAsStream(path), path), StandardCharsets.UTF_8)) {
                return new Gson().fromJson(reader, Catalog.class);
            } catch (IOException e) {
                throw new IllegalStateException("Could not read the built-in Story NPC catalog", e);
            }
        }
    }
}
