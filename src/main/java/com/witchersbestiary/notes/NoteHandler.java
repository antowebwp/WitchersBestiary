package com.witchersbestiary.notes;

import com.witchersbestiary.registry.ModDataComponents;
import com.witchersbestiary.registry.ModItems;
import java.util.UUID;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.util.Identifier;

public final class NoteHandler extends ScreenHandler {
    public record Open(UUID session, NoteContent content) {
        public static final PacketCodec<RegistryByteBuf, Open> CODEC = PacketCodec.of(
                (value, buf) -> {
                    buf.writeUuid(value.session());
                    NoteContent.PACKET_CODEC.encode(buf, value.content());
                }, buf -> new Open(buf.readUuid(), NoteContent.PACKET_CODEC.decode(buf)));
    }

    public static final ExtendedScreenHandlerType<NoteHandler, Open> TYPE = Registry.register(
            Registries.SCREEN_HANDLER, Identifier.of("witchersbestiary:torn_page"),
            new ExtendedScreenHandlerType<>(NoteHandler::new, Open.CODEC));

    private final PlayerInventory inventory;
    private final Open opening;
    private final int slot;
    private final ItemStack openedStack;
    private NoteContent expected;

    public NoteHandler(int syncId, PlayerInventory inventory, Open opening) {
        this(syncId, inventory, opening, -1, ItemStack.EMPTY);
    }

    public NoteHandler(int syncId, PlayerInventory inventory, Open opening, int slot, ItemStack openedStack) {
        super(TYPE, syncId);
        this.inventory = inventory;
        this.opening = opening;
        this.slot = slot;
        this.openedStack = openedStack;
        this.expected = opening.content();
    }

    public static void initialize() { }

    public Open opening() { return opening; }

    @Override public boolean canUse(PlayerEntity player) {
        return slot == -1 || (player == inventory.player && player.isAlive() && openedStack.isOf(ModItems.TORN_PAGE)
                && (slot == PlayerInventory.OFF_HAND_SLOT || inventory.selectedSlot == slot)
                && inventory.getStack(slot) == openedStack && expected.equals(TornPageItem.content(openedStack)));
    }

    @Override public ItemStack quickMove(PlayerEntity player, int slot) { return ItemStack.EMPTY; }

    public boolean save(PlayerEntity player, NotePackets.Save request) {
        if (slot == -1 || player.currentScreenHandler != this || request.syncId() != syncId
                || !opening.session().equals(request.session()) || !canUse(player) || expected.finished()
                || !NoteContent.valid(request.title(), request.pages())) return false;
        expected = new NoteContent(request.title().strip(), request.pages(), request.finish(), expected.storyId(), request.style());
        openedStack.set(ModDataComponents.NOTE_CONTENT, expected);
        inventory.markDirty();
        player.playerScreenHandler.sendContentUpdates();
        return true;
    }
}
