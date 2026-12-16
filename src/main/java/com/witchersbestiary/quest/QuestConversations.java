package com.witchersbestiary.quest;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

/** Entity-local conversation leases are deliberately absent from saved entity data. */
public final class QuestConversations {
    private static final long MAX_TICKS = 20 * 90;
    private static final long COOLDOWN_TICKS = 40;
    private static final AttachmentType<Hold> HOLD = AttachmentRegistry.create(
            Identifier.of("witchersbestiary", "conversation_hold"));

    private record Hold(long deadline, Set<UUID> players) {}

    static boolean begin(Entity entity, ServerPlayerEntity player) {
        if (!safe(entity, player)) return false;
        long now = entity.getWorld().getTime();
        var hold = entity.getAttached(HOLD);
        if (hold == null || now >= hold.deadline() + COOLDOWN_TICKS) {
            hold = new Hold(now + MAX_TICKS, new LinkedHashSet<>());
            entity.setAttached(HOLD, hold);
        } else if (now >= hold.deadline()) {
            return false;
        }
        hold.players().add(player.getUuid());
        if (entity instanceof StoryNpcEntity story) story.beginConversation(player.getUuid());
        if (entity instanceof VillagerEntity villager) holdVillager(villager);
        return true;
    }

    static void end(Entity entity, UUID player) {
        var hold = entity.getAttached(HOLD);
        if (hold != null) hold.players().remove(player);
        if (entity instanceof StoryNpcEntity story) story.endConversation(player);
    }

    static boolean active(Entity entity, ServerPlayerEntity player) {
        var hold = entity.getAttached(HOLD);
        return hold != null && entity.getWorld().getTime() < hold.deadline()
                && hold.players().contains(player.getUuid()) && safe(entity, player);
    }

    public static boolean holdVillager(VillagerEntity villager) {
        var hold = villager.getAttached(HOLD);
        if (hold == null || hold.players().isEmpty() || villager.getWorld().getTime() >= hold.deadline()
                || !(villager.getWorld() instanceof ServerWorld world)) return false;
        for (var id : hold.players()) {
            if (!(world.getEntity(id) instanceof ServerPlayerEntity player) || !QuestDialogue.near(player, villager)
                    || !safe(villager, player)) continue;
            villager.getNavigation().stop();
            villager.getLookControl().lookAt(player, 30, 25);
            return true;
        }
        return false;
    }

    private static boolean safe(Entity entity, ServerPlayerEntity player) {
        if (player.hurtTime > 0 || player.isOnFire() || entity.isOnFire() || entity.isInLava()
                || player.isTouchingWater() || entity.isTouchingWater()
                || entity instanceof LivingEntity living && (living.hurtTime > 0 || living.isSleeping()))
            return false;
        return entity.getWorld().getEntitiesByClass(HostileEntity.class, entity.getBoundingBox().expand(5),
                hostile -> hostile.isAlive() && (hostile.getTarget() == player
                        || hostile.getTarget() == entity || hostile.squaredDistanceTo(entity) < 16)).isEmpty();
    }

    private QuestConversations() {}
}
