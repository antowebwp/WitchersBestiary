package com.witchersbestiary.quest;

import net.minecraft.text.Text;

/** Shared presentation for the HUD, dialogue recap and the quest journal. */
record QuestObjective(QuestText label, int done, int total, boolean countVisible) {
    static QuestObjective of(QuestDefinition.Node node, QuestLedger.Run run, QuestTypes.Context context) {
        int total = 0;
        int done = 0;
        int required = 0;
        QuestDefinition.Objective current = null;
        for (int i = 0; i < node.objectives().size(); i++) {
            var objective = node.objectives().get(i);
            if (objective.optional()) continue;
            required++;
            int progress = QuestEngine.progress(run, node, i);
            total += objective.count();
            done += Math.min(progress, objective.count());
            if (current == null && progress < objective.count() && QuestEngine.unlocked(run, node, objective.interaction()))
                current = objective;
        }
        if (!node.personalClues().isEmpty()) {
            int found = QuestEngine.cluesRead(run, node);
            if (found < node.personalClues().size()) {
                var label = new QuestText("quest.witchersbestiary.coop_hud_clues", "Share your personal clues");
                return new QuestObjective(label, found, node.personalClues().size(), true);
            }
        }
        if (node.minimumObjectives() != required) {
            total = node.minimumObjectives();
            done = Math.min(total, QuestEngine.completedObjectives(run, node));
            if (done == total && !node.autoAdvance()) {
                var next = node.choices().stream().filter(choice -> QuestEngine.meets(choice.conditions(), context)).findFirst();
                if (next.isPresent()) return new QuestObjective(next.get().label(), done, total, false);
            }
            return new QuestObjective(node.hud(), done, total, true);
        }
        return new QuestObjective(current != null ? current.label() : node.hud(), done, total, total > 0);
    }

    static Text journal(QuestDefinition.Node node, QuestLedger.Run run, QuestTypes.Context context) {
        var label = of(node, run, context).text().copy();
        if (!node.items().isEmpty()) {
            for (var row : QuestItems.plan(context.player(), node.items()).lines(node.items()))
                label.append("\n").append(row);
        }
        return label;
    }

    Text text() {
        var objective = label == null ? QuestServer.message("hud_continue") : label.text();
        return countVisible && total > 0 ? objective.copy().append(" ").append(QuestServer.message("hud_progress", done, total)) : objective;
    }
}
