package com.witchersbestiary.quest;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.AffineTransformation;
import org.joml.Vector3f;

/** A visible, owner-only pickup backed by the player's saved reward obligation. */
final class QuestRewardDrop extends DisplayEntity.ItemDisplayEntity {
    private final ServerPlayerEntity owner;
    private final String obligation;

    QuestRewardDrop(ServerPlayerEntity owner, String obligation, ItemStack stack, double dx, double dz) {
        super(EntityType.ITEM_DISPLAY, owner.getServerWorld());
        this.owner = owner;
        this.obligation = obligation;
        setItemStack(stack);
        setPosition(owner.getX() + dx, owner.getY() + 0.35, owner.getZ() + dz);
        setDisplayWidth(0.6F);
        setDisplayHeight(0.6F);
        setBillboardMode(DisplayEntity.BillboardMode.CENTER);
        setTransformation(new AffineTransformation(null, null, new Vector3f(0.45F), null));
    }

    @Override
    public void tick() {
        super.tick();
        if (owner.getServer().getPlayerManager().getPlayer(owner.getUuid()) != owner
                || owner.getWorld() != getWorld() || !owner.isAlive() || owner.isSpectator()
                || squaredDistanceTo(owner) > 1024) {
            discard();
        } else if (age >= 10 && getBoundingBox().expand(0.65).intersects(owner.getBoundingBox())) {
            collect(owner);
        }
    }

    void collect(ServerPlayerEntity player) {
        if (player != owner || isRemoved()) return;
        var remaining = QuestRewards.collect(player, obligation);
        if (remaining.isEmpty()) discard();
        else setItemStack(remaining);
    }

    @Override
    public boolean shouldSave() { return false; }

    @Override
    public boolean saveSelfNbt(NbtCompound nbt) { return false; }
}
