package com.witchersbestiary.board;

import com.google.gson.*;
import com.witchersbestiary.contracts.*;
import com.witchersbestiary.contracts.hunt.VampireHunt;
import com.witchersbestiary.contracts.hunt.SwampLord;
import com.witchersbestiary.contracts.procedural.LegendaryHunts;
import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.*;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import java.util.*;

/** Vanilla screen-button packets bind every action to an open sync ID and live, nearby board. */
public final class BoardScreenHandler extends ScreenHandler {
    private final BlockPos root;
    private final UUID owner;
    private List<Identifier> offers=List.of();
    public JsonObject snapshot=new JsonObject();
    private int lastAction=-100;
    private final PlayerEntity viewer;
    private int lastSync=-100;
    private String village;
    private boolean legendary;
    private VillageOffers.Generation generation;
    private final Map<Integer,UUID> archived=new HashMap<>();
    private String rotationKey() { return legendary ? village + "/legends" : village; }
    private List<String> eligible(){return Contracts.DEFINITIONS.all().keySet().stream().filter(legendary ? LegendaryHunts::offered : ProceduralHunts::regular).map(Object::toString).sorted().toList();}
    private Set<String> preferred(ServerPlayerEntity player) {
        if (legendary) return Set.of();
        var biome = player.getServerWorld().getBiome(root);
        return com.witchersbestiary.contracts.procedural.ContractSpecies.ENTITIES.keySet().stream()
                .filter(species -> com.witchersbestiary.contracts.procedural.ContractSpecies.prefers(species, biome))
                .map(species -> com.witchersbestiary.contracts.procedural.ProceduralHunts.id(species).toString())
                .collect(java.util.stream.Collectors.toSet());
    }
    private VillageOffers.Generation current(ServerPlayerEntity p){return VillageOffers.get(p.getServer()).personal(rotationKey(),p.getUuid(),p.getServer().getOverworld().getTime(),eligible(),preferred(p));}
    private ContractInstance instance(ServerPlayerEntity p,int index){
        var state=ContractState.get(p.getServer());
        if(archived.containsKey(index))return state.find(archived.get(index));
        var offer=generation.offers().get(index);
        return state.ownedBy(owner).stream().filter(c->offer.id().equals(c.offer) || legendary && c.definition().id().toString().equals(offer.definition()) && (c.status()==ContractInstance.Status.ACCEPTED || c.status()==ContractInstance.Status.COMPLETED)).findFirst().orElse(null);
    }
    private void reloadOffers(ServerPlayerEntity p) {
        generation=current(p);
        archived.clear();
        var list=new ArrayList<>(generation.offers().stream().map(o->Identifier.of(o.definition())).toList());
        for(var c:ContractState.get(p.getServer()).ownedBy(owner)){
            if(LegendaryHunts.onLegendsTab(c.definition().id()) != legendary) continue;
            if(list.size()>=30)break;
            if((c.status()==ContractInstance.Status.ACCEPTED||c.status()==ContractInstance.Status.COMPLETED)&&generation.offers().stream().noneMatch(o->o.id().equals(c.offer) || legendary && o.definition().equals(c.definition().id().toString()))){archived.put(list.size(),c.id());list.add(c.definition().id());}
        }
        offers=List.copyOf(list);
    }

    public BoardScreenHandler(int sync,PlayerInventory inventory,BlockPos root){
        super(NoticeBoards.SCREEN,sync);this.root=root.toImmutable();this.owner=inventory.player.getUuid();this.viewer=inventory.player;
        if(inventory.player instanceof ServerPlayerEntity p){village=VillageOffers.identity(p.getServerWorld(),root);reloadOffers(p);ContractState.get(p.getServer()).compact(VillageOffers.get(p.getServer())::live);}
    }
    public BlockPos boardPos(){return root;}
    @Override public boolean canUse(PlayerEntity player){
        if(!owner.equals(player.getUuid())||player.squaredDistanceTo(root.toCenterPos().add(0,1,0))>64)return false;
        var state=player.getWorld().getBlockState(root);
        return state.isOf(NoticeBoards.BLOCK)&&NoticeBoardBlock.complete(player.getWorld(),root,state.get(NoticeBoardBlock.FACING));
    }
    @Override public ItemStack quickMove(PlayerEntity p,int slot){return ItemStack.EMPTY;}
    public static ContractInstance existing(ServerPlayerEntity player,Identifier definition){
        return ContractState.get(player.getServer()).ownedBy(player.getUuid()).stream().filter(c->c.definition().id().equals(definition)).filter(c->!com.witchersbestiary.contracts.hunt.SwampLord.named(c)||c.status()!=ContractInstance.Status.CANCELLED&&c.status()!=ContractInstance.Status.EXPIRED).filter(c->!com.witchersbestiary.contracts.procedural.ProceduralHunts.isDefinition(definition)||c.status()==ContractInstance.Status.ACCEPTED||c.status()==ContractInstance.Status.COMPLETED).findFirst().orElse(null);
    }
    public boolean cancel(ServerPlayerEntity player,UUID instanceId){
        if(player.currentScreenHandler!=this||!canUse(player))return false;
        var c=ContractState.get(player.getServer()).find(instanceId);
        if(c==null||!c.owner().equals(player.getUuid())||c.status()!=ContractInstance.Status.ACCEPTED)return false;
        boolean visible=false;for(int index=0;index<offers.size();index++){var shown=instance(player,index);if(shown!=null&&shown.id().equals(instanceId)){visible=true;break;}}
        if(!visible)return false;
        Contracts.cancel(player,instanceId);send(player,"cancelled");return true;
    }
    @Override public boolean onButtonClick(PlayerEntity player,int button){
        if(!(player instanceof ServerPlayerEntity server)||server.currentScreenHandler!=this||!canUse(server))return false;
        if(button==65){legendary=!legendary;reloadOffers(server);send(server,"");return true;}
        if(button==64){
            try{VillageOffers.get(server.getServer()).refresh(rotationKey(),owner,server.getServer().getOverworld().getTime(),eligible(),o->ContractState.get(server.getServer()).ownedBy(owner).stream().anyMatch(c->o.id().equals(c.offer)&&c.status()==ContractInstance.Status.REWARDED),preferred(server));reloadOffers(server);send(server,"updated");}
            catch(IllegalStateException e){send(server,"rejected");}
            return true;
        }
        if(button<32&&!current(server).id().equals(generation.id())){reloadOffers(server);send(server,"rejected");return false;}
        int index=button%32;if(button<0||button>=64||index>=offers.size())return false;
        int tick=server.getServer().getTicks();if(tick-lastAction<5)return false;lastAction=tick;
        var id=offers.get(index);String status="updated";
        try {
            if(Contracts.DEFINITIONS.find(id)==null)throw new IllegalStateException("unavailable");
            var existing=instance(server,index);
            if(button<32){
                if(existing!=null){
                    if(!SwampLord.pendingPlacement(existing) && !SwampLord.relocatable(existing))
                        throw new IllegalStateException("already");
                    SwampLord.survey(server,existing,root);
                    send(server,"placement_pending");
                    return true;
                }
                if(server.getServerWorld().getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL)
                    throw new IllegalStateException("peaceful");
                var offer=generation.offers().get(index);
                var accepted=Contracts.assignPrepared(server,id,offer.id().getMostSignificantBits(),root);
                boolean vampireRepeat = VampireHunt.ID.equals(id) && accepted.hunt == null;
                if (!vampireRepeat) accepted.setBonus(offer.bonus());
                accepted.village=village;
                accepted.offer=generation.offers().get(index).id();
                accepted.generation=generation.id();
                ContractState.get(server.getServer()).markDirty();
                if(com.witchersbestiary.contracts.hunt.SwampLord.pendingPlacement(accepted)){
                    status="placement_pending";
                    if(!VampireHunt.ID.equals(id)){
                        try {com.witchersbestiary.contracts.hunt.SwampLord.survey(server,accepted);}
                        catch(IllegalStateException busy){ /* Saved contract can retry from the board. */ }
                    }
                }
            }
            else {if(existing==null)throw new IllegalStateException("unavailable");Contracts.claim(server,existing.id());}
        }catch(IllegalArgumentException|IllegalStateException e){
            status=switch(String.valueOf(e.getMessage())){
                case "vampire_active", "vampire_phylactery", "inventory_full", "reward_unavailable",
                     "requirements", "contract_limit", "hunt_active", "survey_busy", "wrong_dimension",
                     "peaceful", "already", "unavailable" -> e.getMessage();
                default -> "rejected";
            };
            if(button>=32 && status.equals("inventory_full"))status="reward_inventory_full";
        }
        send(server,status);return true;
    }
    public JsonObject view(ServerPlayerEntity player,String message){
        var j=new JsonObject();j.addProperty("message",message);j.addProperty("preparing",com.witchersbestiary.contracts.hunt.HuntTerrain.pending(owner));j.addProperty("village",village);j.addProperty("refresh_days",Math.max(0,(generation.created()+VillageOffers.INTERVAL-player.getServer().getOverworld().getTime()+23999)/24000));var array=new JsonArray();
        for(int rowIndex=0;rowIndex<offers.size();rowIndex++){var id=offers.get(rowIndex);var live=Contracts.DEFINITIONS.find(id);if(live==null)continue;
            var current=instance(player,rowIndex);
            var offer=rowIndex<generation.offers().size()?generation.offers().get(rowIndex):null;
            var definition=current==null?live:current.definition();
            var profile=current==null && offer!=null && ProceduralHunts.isDefinition(id)
                    ?ProceduralHunts.profile(live,offer.id().getMostSignificantBits())
                    :current==null?null:current.procedural;
            if(current==null && profile!=null) definition=ProceduralHunts.snapshot(live,profile);
            boolean repeat=current==null && VampireHunt.ID.equals(id)
                    && VampireHunt.claimedOriginal(player,ContractState.get(player.getServer()))!=null;
            if(repeat) definition=VampireHunt.repeat(definition);
            if(current==null) definition=com.witchersbestiary.economy.CrownRewards.fresh(definition);
            var row=definition.toJson();
            if(VampireHunt.ID.equals(id))row.addProperty("name","hunt.witchersbestiary.legendary.higher_vampire");
            if(profile!=null){
                row.addProperty("rarity",profile.tier().name());
                if(current!=null && !LegendaryHunts.variant(id)){
                    row.addProperty("generated_name",profile.nameKey());
                    row.addProperty("generated_epithet",profile.epithetKey());
                }
            }else if(LegendaryHunts.onLegendsTab(id))row.addProperty("rarity","LEGENDARY");
            var encodedBonus=current!=null?current.bonus():offer==null||repeat?null:offer.bonus();
            if(encodedBonus!=null){
                var lookup=player.getRegistryManager();
                try {
                    var values=new com.google.gson.JsonArray();
                    for(var stack:com.witchersbestiary.contracts.ContractBonus.decodeAll(encodedBonus,lookup))
                        ItemStack.CODEC.encodeStart(lookup.getOps(com.mojang.serialization.JsonOps.INSTANCE),stack)
                                .result().ifPresent(values::add);
                    if(!values.isEmpty()){
                        row.add("bonus",values.get(0));
                        if(values.size()>1)row.add("bonuses",values);
                    }
                } catch(IllegalStateException invalidBonus) {
                    // An unavailable saved item blocks the claim through the existing reward error path.
                }
            }
            if(current!=null&&current.hunt!=null){row.addProperty("hunt_status",current.hunt.status.name().toLowerCase(java.util.Locale.ROOT));row.addProperty("hunt_dimension",current.hunt.dimension);var i=current.investigation;var destination=i!=null?(i.stage==com.witchersbestiary.contracts.tracking.ContractInvestigation.Stage.TRACKING&&i.next()!=null?i.next().position:i.lair):current.hunt.position;if(destination!=null)row.addProperty("hunt_area",(Math.floorDiv(destination.getX(),16)*16+8)+", "+(Math.floorDiv(destination.getZ(),16)*16+8));}
            if(current!=null&&current.investigation!=null){var investigation=current.investigation;row.addProperty("investigation_stage",investigation.stage.name().toLowerCase(java.util.Locale.ROOT));row.addProperty("clues",investigation.current);row.addProperty("clue_total",investigation.clues.size());if(investigation.current>0)row.addProperty("last_finding",com.witchersbestiary.contracts.tracking.Investigations.description(current,investigation.clues.get(investigation.current-1)));}
            if(current!=null&&SwampLord.pendingPlacement(current)&&current.hunt.status==com.witchersbestiary.contracts.hunt.SwampHunt.Status.WAITING)row.addProperty("survey_waiting",true);
            if(current!=null&&SwampLord.relocatable(current))row.addProperty("relocate_lair",true);
            if(current!=null&&(SwampLord.pendingPlacement(current)||SwampLord.relocatable(current)))
                row.addProperty("placement_pending",true);
            if(current!=null)row.addProperty("instance",current.id().toString());
            if(current!=null&&current.status()==ContractInstance.Status.ACCEPTED&&current.hunt!=null&&current.hunt.status==com.witchersbestiary.contracts.hunt.SwampHunt.Status.WAITING)row.addProperty("recovery_unavailable",true);
            row.addProperty("button",rowIndex);row.addProperty("state",current==null?"AVAILABLE":current.status().name());row.addProperty("progress",current==null?0:current.progress());array.add(row);
        }j.add("offers",array);return j;
    }
    public void send(ServerPlayerEntity player,String message){if(ServerPlayNetworking.canSend(player,BoardSnapshot.ID))ServerPlayNetworking.send(player,new BoardSnapshot(syncId,view(player,message).toString()));}
    @Override public void sendContentUpdates(){super.sendContentUpdates();if(viewer instanceof ServerPlayerEntity p&&canUse(p)&&p.getServer().getTicks()-lastSync>=20){lastSync=p.getServer().getTicks();if(!current(p).id().equals(generation.id()))reloadOffers(p);send(p,com.witchersbestiary.contracts.hunt.HuntTerrain.pending(owner)?"preparing":"");}}
}
