package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;

record QuestGreeting(QuestText text, String emotion) {
    record Reaction(String flag, String value, QuestGreeting line) {}
    record Script(QuestGreeting first, QuestGreeting repeat, QuestGreeting active, QuestGreeting finished,
                  List<Reaction> reactions) {
        static final Script EMPTY = new Script(null, null, null, null, List.of());

        QuestGreeting select(boolean seen, QuestLedger.Run run, QuestLedger.Result result) {
            Map<String, String> flags = run != null ? run.flags : result != null ? result.flags() : Map.of();
            for (var reaction : reactions)
                if (reaction.value().equals(flags.get(reaction.flag()))) return reaction.line();
            if (run != null && active != null) return active;
            if (result != null && finished != null) return finished;
            return seen && repeat != null ? repeat : first;
        }
    }

    static Script parse(JsonObject profile) {
        if (!profile.has("greetings")) return Script.EMPTY;
        var data = QuestJson.object(profile.get("greetings"));
        QuestJson.fields(data, "first", "repeat", "active", "finished", "reactions");
        return new Script(line(data, "first"), line(data, "repeat"), line(data, "active"), line(data, "finished"),
                QuestJson.list(data, "reactions", 0, 16, row -> {
                    QuestJson.fields(row, "flag", "value", "line");
                    var line = line(row, "line");
                    if (line == null) throw new IllegalArgumentException("Expected reaction line");
                    return new Reaction(QuestJson.key(row, "flag"), QuestJson.string(row, "value", 128), line);
                }));
    }

    private static QuestGreeting line(JsonObject data, String field) {
        if (!data.has(field)) return null;
        var line = QuestJson.object(data.get(field));
        QuestJson.fields(line, "text", "emotion");
        return new QuestGreeting(QuestJson.text(line, "text", 500), emotion(line));
    }

    static String emotion(JsonObject row) {
        if (!row.has("emotion")) return null;
        String requested = QuestJson.key(row, "emotion");
        return StoryNpcEntity.GESTURES.contains(requested) ? requested : null;
    }
}
