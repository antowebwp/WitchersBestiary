package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import java.util.*;

record QuestPrologue(String start, Map<String, Page> pages) {
    record Page(QuestText line, String emotion, List<Reply> replies) {}
    record Reply(QuestText label, DialoguePackets.Style style, String next, String id) {}

    static QuestPrologue parse(JsonObject root) {
        QuestJson.fields(root, "start", "pages");
        var pages = new HashMap<String, Page>();
        for (var row : QuestJson.list(root, "pages", 1, 32, value -> value)) {
            QuestJson.fields(row, "id", "line", "emotion", "replies");
            var id = QuestJson.key(row, "id");
            var identifiers = new HashSet<String>();
            var replies = QuestJson.list(row, "replies", 1, 8, reply -> {
                QuestJson.fields(reply, "label", "next", "id", "presentation");
                String option = reply.has("id") ? QuestJson.key(reply, "id") : null;
                if (option != null && !identifiers.add(option)) throw QuestJson.invalid("Duplicate prologue option " + option);
                return new Reply(QuestJson.text(reply, "label", 160), DialoguePackets.Style.parse(reply), QuestJson.key(reply, "next"), option);
            });
            if (terminal(id) || pages.putIfAbsent(id, new Page(QuestJson.text(row, "line", 500),
                    QuestGreeting.emotion(row), replies)) != null) throw QuestJson.invalid("Invalid prologue page " + id);
        }
        var start = QuestJson.key(root, "start");
        var visited = new HashSet<String>();
        var pending = new ArrayDeque<String>();
        pending.add(start);
        var exits = new HashSet<String>();
        while (!pending.isEmpty()) {
            var id = pending.remove();
            if (!visited.add(id)) continue;
            var page = pages.get(id);
            if (page == null) throw QuestJson.invalid("Unknown prologue page " + id);
            for (var reply : page.replies())
                if (!terminal(reply.next())) pending.add(reply.next());
                else exits.add(id);
        }
        if (visited.size() != pages.size()) throw QuestJson.invalid("Unreachable prologue page");
        do {
            int previous = exits.size();
            pages.forEach((id, page) -> {
                if (page.replies().stream().anyMatch(reply -> exits.contains(reply.next()))) exits.add(id);
            });
            if (exits.size() == previous) break;
        } while (true);
        if (exits.size() != pages.size() || pages.values().stream()
                .flatMap(page -> page.replies().stream()).noneMatch(reply -> reply.next().equals("accept")))
            throw QuestJson.invalid("Each prologue page needs an exit and the prologue must offer acceptance");
        return new QuestPrologue(start, Map.copyOf(pages));
    }

    private static boolean terminal(String id) { return id.equals("accept") || id.equals("decline"); }
}
