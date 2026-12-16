package com.witchersbestiary.quest;

import net.minecraft.server.network.ServerPlayerEntity;
import java.util.Set;
import java.util.stream.Collectors;

/** Read-only projection. Does not transition quests or modify payouts. */
public final class SchoolQuestHistory {
    private SchoolQuestHistory(){}
    public static Set<String> successes(ServerPlayerEntity player){
        return QuestLedger.get(player.getServer()).history(player.getUuid()).entrySet().stream()
            .filter(e->e.getValue()!=null&&!e.getValue().failed())
            .map(java.util.Map.Entry::getKey).collect(Collectors.toSet());
    }
}
