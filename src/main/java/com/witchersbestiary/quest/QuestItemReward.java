package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryOps;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

record QuestItemReward(String id, int count, String components) {
    static QuestItemReward read(JsonObject json) {
        return read(json, true);
    }

    static QuestItemReward restore(JsonObject json) {
        return read(json, false);
    }

    private static QuestItemReward read(JsonObject json, boolean validateRegistry) {
        QuestJson.fields(json, "type", "item", "count", "components");
        if (!QuestJson.string(json, "type", 12).equals("item")) throw QuestJson.invalid("Unsupported reward type");
        String id = QuestJson.id(json, "item");
        var item = Identifier.of(id);
        if (id.equals("minecraft:air") || validateRegistry && !Registries.ITEM.containsId(item))
            throw QuestJson.invalid("Unknown reward item " + id);
        String components = null;
        if (json.has("components")) {
            var object = QuestJson.object(json.get("components"));
            components = object.toString();
            if (components.length() > 4096) throw QuestJson.invalid("Reward components are too large");
            for (String key : object.keySet()) {
                var component = Identifier.tryParse(key.startsWith("!") ? key.substring(1) : key);
                if (component == null || validateRegistry && !Registries.DATA_COMPONENT_TYPE.containsId(component))
                    throw QuestJson.invalid("Unknown reward component " + key);
            }
        }
        return new QuestItemReward(id, QuestJson.number(json, "count", 1, 64), components);
    }

    JsonObject write() {
        var json = new JsonObject();
        json.addProperty("type", "item");
        json.addProperty("item", id);
        json.addProperty("count", count);
        if (components != null) json.add("components", JsonParser.parseString(components));
        return json;
    }

    ItemStack stack(ServerPlayerEntity player) {
        if (!Registries.ITEM.containsId(Identifier.of(id))) throw QuestJson.invalid("Unavailable reward item " + id);
        var json = new JsonObject();
        json.addProperty("id", id);
        if (components != null) json.add("components", JsonParser.parseString(components));
        return ItemStack.CODEC.parse(RegistryOps.of(JsonOps.INSTANCE, player.getRegistryManager()), json)
                .getOrThrow();
    }
}
