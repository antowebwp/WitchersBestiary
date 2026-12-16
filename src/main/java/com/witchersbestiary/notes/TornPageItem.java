package com.witchersbestiary.notes;

import com.witchersbestiary.registry.ModDataComponents;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

public final class TornPageItem extends Item {
    public TornPageItem(Settings settings) {
        super(settings.maxCount(1).component(ModDataComponents.NOTE_CONTENT, NoteContent.EMPTY));
    }

    public static NoteContent content(ItemStack stack) {
        return stack.getOrDefault(ModDataComponents.NOTE_CONTENT, NoteContent.EMPTY);
    }

    @Override public Text getName(ItemStack stack) {
        String title = content(stack).title();
        return title.isBlank() ? super.getName(stack) : Text.literal(title);
    }

    @Override public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        ItemStack stack = player.getStackInHand(hand);
        if (player instanceof ServerPlayerEntity server) {
            int slot = hand == Hand.MAIN_HAND ? player.getInventory().selectedSlot : PlayerInventory.OFF_HAND_SLOT;
            var opening = new NoteHandler.Open(java.util.UUID.randomUUID(), content(stack));
            server.openHandledScreen(new ExtendedScreenHandlerFactory<NoteHandler.Open>() {
                @Override public NoteHandler.Open getScreenOpeningData(ServerPlayerEntity viewer) { return opening; }
                @Override public Text getDisplayName() { return Text.translatable(getTranslationKey()); }
                @Override public ScreenHandler createMenu(int syncId, PlayerInventory inv, PlayerEntity viewer) {
                    return new NoteHandler(syncId, inv, opening, slot, stack);
                }
            });
        }
        return TypedActionResult.success(stack, world.isClient());
    }
}
