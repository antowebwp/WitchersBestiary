package com.witchersbestiary.quest;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.witchersbestiary.economy.Currency;
import com.witchersbestiary.economy.WalletComponents;
import com.witchersbestiary.economy.WalletTransactions;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.RegistryOps;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;

public final class QuestRewards {
    static final int MAX_CROWNS = 128;
    private static final Identifier RECEIPT_ID = id("quest_receipts");
    private static final AttachmentType<Map<String, Long>> RECEIPTS = AttachmentRegistry.create(RECEIPT_ID,
            builder -> builder.persistent(Codec.unboundedMap(Codec.STRING, Codec.LONG)).copyOnDeath());
    // Raw stack snapshots let a missing mod's reward survive until its registry entries return.
    private static final Identifier OVERFLOW_ID = id("quest_reward_overflow");
    private static final AttachmentType<Map<String, String>> OVERFLOW = AttachmentRegistry.create(OVERFLOW_ID,
            builder -> builder.persistent(Codec.unboundedMap(Codec.STRING, Codec.STRING)).copyOnDeath());
    private static final Identifier REVISION_ID = id("quest_reward_revision");
    private static final AttachmentType<Long> REVISION = AttachmentRegistry.create(REVISION_ID,
            builder -> builder.persistent(Codec.LONG).copyOnDeath());
    private static final AttachmentType<Map<String, QuestRewardDrop>> DROPS = AttachmentRegistry.create(id("quest_reward_drops"));

    static void initialize() {}

    static boolean deliver(ServerPlayerEntity player, String id, long sequence, int crowns) {
        return deliver(player, id, sequence, crowns, List.of());
    }

    static boolean deliver(ServerPlayerEntity player, String id, long sequence, int crowns, List<QuestItemReward> items) {
        if (!player.isAlive() || player.isSpectator()) return false;
        var file = playerFile(player);
        var receipts = player.getAttached(RECEIPTS);
        try {
            if (attachments(file).getCompound(RECEIPT_ID.toString()).getLong(id) >= sequence) {
                showOverflow(player);
                return true;
            }
            // A legacy integrated host receipt can already be present in level.dat.
            if (receipts != null && receipts.getOrDefault(id, 0L) >= sequence) {
                persist(player, file);
                showOverflow(player);
                return true;
            }

            var inventory = player.getInventory();
            var planned = new ArrayList<>(inventory.main);
            ItemStack offhand = inventory.offHand.getFirst();
            var pending = new LinkedHashMap<>(overflow(player));

            int left = crowns;
            for (int slot = 0; slot < planned.size() && left > 0; slot++) {
                var stack = planned.get(slot);
                int deposit = walletSpace(stack, left);
                if (deposit == 0) continue;
                planned.set(slot, credit(stack, deposit));
                left -= deposit;
            }
            int deposit = walletSpace(offhand, left);
            if (deposit > 0) offhand = credit(offhand, deposit);
            left -= deposit;
            if (left > 0) grant(player, planned, pending, credit(new ItemStack(Currency.WALLET), left), 1);

            for (var item : items) grant(player, planned, pending, item.stack(player), item.count());

            var updated = receipts == null ? new HashMap<String, Long>() : new HashMap<>(receipts);
            updated.put(id, sequence);
            commit(player, file, planned, offhand, pending, Map.copyOf(updated));
            showOverflow(player);
            return true;
        } catch (IOException | RuntimeException e) {
            QuestServer.LOG.error("Cannot settle quest reward {} for {}", id, player.getUuid(), e);
        }
        return false;
    }

    static long nextRevision(ServerPlayerEntity player) {
        return Math.incrementExact(player.getAttachedOrElse(REVISION, 0L));
    }

    static boolean hasItemReceipt(ServerPlayerEntity player, String quest, long revision) throws IOException {
        return attachments(playerFile(player)).getCompound(RECEIPT_ID.toString()).getLong(itemReceipt(quest)) == revision;
    }

    static void exchange(ServerPlayerEntity player, String quest, long revision, int[] removals,
                         List<QuestItemReward> grants) throws IOException {
        if (revision != nextRevision(player)) throw new IllegalStateException("Inventory operation revision changed");
        var inventory = player.getInventory();
        var planned = new ArrayList<>(inventory.main);
        var offhand = inventory.offHand.getFirst();
        if (removals.length != 0) {
            for (int slot = 0; slot < planned.size(); slot++) {
                var stack = planned.get(slot);
                if (removals[slot] > 0) planned.set(slot, stack.copyWithCount(stack.getCount() - removals[slot]));
            }
            if (removals[planned.size()] > 0)
                offhand = offhand.copyWithCount(offhand.getCount() - removals[planned.size()]);
        }
        var pending = new LinkedHashMap<>(overflow(player));
        for (var item : grants) grant(player, planned, pending, item.stack(player), item.count());
        var receipts = new HashMap<>(player.getAttachedOrElse(RECEIPTS, Map.of()));
        receipts.put(itemReceipt(quest), revision);
        commit(player, playerFile(player), planned, offhand, pending, Map.copyOf(receipts));
    }

    private static String itemReceipt(String quest) { return "#items/" + quest; }

    static Text message(QuestLedger.Result result) {
        var items = result.items();
        if (items.isEmpty()) return QuestServer.message("reward", result.crowns());
        var names = items.stream().map(item -> Text.translatable("quest.witchersbestiary.reward_stack",
                item.count(), new ItemStack(net.minecraft.registry.Registries.ITEM.get(Identifier.of(item.id()))).getName())).toList();
        var list = net.minecraft.text.Texts.join(names, Text.literal(", "));
        return result.crowns() > 0 ? QuestServer.message("reward_mixed", result.crowns(), list)
                : QuestServer.message("reward_items", list);
    }

    static void showOverflow(ServerPlayerEntity player) {
        var pending = overflow(player);
        if (pending.isEmpty() || !player.isAlive() || player.isSpectator()) return;
        var drops = player.getAttachedOrCreate(DROPS, HashMap::new);
        drops.entrySet().removeIf(entry -> entry.getValue().isRemoved());
        double angle = 0;
        for (var entry : pending.entrySet()) {
            if (drops.containsKey(entry.getKey())) continue;
            var decoded = decode(player, entry.getValue());
            if (decoded.isEmpty()) continue;
            var drop = new QuestRewardDrop(player, entry.getKey(), decoded,
                    0.65 * Math.cos(angle), 0.65 * Math.sin(angle));
            angle += 2.4;
            if (player.getServerWorld().spawnEntity(drop)) drops.put(entry.getKey(), drop);
        }
    }

    static ItemStack collect(ServerPlayerEntity player, String key) {
        var pending = new LinkedHashMap<>(overflow(player));
        var serialized = pending.get(key);
        if (serialized == null) return ItemStack.EMPTY;
        var stack = decode(player, serialized);
        if (stack.isEmpty()) return stack;
        var planned = new ArrayList<>(player.getInventory().main);
        int remainder = reserve(planned, stack, stack.getCount());
        if (remainder == stack.getCount()) return stack;
        var remaining = stack.copyWithCount(remainder);
        if (remaining.isEmpty()) pending.remove(key);
        else pending.put(key, encode(player, remaining));
        try {
            commit(player, playerFile(player), planned, player.getInventory().offHand.getFirst(),
                    pending, player.getAttached(RECEIPTS));
            return remaining;
        } catch (IOException | RuntimeException e) {
            QuestServer.LOG.error("Cannot save quest reward pickup for {}", player.getUuid(), e);
            return stack;
        }
    }

    private static void commit(ServerPlayerEntity player, Path file, List<ItemStack> slots, ItemStack offhand,
                               Map<String, String> pending, Map<String, Long> receipts) throws IOException {
        var inventory = player.getInventory();
        var original = new ArrayList<>(inventory.main);
        var originalOffhand = inventory.offHand.getFirst();
        var originalPending = overflow(player);
        var originalReceipts = player.getAttached(RECEIPTS);
        var oldRevision = player.getAttached(REVISION);
        long revision = nextRevision(player);
        try {
            apply(player, slots, offhand, pending, receipts);
            player.setAttached(REVISION, revision);
            // Both the old and new snapshots are internally complete, including overflow.
            persist(player, file);
        } catch (IOException | RuntimeException e) {
            apply(player, original, originalOffhand, originalPending, originalReceipts);
            player.setAttached(REVISION, oldRevision);
            throw e;
        }
    }

    static Map<String, String> overflow(ServerPlayerEntity player) {
        return player.getAttachedOrElse(OVERFLOW, Map.of());
    }

    private static void apply(ServerPlayerEntity player, List<ItemStack> slots, ItemStack offhand,
                              Map<String, String> pending, Map<String, Long> receipts) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < slots.size(); slot++) {
            if (slots.get(slot) != inventory.getStack(slot)) inventory.setStack(slot, slots.get(slot));
        }
        inventory.offHand.set(0, offhand);
        player.setAttached(OVERFLOW, pending.isEmpty() ? null : Map.copyOf(pending));
        player.setAttached(RECEIPTS, receipts);
        inventory.markDirty();
    }

    private static void grant(ServerPlayerEntity player, List<ItemStack> slots, Map<String, String> pending, ItemStack stack, int count) {
        int left = reserve(slots, stack, count);
        while (left > 0) {
            int amount = Math.min(left, stack.getMaxCount());
            pending.put(UUID.randomUUID().toString(), encode(player, stack.copyWithCount(amount)));
            left -= amount;
        }
    }

    private static int reserve(List<ItemStack> slots, ItemStack reward, int count) {
        // Fill existing matching stacks before taking empty slots.
        for (int slot = 0; slot < slots.size() && count > 0; slot++) {
            var stack = slots.get(slot);
            if (stack.isEmpty() || !ItemStack.areItemsAndComponentsEqual(stack, reward)) continue;
            int move = Math.min(Math.max(0, stack.getMaxCount() - stack.getCount()), count);
            if (move == 0) continue;
            slots.set(slot, reward.copyWithCount(stack.getCount() + move));
            count -= move;
        }
        for (int slot = 0; slot < slots.size() && count > 0; slot++) {
            if (!slots.get(slot).isEmpty()) continue;
            int move = Math.min(reward.getMaxCount(), count);
            slots.set(slot, reward.copyWithCount(move));
            count -= move;
        }
        return count;
    }

    private static int walletSpace(ItemStack wallet, int crowns) {
        return wallet.isOf(Currency.WALLET) ? (int) Math.min(crowns, Long.MAX_VALUE - WalletTransactions.balance(wallet)) : 0;
    }

    private static ItemStack credit(ItemStack wallet, int crowns) {
        var updated = wallet.copy();
        updated.set(WalletComponents.BALANCE, WalletTransactions.balance(updated) + crowns);
        return updated;
    }

    private static String encode(ServerPlayerEntity player, ItemStack stack) {
        return ItemStack.CODEC.encodeStart(RegistryOps.of(JsonOps.INSTANCE, player.getRegistryManager()), stack)
                .getOrThrow().toString();
    }

    private static ItemStack decode(ServerPlayerEntity player, String stack) {
        return ItemStack.CODEC.parse(RegistryOps.of(JsonOps.INSTANCE, player.getRegistryManager()), JsonParser.parseString(stack))
                .result().orElse(ItemStack.EMPTY);
    }

    private static void persist(ServerPlayerEntity player, Path file) throws IOException {
        var snapshot = player.writeNbt(new NbtCompound());
        var saved = snapshot.getCompound("fabric:attachments");
        var receipts = player.getAttachedOrElse(RECEIPTS, Map.of());
        var savedReceipts = saved.getCompound(RECEIPT_ID.toString());
        var savedOverflow = saved.getCompound(OVERFLOW_ID.toString());
        if (saved.getLong(REVISION_ID.toString()) != player.getAttachedOrElse(REVISION, 0L)
                || receipts.entrySet().stream().anyMatch(entry -> savedReceipts.getLong(entry.getKey()) != entry.getValue())
                || overflow(player).entrySet().stream().anyMatch(entry -> !savedOverflow.getString(entry.getKey()).equals(entry.getValue())))
            throw new IOException("Incomplete quest reward player snapshot");
        QuestJournal.writeAtomic(file, snapshot);
    }

    /** The integrated host normally loads level.dat, which can lag behind a reward save. */
    public static boolean hasNewerPlayerSnapshot(ServerPlayerEntity player, NbtCompound host) {
        try {
            var disk = attachments(playerFile(player));
            var embedded = host.getCompound("fabric:attachments");
            long diskRevision = disk.getLong(REVISION_ID.toString());
            long hostRevision = embedded.getLong(REVISION_ID.toString());
            if (diskRevision != hostRevision) return diskRevision > hostRevision;
            if (diskRevision != 0) return false;
            var diskReceipts = disk.getCompound(RECEIPT_ID.toString());
            var hostReceipts = embedded.getCompound(RECEIPT_ID.toString());
            return diskReceipts.getKeys().stream().anyMatch(key -> diskReceipts.getLong(key) > hostReceipts.getLong(key));
        } catch (IOException e) {
            QuestServer.LOG.error("Cannot compare local quest reward snapshots for {}", player.getUuid(), e);
            return false;
        }
    }

    private static Path playerFile(ServerPlayerEntity player) {
        return player.getServer().getSavePath(WorldSavePath.PLAYERDATA).resolve(player.getUuid() + ".dat");
    }

    private static NbtCompound attachments(Path file) throws IOException {
        try {
            return NbtIo.readCompressed(file, NbtSizeTracker.of(32L * 1024 * 1024)).getCompound("fabric:attachments");
        } catch (NoSuchFileException e) {
            return new NbtCompound();
        }
    }

    private static Identifier id(String path) {
        return Identifier.of("witchersbestiary", path);
    }

    private QuestRewards() {}
}
