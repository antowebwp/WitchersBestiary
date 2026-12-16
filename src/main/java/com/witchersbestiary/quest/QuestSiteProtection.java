package com.witchersbestiary.quest;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;

/** Read-only claim check for mods that manage protected regions. */
@FunctionalInterface
public interface QuestSiteProtection {
    Event<QuestSiteProtection> ALLOW = EventFactory.createArrayBacked(QuestSiteProtection.class, checks ->
            (world, bounds, operator) -> {
                for (var check : checks) if (!check.allows(world, bounds, operator)) return false;
                return true;
            });

    /** The source is null for automatic placement. */
    boolean allows(ServerWorld world, Box bounds, ServerCommandSource operator);
}
