package com.witchersbestiary.block;

import com.mojang.serialization.MapCodec;
import com.witchersbestiary.entity.monster.NekkerEntity.HeadVariant;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.BlockStateComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;

public final class NekkerTrophyBlock extends TrophyHeadBlock {
    public static final MapCodec<NekkerTrophyBlock> CODEC = createCodec(NekkerTrophyBlock::new);
    public static final IntProperty SKULL = IntProperty.of("skull", 0, 4);

    public NekkerTrophyBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(SKULL, 0));
    }

    @Override protected MapCodec<? extends WallMountedBlock> getCodec() { return CODEC; }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(SKULL);
    }

    public static ItemStack withHead(ItemStack stack, HeadVariant head) {
        stack.set(DataComponentTypes.BLOCK_STATE, stack
                .getOrDefault(DataComponentTypes.BLOCK_STATE, BlockStateComponent.DEFAULT)
                .with(SKULL, head.ordinal()));
        return stack;
    }

    public static int skull(ItemStack stack) {
        var value = stack.getOrDefault(DataComponentTypes.BLOCK_STATE, BlockStateComponent.DEFAULT).getValue(SKULL);
        return value == null ? 0 : value;
    }
}
