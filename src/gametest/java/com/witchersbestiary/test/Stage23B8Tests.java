package com.witchersbestiary.test;

import com.witchersbestiary.block.NekkerTrophyBlock;
import com.witchersbestiary.contracts.procedural.ContractTargetAccess;
import com.witchersbestiary.contracts.procedural.ProceduralCombat;
import com.witchersbestiary.contracts.procedural.ProceduralProfile;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.NekkerEntity;
import com.witchersbestiary.entity.monster.NekkerEntity.HeadVariant;
import com.witchersbestiary.merchant.ArcaneMerchant;
import com.witchersbestiary.merchant.ArcaneMerchants;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.signs.SignType;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.loot.context.LootContextTypes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.EnumSet;
import java.util.UUID;

public final class Stage23B8Tests {
    private static final String ARENA = "witchersbestiary:village_board_arena";

    @GameTest(templateName=ARENA, batchId="nekker-display")
    public void allSkullsRoundTripThroughItemFloorWallAndBreak(TestContext context) {
        var world=context.getWorld();
        var player=UnicornTests.player(context);
        var first=context.getAbsolutePos(new BlockPos(9,11,11));
        player.setYaw(0);
        for (var variant:HeadVariant.values()) {
            var item=new ItemStack(ModItems.NEKKER_HEAD);
            if (variant==HeadVariant.BARE) item.remove(DataComponentTypes.BLOCK_STATE);
            else NekkerTrophyBlock.withHead(item,variant);
            var loaded=ItemStack.fromNbt(world.getRegistryManager(),item.encode(world.getRegistryManager())).orElseThrow();
            context.assertTrue(NekkerTrophyBlock.skull(loaded)==variant.ordinal(), "Item NBT round trip includes legacy bare");
            var support=first.add(variant.ordinal()*2,0,0);
            placeBreak(context,player,loaded,support,Direction.UP,BlockFace.FLOOR,variant);
            placeBreak(context,player,loaded,support.add(0,0,4),Direction.EAST,BlockFace.WALL,variant);
        }
        player.discard();
        context.complete();
    }

    private static void placeBreak(TestContext context,ServerPlayerEntity player,ItemStack item,BlockPos support,
                                   Direction side,BlockFace face,HeadVariant variant) {
        var world=context.getWorld();
        var pos=support.offset(side);
        world.setBlockState(support,Blocks.STONE.getDefaultState());
        world.setBlockState(pos,Blocks.AIR.getDefaultState());
        player.refreshPositionAndAngles(support.getX()+.5,support.getY()+1,support.getZ()+2.5,0,0);
        var stack=item.copy();
        player.setStackInHand(Hand.MAIN_HAND,stack);
        var hit=new BlockHitResult(Vec3d.ofCenter(support).add(Vec3d.of(side.getVector()).multiply(.5)),side,support,false);
        context.assertTrue(((BlockItem)ModItems.NEKKER_HEAD).place(new ItemPlacementContext(player,Hand.MAIN_HAND,stack,hit)).isAccepted(),
                "Real BlockItem placement on "+face);
        var state=world.getBlockState(pos);
        context.assertTrue(state.isOf(ModBlocks.NEKKER_HEAD)&&state.get(NekkerTrophyBlock.SKULL)==variant.ordinal()
                &&state.get(WallMountedBlock.FACE)==face
                &&state.get(WallMountedBlock.FACING)==(face==BlockFace.FLOOR?Direction.NORTH:side)
                &&Block.getStateFromRawId(Block.getRawIdFromState(state)).equals(state),"Placed state retains orientation and variant");
        context.assertTrue(world.breakBlock(pos,true,player),"Breaks the placed trophy");
        var dropped=world.getEntitiesByClass(ItemEntity.class,new Box(pos).expand(.7),e->e.getStack().isOf(ModItems.NEKKER_HEAD));
        context.assertTrue(dropped.size()==1&&NekkerTrophyBlock.skull(dropped.getFirst().getStack())==variant.ordinal(),
                "Exactly one recovered trophy preserves "+variant);
        dropped.forEach(Entity::discard);
    }

    @GameTest(templateName=ARENA, batchId="nekker-rates")
    public void vanillaLootRatesCopyTheKilledVariant(TestContext context) {
        var world=context.getWorld();
        var player=UnicornTests.player(context);
        var nekker=ModEntities.NEKKER.create(world);
        var damage=world.getDamageSources().playerAttack(player);
        for (var variant:HeadVariant.values()) {
            head(nekker,variant);
            int ordinary=sample(context,nekker,damage,player,variant,1024);
            context.assertTrue(ordinary>=105&&ordinary<=210,"Normal credited drop near 15 percent: "+ordinary);
        }
        bind(nekker,false);
        int contract=sample(context,nekker,damage,player,HeadVariant.HEAVY,2048);
        context.assertTrue(contract>=425&&contract<=615,"Bound target near 25 percent: "+contract);
        bind(nekker,true);
        context.assertTrue(sample(context,nekker,damage,player,HeadVariant.HEAVY,32)==32,"Legendary contract guaranteed");
        context.assertTrue(sample(context,nekker,world.getDamageSources().onFire(),null,HeadVariant.HEAVY,32)==0,
                "Unattributed environment yields no trophy");
        nekker.discard();
        player.discard();
        context.complete();
    }

    @GameTest(templateName=ARENA, batchId="nekker-kill")
    public void signAndBleedingDeathsProduceOneVariantTrophy(TestContext context) {
        var world=context.getWorld();
        var player=UnicornTests.player(context);
        player.changeGameMode(GameMode.SURVIVAL);
        var origin=context.getAbsolutePos(new BlockPos(8,10,12));
        for (int z=0;z<=6;z++) {
            world.setBlockState(origin.add(0,-1,z),Blocks.STONE.getDefaultState());
            for (int y=0;y<4;y++) world.setBlockState(origin.add(0,y,z),Blocks.AIR.getDefaultState());
        }
        player.refreshPositionAndAngles(origin.getX()+.5,origin.getY(),origin.getZ()+.5,0,0);
        context.runAtTick(18,()->{
            var victim=legend(context,origin.south(2),HeadVariant.HORNED);
            SignManager.state(player).learn(SignType.AARD);
            SignManager.state(player).select(SignType.AARD);
            context.assertTrue(SignManager.cast(player,1),"Casts Aard using the existing sign path");
            oneDrop(context,victim,HeadVariant.HORNED);
            var bleeding=legend(context,origin.south(4),HeadVariant.LONG);
            bleeding.setHealth(10);
            bleeding.damage(world.getDamageSources().playerAttack(player),2);
            bleeding.setHealth(1);
            bleeding.timeUntilRegen=0;
            bleeding.addStatusEffect(new StatusEffectInstance(ModEffects.BLEEDING,80,0));
            ModEffects.BLEEDING.value().applyUpdateEffect(bleeding,0);
            com.witchersbestiary.contracts.Contracts.onDeath(bleeding,world.getDamageSources().generic());
            oneDrop(context,bleeding,HeadVariant.LONG);
            player.discard();
            context.complete();
        });
    }

    @GameTest(templateName=ARENA, batchId="merchant-outfits")
    public void wardrobePersistsIndependentlyOfTheOfferList(TestContext context) {
        var world=context.getWorld();
        var seen=EnumSet.noneOf(ArcaneMerchant.Outfit.class);
        for (int i=0;i<64;i++) {
            var merchant=ArcaneMerchants.TYPE.create(world);
            seen.add(merchant.outfit());
            merchant.discard();
        }
        context.assertTrue(seen.size()==3,"Server spawning selects all three outfits");
        var merchant=ArcaneMerchants.TYPE.create(world);
        var old=new NbtCompound();
        merchant.writeCustomDataToNbt(old);
        var stock=old.get("MerchantOffers").copy();
        for (var outfit:ArcaneMerchant.Outfit.values()) {
            var nbt=old.copy();
            nbt.putByte("MerchantOutfit",(byte)outfit.ordinal());
            merchant.readCustomDataFromNbt(nbt);
            var saved=new NbtCompound();
            merchant.writeCustomDataToNbt(saved);
            var reload=ArcaneMerchants.TYPE.create(world);
            reload.readCustomDataFromNbt(saved);
            context.assertTrue(reload.outfit()==outfit && stock.equals(saved.get("MerchantOffers")),
                    "Outfit persists independently of prices, stock and offer selection");
            reload.discard();
        }
        old.remove("MerchantOutfit");
        merchant.readCustomDataFromNbt(old);
        context.assertTrue(merchant.outfit()==ArcaneMerchant.Outfit.NORTHERN,"Legacy NPC uses northern outfit");
        merchant.discard();
        context.complete();
    }

    private static void head(NekkerEntity nekker, HeadVariant variant) {
        var nbt=new NbtCompound();
        nbt.putByte("NekkerSkull",(byte)variant.ordinal());
        nekker.readCustomDataFromNbt(nbt);
    }

    private static NekkerEntity legend(TestContext context,BlockPos pos,HeadVariant variant) {
        var nekker=ModEntities.NEKKER.create(context.getWorld());
        head(nekker,variant);
        bind(nekker,true);
        nekker.setAiDisabled(true);
        nekker.setHealth(.1f);
        nekker.refreshPositionAndAngles(pos.getX()+.5,pos.getY(),pos.getZ()+.5,180,0);
        context.getWorld().spawnEntity(nekker);
        return nekker;
    }

    private static void oneDrop(TestContext context,NekkerEntity victim,HeadVariant variant) {
        var drops=context.getWorld().getEntitiesByClass(ItemEntity.class,victim.getBoundingBox().expand(2),
                e->e.getStack().isOf(ModItems.NEKKER_HEAD));
        context.assertTrue(!victim.isAlive()&&drops.size()==1&&drops.getFirst().getStack().getCount()==1
                &&NekkerTrophyBlock.skull(drops.getFirst().getStack())==variant.ordinal(),"One real drop of "+variant);
        drops.forEach(Entity::discard);
        victim.discard();
    }

    private static void bind(NekkerEntity nekker,boolean legendary) {
        var profile=legendary?ProceduralProfile.legendary(17,"nekker"):ProceduralProfile.generate(17,"nekker");
        ((ContractTargetAccess)(Entity)nekker).witcher$bind(UUID.randomUUID(),new ProceduralCombat(profile));
    }

    private static int sample(TestContext context,NekkerEntity nekker,DamageSource damage,ServerPlayerEntity player,
                              HeadVariant variant,int calls) {
        var world=context.getWorld();
        var loot=world.getServer().getReloadableRegistries().getLootTable(nekker.getType().getLootTableId());
        var params=new LootContextParameterSet.Builder(world).add(LootContextParameters.THIS_ENTITY,nekker)
                .add(LootContextParameters.ORIGIN,nekker.getPos()).add(LootContextParameters.DAMAGE_SOURCE,damage)
                .addOptional(LootContextParameters.ATTACKING_ENTITY,damage.getAttacker())
                .addOptional(LootContextParameters.DIRECT_ATTACKING_ENTITY,damage.getSource())
                .addOptional(LootContextParameters.LAST_DAMAGE_PLAYER,player).build(LootContextTypes.ENTITY);
        int total=0;
        for (int i=1;i<=calls;i++) {
            var trophies=loot.generateLoot(params,0x9e3779b97f4a7c15L*i).stream().filter(s->s.isOf(ModItems.NEKKER_HEAD)).toList();
            context.assertTrue(trophies.size()<=1,"The entity loot pool rolls a single trophy");
            if (!trophies.isEmpty()) {
                var stack=trophies.getFirst();
                context.assertTrue(stack.getCount()==1&&NekkerTrophyBlock.skull(stack)==variant.ordinal(),"Loot copies dead Nekker's skull");
                total++;
            }
        }
        return total;
    }
}
