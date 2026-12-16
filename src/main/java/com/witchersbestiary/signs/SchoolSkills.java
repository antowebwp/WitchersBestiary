package com.witchersbestiary.signs;

import com.witchersbestiary.combat.CategorizedMonster;
import com.witchersbestiary.quest.SchoolQuestHistory;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import java.util.*;

public final class SchoolSkills {
    private SchoolSkills(){}
    public static boolean has(ServerPlayerEntity p,String key){
        return SignProgression.INSTALLED && Bridge.has(p,key);
    }
    public static int ranks(ServerPlayerEntity player, String track){
        return SignProgression.INSTALLED ? Bridge.ranks(player, track) : 0;
    }
    public static void contract(ServerPlayerEntity p,String definition){
        if(SignProgression.INSTALLED)Bridge.award(p,"contract",definition);
    }
    static void initialize(){
        if(!SignProgression.INSTALLED)return;
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher,registry,environment)->
            dispatcher.register(net.minecraft.server.command.CommandManager.literal("wb")
                .then(net.minecraft.server.command.CommandManager.literal("schools")
                    .executes(ctx->Bridge.manage(ctx.getSource().getPlayerOrThrow(),false))
                    .then(net.minecraft.server.command.CommandManager.literal("reset")
                        .then(net.minecraft.server.command.CommandManager.literal("confirm")
                            .executes(ctx->Bridge.manage(ctx.getSource().getPlayerOrThrow(),true)))))));
        var completed=new WeakHashMap<ServerPlayerEntity,Set<String>>();
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->
            completed.put(handler.player,SchoolQuestHistory.successes(handler.player)));
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            var seen=completed.remove(handler.player);
            if(seen!=null)for(var id:SchoolQuestHistory.successes(handler.player))
                if(seen.add(id))Bridge.award(handler.player,"story",id);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(server.getTicks()%40!=0)return;
            for(var p:server.getPlayerManager().getPlayerList()){
                var seen=completed.get(p);
                if(seen!=null)for(var id:SchoolQuestHistory.successes(p))
                    if(seen.add(id))Bridge.award(p,"story",id);
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((target,source)->{
            if(target instanceof CategorizedMonster && source.getAttacker() instanceof ServerPlayerEntity p
                && source.isOf(net.minecraft.entity.damage.DamageTypes.PLAYER_ATTACK)
                && source.getSource()==p && p.isInRange(target,6) && !p.isCreative() && !p.isSpectator())
                Bridge.award(p,"hunt",Registries.ENTITY_TYPE.getId(target.getType()).toString());
        });
    }

    private static final class Bridge {
        static final Identifier ID=Identifier.of("witchersbestiary:witcher_schools");
        static int manage(ServerPlayerEntity p,boolean reset){
            var tree=net.puffish.skillsmod.api.SkillsAPI.getCategory(ID).filter(t->t.isUnlocked(p));
            if(tree.isEmpty())return 0;
            if(reset)tree.get().resetSkills(p);
            tree.get().openScreen(p);
            return 1;
        }
        static boolean has(ServerPlayerEntity p,String key){
            return net.puffish.skillsmod.api.SkillsAPI.getCategory(ID).filter(tree->tree.isUnlocked(p))
                .flatMap(tree->tree.getSkill(key))
                .map(skill->skill.getState(p)==net.puffish.skillsmod.api.Skill.State.UNLOCKED).orElse(false);
        }
        static int ranks(ServerPlayerEntity player, String track){
            var category = net.puffish.skillsmod.api.SkillsAPI.getCategory(ID).filter(tree -> tree.isUnlocked(player));
            if(category.isEmpty())return 0;
            int count=0;
            for(int rank=1;rank<=5;rank++){
                if(category.get().getSkill(track+"_"+rank).filter(skill ->
                    skill.getState(player)==net.puffish.skillsmod.api.Skill.State.UNLOCKED).isPresent())count++;
            }
            return count;
        }

        static void award(ServerPlayerEntity p,String kind,String key){
            net.puffish.skillsmod.api.SkillsAPI.getCategory(ID).filter(tree->tree.isUnlocked(p)).ifPresent(tree->{
                var id=Identifier.of("witchersbestiary",kind+"/"+UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                if(tree.getPoints(p,id)>0||tree.getPointsTotal(p)>=30)return;
                if(kind.equals("hunt") && tree.streamPointsSources(p)
                    .filter(source->source.getPath().startsWith("hunt/")).count()>=8)return;
                tree.setPoints(p,id,1);
            });
        }
    }
}
