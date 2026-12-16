package com.witchersbestiary.quest;

import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

final class QuestItems {
    enum Status { NONE, PARTIAL, COMPLETE }

    record Requirement(Item item, TagKey<Item> tag, int count, QuestText label) {
        static Requirement read(JsonObject json) {
            QuestJson.fields(json, "item", "tag", "count", "label");
            if (json.has("item") == json.has("tag"))
                throw QuestJson.invalid("Item requirement needs exactly one item or tag");
            int count = QuestJson.number(json, "count", 1, 2304);
            var label = json.has("label") ? QuestJson.text(json, "label", 100) : null;
            if (json.has("tag")) return new Requirement(null,
                    TagKey.of(RegistryKeys.ITEM, Identifier.of(QuestJson.id(json, "tag"))), count, label);
            var id = Identifier.of(QuestJson.id(json, "item"));
            if (id.equals(Identifier.ofVanilla("air")) || !Registries.ITEM.containsId(id))
                throw QuestJson.invalid("Unknown or invalid item " + id);
            return new Requirement(Registries.ITEM.get(id), null, count, label);
        }

        boolean matches(ItemStack stack) {
            return (tag == null ? stack.isOf(item) : stack.isIn(tag))
                    && ItemStack.areItemsAndComponentsEqual(stack, stack.getItem().getDefaultStack());
        }

        Text name() {
            if (label != null) return label.text();
            if (tag == null) return item.getName();
            var id = tag.id();
            return Text.translatableWithFallback(id.toTranslationKey("tag.item"), "#" + id);
        }
    }

    record Plan(int[] counts, int[] removals, Status status) {
        List<Text> lines(List<Requirement> requirements) {
            var lines = new ArrayList<Text>();
            for (int i = 0; i < requirements.size(); i++) {
                var requirement = requirements.get(i);
                lines.add(QuestServer.message("objective", requirement.name(), counts[i], requirement.count()));
            }
            return lines;
        }
    }

    static Plan plan(ServerPlayerEntity player, List<Requirement> requirements) {
        if (requirements.isEmpty()) return new Plan(new int[0], new int[0], Status.COMPLETE);
        var stacks = new ArrayList<ItemStack>();
        if (player != null) {
            var inventory = player.getInventory();
            stacks.addAll(inventory.main);
            stacks.add(inventory.offHand.getFirst());
        }

        // A shared stack can satisfy an exact item and one or more tags. Residual edges
        // allow an earlier allocation to move to a different stack before declaring a shortage.
        int source = 0;
        int firstRequirement = 1;
        int firstStack = firstRequirement + requirements.size();
        int sink = firstStack + stacks.size();
        int[][] remaining = new int[sink + 1][sink + 1];
        int total = 0;
        for (int index = 0; index < requirements.size(); index++) {
            var requirement = requirements.get(index);
            int node = firstRequirement + index;
            total += requirement.count();
            remaining[source][node] = requirement.count();
            for (int slot = 0; slot < stacks.size(); slot++) {
                var stack = stacks.get(slot);
                if (!stack.isEmpty() && requirement.matches(stack))
                    remaining[node][firstStack + slot] = stack.getCount();
            }
        }
        for (int slot = 0; slot < stacks.size(); slot++)
            remaining[firstStack + slot][sink] = stacks.get(slot).getCount();

        int allocated = allocate(remaining, source, sink);
        var counts = new int[requirements.size()];
        for (int index = 0; index < counts.length; index++)
            counts[index] = remaining[firstRequirement + index][source];
        var removals = new int[stacks.size()];
        for (int slot = 0; slot < removals.length; slot++)
            removals[slot] = remaining[sink][firstStack + slot];
        return new Plan(counts, removals, allocated == total ? Status.COMPLETE
                : allocated == 0 ? Status.NONE : Status.PARTIAL);
    }

    private static int allocate(int[][] remaining, int source, int sink) {
        int allocated = 0;
        var previous = new int[remaining.length];
        var queue = new ArrayDeque<Integer>();
        while (true) {
            Arrays.fill(previous, -1);
            queue.clear();
            previous[source] = source;
            queue.add(source);
            while (!queue.isEmpty() && previous[sink] < 0) {
                int from = queue.removeFirst();
                for (int to = 0; to < remaining.length; to++) {
                    if (previous[to] >= 0 || remaining[from][to] == 0) continue;
                    previous[to] = from;
                    queue.addLast(to);
                }
            }
            if (previous[sink] < 0) return allocated;

            int amount = Integer.MAX_VALUE;
            for (int to = sink; to != source; to = previous[to])
                amount = Math.min(amount, remaining[previous[to]][to]);
            for (int to = sink; to != source; to = previous[to]) {
                int from = previous[to];
                remaining[from][to] -= amount;
                remaining[to][from] += amount;
            }
            allocated += amount;
        }
    }

    private QuestItems() {}
}
