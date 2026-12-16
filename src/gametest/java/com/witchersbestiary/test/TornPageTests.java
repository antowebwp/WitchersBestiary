package com.witchersbestiary.test;

import com.witchersbestiary.notes.NoteContent;
import com.witchersbestiary.notes.NoteHandler;
import com.witchersbestiary.notes.NotePackets;
import com.witchersbestiary.notes.NoteStyle;
import com.witchersbestiary.notes.TornPageItem;
import com.witchersbestiary.registry.ModDataComponents;
import com.witchersbestiary.registry.ModItems;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.screen.AnvilScreenHandler;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;

public final class TornPageTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void craftingTransferSealingAndRoundTrip(TestContext context) {
        var world = context.getWorld();
        var inputs = CraftingRecipeInput.create(2, 1, List.of(new ItemStack(Items.PAPER), new ItemStack(Items.INK_SAC)));
        var recipe = world.getRecipeManager().getFirstMatch(RecipeType.CRAFTING, inputs, world).orElseThrow();
        var note = recipe.value().craft(inputs, world.getRegistryManager());
        context.assertTrue(note.isOf(ModItems.TORN_PAGE) && note.getMaxCount() == 1
                && TornPageItem.content(note).equals(NoteContent.EMPTY), "Crafting makes an empty single draft");

        var first = UnicornTests.player(context);
        var second = UnicornTests.player(context);
        var firstEditor = open(first, note, 0);
        context.assertTrue(save(first, firstEditor, "Записка", List.of("Первая строка\nВторая строка", "Second page."), false, NoteStyle.TORN),
                "Draft accepts two pages in Russian and English");
        context.assertTrue(!save(second, firstEditor, "Чужой слот", List.of("Invalid"), true), "Foreign session cannot edit");
        first.getInventory().setStack(0, ItemStack.EMPTY);

        var secondEditor = open(second, note, 1);
        context.assertTrue(secondEditor.opening().content().style() == NoteStyle.TORN, "Draft appearance is shared with the recipient");
        var pages = List.of("Первая строка\nВторая строка", "Second page.", "Третья страница.");
        context.assertTrue(save(second, secondEditor, "Записка", pages, true, NoteStyle.SEALED), "Recipient can add a page and seal");
        context.assertTrue(!save(second, secondEditor, "Changed", List.of("Changed"), false, NoteStyle.ALCHEMIST), "Sealed note rejects update");
        context.assertTrue(!save(second, secondEditor, "Duplicate", pages, true), "Sealing cannot be repeated");
        second.getInventory().setStack(1, ItemStack.EMPTY);

        var nbt = note.encode(world.getRegistryManager());
        var reloaded = ItemStack.fromNbt(world.getRegistryManager(), nbt).orElseThrow();
        var reader = open(first, reloaded, 0);
        var data = reader.opening().content();
        context.assertTrue(data.finished() && data.style() == NoteStyle.SEALED && data.pages().equals(pages)
                && reloaded.getName().getString().equals("Записка"), "Sealing and Cyrillic survive item serialization and transfer back");
        context.assertTrue(!save(first, reader, "Reopened", List.of("Invalid"), false), "Original creator cannot reopen editing");
        context.assertTrue(!nbt.toString().contains("author") && !nbt.toString().contains("owner")
                && !nbt.toString().contains("written_book_content"), "No author, owner or vanilla book signature");
        var anvil = new AnvilScreenHandler(5, first.getInventory());
        anvil.getSlot(0).setStack(reloaded.copy());
        anvil.setNewItemName("Renamed");
        context.assertTrue(anvil.getSlot(2).getStack().isEmpty(), "No anvil rename output");
        first.discard();
        second.discard();
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void rejectsInvalidContentAndStaleSlot(TestContext context) {
        var player = UnicornTests.player(context);
        var note = new ItemStack(ModItems.TORN_PAGE);
        var story = Optional.of(Identifier.of("witchersbestiary:future_story"));
        note.set(ModDataComponents.NOTE_CONTENT, new NoteContent("", List.of(""), false, story));
        var editor = open(player, note, 0);
        context.assertTrue(!save(player, editor, "z".repeat(NoteContent.MAX_TITLE + 1), List.of(""), false), "Rejects long title");
        context.assertTrue(!save(player, editor, "", List.of("z".repeat(NoteContent.MAX_PAGE + 1)), false), "Rejects long page");
        context.assertTrue(!save(player, editor, "", java.util.Collections.nCopies(NoteContent.MAX_PAGES + 1, ""), false),
                "Rejects excess pages");
        context.assertTrue(!save(player, editor, "", List.of("§5style"), false), "Rejects format control");
        context.assertTrue(!editor.save(player, new NotePackets.Save(editor.syncId, UUID.randomUUID(), "", List.of(""), true, NoteStyle.TORN)),
                "Rejects the wrong session");

        player.getInventory().selectedSlot = 1;
        context.assertTrue(!save(player, editor, "", List.of("Moved"), false), "Rejects changed selected slot");
        player.getInventory().selectedSlot = 0;
        var replacement = note.copy();
        player.getInventory().setStack(0, replacement);
        context.assertTrue(!save(player, editor, "", List.of("Replaced"), false), "Rejects identical replacement stack");
        context.assertTrue(TornPageItem.content(replacement).pages().equals(List.of("")), "Replacement remained unchanged");

        var fresh = open(player, replacement, 0);
        context.assertTrue(save(player, fresh, "Story", List.of("Patched"), false)
                && TornPageItem.content(replacement).storyId().equals(story), "Editor preserves the hidden story ID");
        player.discard();
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void styleCodecsReadLegacyAndKeepEveryPreset(TestContext context) {
        var world = context.getWorld();
        var legacy = new net.minecraft.nbt.NbtCompound();
        legacy.putString("title", "Research");
        var pages = new net.minecraft.nbt.NbtList();
        pages.add(net.minecraft.nbt.NbtString.of("First page"));
        pages.add(net.minecraft.nbt.NbtString.of("Another page"));
        legacy.put("pages", pages);
        var ops = net.minecraft.nbt.NbtOps.INSTANCE;
        context.assertTrue(NoteContent.CODEC.parse(ops, legacy).getOrThrow().style() == NoteStyle.AGED, "Old items have classic parchment");
        legacy.putInt("style", 84);
        context.assertTrue(NoteContent.CODEC.parse(ops, legacy).getOrThrow().style() == NoteStyle.AGED, "Obsolete numeric IDs fall back");
        legacy.putString("style", "retired");
        context.assertTrue(NoteContent.CODEC.parse(ops, legacy).getOrThrow().style() == NoteStyle.AGED, "Malformed styles preserve text");
        var story = Optional.of(Identifier.of("witchersbestiary:research_example"));
        for (var style : NoteStyle.values()) {
            var source = new NoteContent("Research", List.of("First page", "Another page"), true, story, style);
            var item = new ItemStack(ModItems.TORN_PAGE);
            item.set(ModDataComponents.NOTE_CONTENT, source);
            var restored = ItemStack.fromNbt(world.getRegistryManager(), item.encode(world.getRegistryManager())).orElseThrow();
            context.assertTrue(TornPageItem.content(restored).equals(source), "Saved item preserves " + style);
            var packet = new net.minecraft.network.RegistryByteBuf(io.netty.buffer.Unpooled.buffer(), world.getRegistryManager());
            try {
                var opening = new NoteHandler.Open(UUID.randomUUID(), source);
                NoteHandler.Open.CODEC.encode(packet, opening);
                context.assertTrue(NoteHandler.Open.CODEC.decode(packet).equals(opening), "Viewer packet preserves " + style);
            } finally {
                packet.release();
            }
        }
        context.complete();
    }

    private static NoteHandler open(PlayerEntity player, ItemStack stack, int slot) {
        var inventory = player.getInventory();
        inventory.selectedSlot = slot;
        inventory.setStack(slot, stack);
        var handler = new NoteHandler(12, inventory, new NoteHandler.Open(UUID.randomUUID(), TornPageItem.content(stack)), slot, stack);
        player.currentScreenHandler = handler;
        return handler;
    }

    private static boolean save(PlayerEntity player, NoteHandler handler, String title, List<String> pages, boolean finish) {
        return save(player, handler, title, pages, finish, handler.opening().content().style());
    }

    private static boolean save(PlayerEntity player, NoteHandler handler, String title, List<String> pages, boolean finish,
                                NoteStyle style) {
        return handler.save(player, new NotePackets.Save(handler.syncId, handler.opening().session(), title, pages, finish, style));
    }
}
