package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/** Register trusted Java handlers before the server loads definitions. Compilers must validate parameters. */
public final class QuestTypes {
    public record Event(String type, String target, java.util.UUID instance, java.util.UUID subject,
                        String qualifier, java.util.UUID receipt) {
        public Event(String type, String target) { this(type, target, null, null, null, null); }
    }
    public record Context(Map<String, String> flags, java.util.function.ToIntFunction<String> itemCount,
                          net.minecraft.server.network.ServerPlayerEntity player) {
        public Context(Map<String, String> flags, java.util.function.ToIntFunction<String> itemCount) {
            this(flags, itemCount, null);
        }
    }

    @FunctionalInterface
    public interface Action {
        void apply(Map<String, String> flags);
    }

    private static final Map<String, Function<JsonObject, Predicate<Event>>> OBJECTIVES = new HashMap<>();
    private static final Map<String, Function<JsonObject, Predicate<Context>>> CONDITIONS = new HashMap<>();
    private static final Map<String, Function<JsonObject, Action>> ACTIONS = new HashMap<>();

    static {
        registerObjective("kill", json -> {
            QuestJson.fields(json, "type", "label", "count", "entity", "targetTag", "instanceBound");
            String entity = QuestJson.id(json, "entity");
            if (!net.minecraft.registry.Registries.ENTITY_TYPE.containsId(net.minecraft.util.Identifier.of(entity)))
                throw new IllegalArgumentException("Unknown entity " + entity);
            String tag = json.has("targetTag") ? QuestJson.key(json, "targetTag") : null;
            Boolean bound = json.has("instanceBound") ? QuestJson.bool(json, "instanceBound") : null;
            return event -> event.type().equals("kill") && event.target().equals(entity)
                    && (bound == null || bound == (event.instance() != null)) && (tag == null || tag.equals(event.qualifier()));
        });
        registerObjective("talk_to_npc", json -> {
            QuestJson.fields(json, "type", "label", "count", "target", "npcUuid", "reply", "line");
            if (json.has("line") && json.has("reply")) throw QuestJson.invalid("A witness line requires a talk objective without reply");
            String target = QuestJson.id(json, "target");
            var npc = json.has("npcUuid") ? java.util.UUID.fromString(QuestJson.string(json, "npcUuid", 36)) : null;
            String reply = json.has("reply") ? QuestJson.key(json, "reply") : null;
            return event -> event.type().equals("talk_to_npc") && target.equals(event.target())
                    && (npc == null || npc.equals(event.subject())) && java.util.Objects.equals(reply, event.qualifier());
        });
        for (String type : java.util.List.of("interact_with_object", "read_document", "investigate_clue")) {
            registerObjective(type, json -> {
                switch (type) {
                    case "read_document" -> QuestJson.fields(json, "type", "label", "count", "target", "site", "document", "feedback", "order", "highlight", "repeatFeedback");
                    case "investigate_clue" -> QuestJson.fields(json, "type", "label", "count", "target", "site", "order", "visual", "feedback", "legacyBlock", "effect", "repeatFeedback");
                    default -> QuestJson.fields(json, "type", "label", "count", "target", "site", "feedback", "effect", "order", "repeatFeedback", "highlight");
                }
                String target = QuestJson.id(json, "target");
                return event -> type.equals(event.type()) && target.equals(event.target()) && event.instance() != null;
            });
        }
        registerCondition("has_item", json -> {
            QuestJson.fields(json, "type", "item", "count");
            String item = QuestJson.id(json, "item");
            int count = QuestJson.number(json, "count", 1, 2304);
            if (item.equals("minecraft:air") ||
                    !net.minecraft.registry.Registries.ITEM.containsId(net.minecraft.util.Identifier.of(item)))
                throw new IllegalArgumentException("Unknown or invalid item " + item);
            return context -> context.itemCount().applyAsInt(item) >= count;
        });
        registerCondition("item_set", json -> {
            QuestJson.fields(json, "type", "items", "status");
            var items = QuestJson.list(json, "items", 1, 8, QuestItems.Requirement::read);
            var status = QuestItems.Status.valueOf(QuestJson.string(json, "status", 8));
            return context -> QuestItems.plan(context.player(), items).status() == status;
        });
        registerCondition("flag_equals", json -> {
            QuestJson.fields(json, "type", "key", "value");
            String key = QuestJson.key(json, "key");
            String value = QuestJson.string(json, "value", 128);
            return context -> value.equals(context.flags().get(key));
        });
        registerCondition("flag_not_equals", json -> {
            QuestJson.fields(json, "type", "key", "value");
            String key = QuestJson.key(json, "key");
            String value = QuestJson.string(json, "value", 128);
            return context -> !value.equals(context.flags().get(key));
        });
        registerAction("set_flag", json -> {
            QuestJson.fields(json, "type", "key", "value");
            String key = QuestJson.key(json, "key");
            String value = QuestJson.string(json, "value", 128);
            return flags -> flags.put(key, value);
        });
    }

    private QuestTypes() {}

    public static void registerObjective(String id, Function<JsonObject, Predicate<Event>> compiler) {
        register(OBJECTIVES, id, compiler);
    }

    public static void registerCondition(String id, Function<JsonObject, Predicate<Context>> compiler) {
        register(CONDITIONS, id, compiler);
    }

    public static void registerAction(String id, Function<JsonObject, Action> compiler) {
        register(ACTIONS, id, compiler);
    }

    private static <T> void register(Map<String, Function<JsonObject, T>> types, String id,
                                     Function<JsonObject, T> compiler) {
        if (types.putIfAbsent(id, java.util.Objects.requireNonNull(compiler)) != null)
            throw new IllegalArgumentException("Duplicate quest handler " + id);
    }

    static Predicate<Event> objective(JsonObject json) { return compile(OBJECTIVES, json); }
    static Predicate<Context> condition(JsonObject json) { return compile(CONDITIONS, json); }
    static Action action(JsonObject json) { return compile(ACTIONS, json); }

    private static <T> T compile(Map<String, Function<JsonObject, T>> types, JsonObject json) {
        String type = QuestJson.string(json, "type", 128);
        var compiler = types.get(type);
        if (compiler == null) throw new IllegalArgumentException("Unknown quest handler " + type);
        return compiler.apply(json);
    }
}
