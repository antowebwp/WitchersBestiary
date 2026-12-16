package com.witchersbestiary.contracts.tracking;
import com.google.gson.*;
import com.witchersbestiary.contracts.*;
import com.witchersbestiary.contracts.hunt.*;
import com.witchersbestiary.contracts.procedural.ProceduralHunts;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.entity.LivingEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.*;
import net.minecraft.world.Heightmap;
import java.util.*;

/** Owner-scoped logical routes and sparse snapshots; no clue entities, world scans or chunk tickets. */
public final class Investigations {
 public static InvestigationSettings settings=InvestigationSettings.DEFAULT;
 private static final class Session {boolean enabled;Boolean pendingToggle;String dimension="",sent="";UUID active;int nextLookup,lastAction=-100,lastToggle=-100,nextSpawn;}
 private static final Map<UUID,Session> SESSIONS=new HashMap<>();
 public static void accepted(ServerPlayerEntity p,ContractInstance c){if(c.investigation==null)c.investigation=new ContractInvestigation(c.id(),c.owner(),c.hunt.dimension);SESSIONS.computeIfAbsent(p.getUuid(),id->new Session()).active=c.id();var store=ContractState.get(p.getServer());if(store.find(c.id())==c)store.track(p.getUuid(),c.id());sync(p);}
 public static int count(ContractInstance c){return c.procedural==null?settings.legendary():switch(c.procedural.tier()){case COMMON->settings.common();case RARE->settings.rare();case EPIC->settings.epic();case LEGENDARY->settings.legendary();};}
 public static boolean safeClue(ServerWorld w,BlockPos at){
  for(int dx=-1;dx<=1;dx+=2)for(int dz=-1;dz<=1;dz+=2)if(w.getChunkManager().getWorldChunk((at.getX()+dx)>>4,(at.getZ()+dz)>>4)==null)return false;
  if(w.isOutOfHeightLimit(at.up())||!w.getWorldBorder().contains(at)||!w.getFluidState(at).isEmpty())return false;
  var floor=w.getBlockState(at.down());return (naturalFloor(floor)||floor.isOf(net.minecraft.block.Blocks.SNOW)&&naturalFloor(w.getBlockState(at.down(2)))&&w.getBlockState(at.down(2)).isSideSolidFullSquare(w,at.down(2),net.minecraft.util.math.Direction.UP))&&w.isSpaceEmpty(new Box(at).contract(.2,0,.2).stretch(0,.35,0));
 }
 private static boolean naturalFloor(net.minecraft.block.BlockState s){return s.isIn(BlockTags.DIRT)||s.isIn(BlockTags.SAND)||s.isIn(BlockTags.BASE_STONE_OVERWORLD)||s.isOf(net.minecraft.block.Blocks.GRAVEL)||s.isOf(net.minecraft.block.Blocks.SNOW_BLOCK)||s.isOf(net.minecraft.block.Blocks.ICE)||s.isOf(net.minecraft.block.Blocks.PACKED_ICE)||s.isOf(net.minecraft.block.Blocks.BLUE_ICE);}
 private static double footing(ServerWorld w,BlockPos at){var shape=w.getBlockState(at.down()).getCollisionShape(w,at.down());return at.getY()-1+(shape.isEmpty()?0:shape.getMax(net.minecraft.util.math.Direction.Axis.Y));}
 private static double horizontal(BlockPos a,BlockPos b){double x=a.getX()-b.getX(),z=a.getZ()-b.getZ();return x*x+z*z;}
 public static boolean prepare(ServerPlayerEntity p,ContractInstance c,BlockPos lair){return prepare(p,c,lair,new RouteBudget());}
 public static boolean prepare(ServerPlayerEntity p,ContractInstance c,BlockPos lair,RouteBudget budget){
  if(c.status()!=ContractInstance.Status.ACCEPTED||c.hunt==null||c.hunt.target!=null||!c.hunt.dimension.equals(p.getServerWorld().getRegistryKey().getValue().toString()))return false;
  if(c.investigation!=null&&c.investigation.stage!=ContractInvestigation.Stage.SEARCHING)return true;
  var w=p.getServerWorld();var positions=routePositions(w,c,lair,budget);if(positions.size()!=2)return false;
  var investigation=new ContractInvestigation(c.id(),c.owner(),c.hunt.dimension);investigation.routeVersion=3;investigation.lair=lair.toImmutable();var clues=new ArrayList<ContractClue>(positions.size());var ids=new UUID[positions.size()];for(int i=0;i<ids.length;i++)ids[i]=UUID.randomUUID();String kind=c.definition().target().getPath();
  for(int i=0;i<ids.length;i++){ContractClue.Type type=switch(kind){case "higher_vampire"->i==0?ContractClue.Type.BLOOD_TRACE:ContractClue.Type.MIST_RESIDUE;case "drowner","water_hag"->i==ids.length-1?ContractClue.Type.REMAINS:ContractClue.Type.FOOTPRINTS;case "ghoul","grave_hag","katakan","bonecrusher"->i==ids.length-1?ContractClue.Type.REMAINS:i%2==0?ContractClue.Type.CLAW_MARKS:ContractClue.Type.BLOOD_TRACE;case "leshen","fiend","werewolf"->i%2==0?ContractClue.Type.FOOTPRINTS:ContractClue.Type.CLAW_MARKS;case "endrega_warrior","griffin","nekker"->i%2==0?ContractClue.Type.REMAINS:ContractClue.Type.CLAW_MARKS;default->i%2==0?ContractClue.Type.MIST_RESIDUE:ContractClue.Type.FOOTPRINTS;};clues.add(new ContractClue(ids[i],c.id(),c.owner(),type,positions.get(i),c.hunt.dimension,i,i+1<ids.length?ids[i+1]:null));}
  investigation.clues=List.copyOf(clues);investigation.stage=ContractInvestigation.Stage.TRACKING;c.investigation=investigation;c.hunt.position=clues.getFirst().position;c.hunt.status=SwampHunt.Status.TRACKING;ContractState.get(w.getServer()).markDirty();return true;
 }
 /** New v3 routes keep two logical clues 40..60 blocks apart; existing saved routes are untouched. */
 private static BlockPos clueSurface(ServerWorld w,int x,int z){var chunk=w.getChunkManager().getWorldChunk(x>>4,z>>4);if(chunk==null)return null;var at=new BlockPos(x,chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1,z);return safeClue(w,at)?at:null;}
 /** Shared across one acceptance: bounded detours never multiply by candidate count. */
 public static final class RouteBudget {private int remaining=768;private final Map<Long,BlockPos> points=new HashMap<>();}
 private static boolean headroom(ServerWorld w,BlockPos at){double y=footing(w,at);return w.isSpaceEmpty(new Box(at.getX()+.2,y,at.getZ()+.2,at.getX()+.8,y+1.8,at.getZ()+.8));}
 private static long pointKey(int x,int z){return ((long)x<<32)^(z&0xffffffffL);}
 private static BlockPos walkPoint(ServerWorld w,int x,int z,RouteBudget budget){long key=pointKey(x,z);if(budget.points.containsKey(key))return budget.points.get(key);if(budget.remaining<=0)return null;budget.remaining--;var at=clueSurface(w,x,z);if(at!=null&&!headroom(w,at))at=null;budget.points.put(key,at);return at;}
 private record Walk(BlockPos position,double cost,double score){}
 private static boolean detour(ServerWorld w,BlockPos first,BlockPos second,RouteBudget budget){
  var start=walkPoint(w,first.getX(),first.getZ(),budget);var end=walkPoint(w,second.getX(),second.getZ(),budget);if(start==null||end==null)return false;
  var open=new PriorityQueue<Walk>(Comparator.comparingDouble(Walk::score));var distance=new HashMap<Long,Double>();open.add(new Walk(start,0,Math.sqrt(horizontal(start,end))));distance.put(pointKey(start.getX(),start.getZ()),0.0);int visited=0;
  while(!open.isEmpty()&&budget.remaining>0&&visited++<512){var node=open.poll();var at=node.position();if(node.cost()>distance.getOrDefault(pointKey(at.getX(),at.getZ()),Double.POSITIVE_INFINITY))continue;if(at.getX()==end.getX()&&at.getZ()==end.getZ())return true;
   for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){if(dx==0&&dz==0)continue;int x=at.getX()+dx,z=at.getZ()+dz;if(x<Math.min(start.getX(),end.getX())-12||x>Math.max(start.getX(),end.getX())+12||z<Math.min(start.getZ(),end.getZ())-12||z>Math.max(start.getZ(),end.getZ())+12)continue;var next=walkPoint(w,x,z,budget);if(next==null||Math.abs(footing(w,next)-footing(w,at))>1.25)continue;if(dx!=0&&dz!=0){var sideA=walkPoint(w,x,at.getZ(),budget);var sideB=walkPoint(w,at.getX(),z,budget);if(sideA==null||sideB==null||Math.abs(footing(w,sideA)-footing(w,at))>1.25||Math.abs(footing(w,sideB)-footing(w,at))>1.25)continue;}double cost=node.cost()+(dx==0||dz==0?1:1.4143)+Math.abs(footing(w,next)-footing(w,at))*.2;long key=pointKey(x,z);if(cost<distance.getOrDefault(key,Double.POSITIVE_INFINITY)){distance.put(key,cost);open.add(new Walk(next,cost,cost+Math.sqrt(horizontal(next,end))));}}
  }return false;
 }
 private static boolean traversable(ServerWorld w,BlockPos first,BlockPos second,boolean strict,RouteBudget budget){if(!strict&&Math.abs(first.getY()-second.getY())>12)return false;if(strict&&(!headroom(w,first)||!headroom(w,second)))return false;var previous=first;boolean direct=true;int samples=strict?Math.max(1,(int)Math.ceil(Math.sqrt(horizontal(first,second)))):8;for(int step=1;step<=samples;step++){int x=(int)Math.round(MathHelper.lerp(step/(double)samples,first.getX(),second.getX())),z=(int)Math.round(MathHelper.lerp(step/(double)samples,first.getZ(),second.getZ()));var at=clueSurface(w,x,z);if(at==null||strict&&!headroom(w,at)||(strict?Math.abs(footing(w,at)-footing(w,previous))>1.25:Math.abs(at.getY()-previous.getY())>4)){direct=false;break;}previous=at;}return direct||strict&&detour(w,first,second,budget);}
 public static boolean nearWater(ServerWorld world, BlockPos at) {
  for (int dx = -6; dx <= 6; dx += 2) for (int dz = -6; dz <= 6; dz += 2) {
   var sample = at.add(dx, 0, dz);
   if (world.getChunkManager().getWorldChunk(sample.getX() >> 4, sample.getZ() >> 4) == null) continue;
   for (int dy = -3; dy <= 1; dy++)
    if (world.getFluidState(sample.up(dy)).isIn(net.minecraft.registry.tag.FluidTags.WATER)) return true;
  }
  return false;
 }
 private static List<BlockPos> routePositions(ServerWorld w,ContractInstance c,BlockPos lair,RouteBudget budget){
  double preferred=Math.atan2(c.hunt.origin.getZ()-lair.getZ(),c.hunt.origin.getX()-lair.getX());int attempts=0;
  for(int near:new int[]{18,6})for(int turn:new int[]{0,1,-1,2,-2,3,-3,4}){
   double angle=preferred+turn*Math.PI/4;var second=clueSurface(w,lair.getX()+(int)Math.round(Math.cos(angle)*near),lair.getZ()+(int)Math.round(Math.sin(angle)*near));
   if(second==null||c.procedural!=null
      && com.witchersbestiary.contracts.procedural.ContractSpecies.aquatic(c.procedural.species())
      && !nearWater(w,second)||!traversable(w,lair,second,c.procedural!=null,budget))continue;
   for(int distance:new int[]{50,42,58})for(int branch:new int[]{0,1,-1,2,-2,3,-3,4}){
    if(++attempts>256)return List.of();double bearing=preferred+branch*Math.PI/4;
    var first=clueSurface(w,second.getX()+(int)Math.round(Math.cos(bearing)*distance),second.getZ()+(int)Math.round(Math.sin(bearing)*distance));if(first==null)continue;if(c.procedural!=null&&(horizontal(first,c.hunt.origin)>512*512||horizontal(second,c.hunt.origin)>512*512||horizontal(lair,c.hunt.origin)>512*512))continue;
    double gap=first.toCenterPos().subtract(second.toCenterPos()).horizontalLength();if(gap>=40&&gap<=60&&traversable(w,first,second,c.procedural!=null,budget))return List.of(first,second);
   }
  }return List.of();
 }
 public static void targetSpawned(ContractInstance c,BlockPos position){if(c.investigation!=null){c.investigation.lair=position.toImmutable();c.investigation.stage=ContractInvestigation.Stage.HUNTING;}}
 public static void afterDeath(LivingEntity e){if(!(e.getWorld() instanceof ServerWorld w))return;var id=ProceduralHunts.binding(e);if(id==null)return;var store=ContractState.get(w.getServer());var c=store.find(id);if(c!=null&&c.status()==ContractInstance.Status.COMPLETED&&c.investigation!=null&&c.investigation.stage!=ContractInvestigation.Stage.COMPLETED){c.investigation.stage=ContractInvestigation.Stage.COMPLETED;store.markDirty();}}
 public static boolean inspect(ServerPlayerEntity p,UUID clue){if(p.getHealth()<=0||p.isSpectator())return false;var store=ContractState.get(p.getServer());for(var c:store.ownedBy(p.getUuid())){
  var i=c.investigation;if(c.status()!=ContractInstance.Status.ACCEPTED||i==null||i.stage!=ContractInvestigation.Stage.TRACKING||!i.owner.equals(p.getUuid())||!i.dimension.equals(p.getServerWorld().getRegistryKey().getValue().toString()))continue;
  var next=i.next();if(next==null||next.studied||!next.id.equals(clue)||p.squaredDistanceTo(next.position.toCenterPos())>4.5*4.5||p.getServerWorld().getChunkManager().getWorldChunk(next.position.getX()>>4,next.position.getZ()>>4)==null)continue;
  next.studied=true;i.current++;if(i.current==i.clues.size()){
   i.stage=ContractInvestigation.Stage.LAIR_FOUND;
   if(c.procedural!=null)p.sendMessage(Text.translatable(dialogue(c,"lair",2)),false);
  }store.markDirty();sync(p);if(i.stage==ContractInvestigation.Stage.LAIR_FOUND&&i.routeVersion<2)trySpawn(p,c);return true;
 }return false;}
 public static boolean trySpawn(ServerPlayerEntity p,ContractInstance c){var i=c.investigation;
  if(com.witchersbestiary.contracts.hunt.VampireHunt.ID.equals(c.definition().id()))
   return i!=null&&i.stage==ContractInvestigation.Stage.LAIR_FOUND&&com.witchersbestiary.contracts.hunt.VampireHunt.awaken(p,c);if(i==null||i.stage!=ContractInvestigation.Stage.LAIR_FOUND||c.hunt.target!=null||!c.owner().equals(p.getUuid())||!i.dimension.equals(p.getServerWorld().getRegistryKey().getValue().toString())||p.squaredDistanceTo(i.lair.toCenterPos())>(i.routeVersion>=2?3*3:32*32))return false;
  if(SwampLord.spawn(p,c,i.lair))return true;
  // Only a bounded loaded neighbourhood, and only after an explicit discovery/retry.
  for(int radius=3;radius<=24;radius+=3)for(int direction=0;direction<8;direction++){double angle=direction*Math.PI/4;int x=i.lair.getX()+(int)Math.round(Math.cos(angle)*radius),z=i.lair.getZ()+(int)Math.round(Math.sin(angle)*radius);var chunk=p.getServerWorld().getChunkManager().getWorldChunk(x>>4,z>>4);if(chunk==null)continue;var at=new BlockPos(x,chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,x&15,z&15)+1,z);if((c.procedural==null||horizontal(at,c.hunt.origin)<=512*512)&&Math.abs(at.getY()-i.lair.getY())<=3&&SwampLord.spawn(p,c,at))return true;}
  c.hunt.status=SwampHunt.Status.WAITING;ContractState.get(p.getServer()).markDirty();
  return false;
 }
 private static ContractInstance active(ServerPlayerEntity p,Session s){var store=ContractState.get(p.getServer());var tracked=store.tracked(p.getUuid());if(tracked!=null)s.active=tracked;var cached=s.active==null?null:store.find(s.active);if(cached!=null&&cached.owner().equals(p.getUuid())&&cached.investigation!=null&&(cached.status()==ContractInstance.Status.ACCEPTED||cached.status()==ContractInstance.Status.COMPLETED))return cached;if(p.getServer().getTicks()<s.nextLookup)return null;s.nextLookup=p.getServer().getTicks()+100;for(var c:store.ownedBy(p.getUuid()))if(c.status()==ContractInstance.Status.ACCEPTED&&c.investigation!=null){s.active=c.id();return c;}s.active=null;return null;}
 public static void sync(ServerPlayerEntity p){send(p,SESSIONS.computeIfAbsent(p.getUuid(),id->new Session()));}
 public static ContractInstance activeContract(ServerPlayerEntity p){var s=SESSIONS.computeIfAbsent(p.getUuid(),id->new Session());s.nextLookup=0;return active(p,s);}
 public static void refresh(ServerPlayerEntity p){var s=SESSIONS.computeIfAbsent(p.getUuid(),id->new Session());s.active=null;s.nextLookup=0;s.sent="";send(p,s);}
 public static void disconnected(UUID owner){SESSIONS.remove(owner);}
 public static boolean enabled(UUID owner){var s=SESSIONS.get(owner);return s!=null&&s.enabled;}
 public static void toggle(ServerPlayerEntity p,boolean enabled){var s=SESSIONS.computeIfAbsent(p.getUuid(),id->new Session());s.dimension=p.getServerWorld().getRegistryKey().getValue().toString();s.enabled=enabled;s.sent="";send(p,s);}
 public static void requestToggle(ServerPlayerEntity p,boolean value){var s=SESSIONS.computeIfAbsent(p.getUuid(),id->new Session());int tick=p.getServer().getTicks();if(tick-s.lastToggle>=5){s.lastToggle=tick;s.pendingToggle=null;toggle(p,value);}else s.pendingToggle=value;}
 public static void flushToggle(ServerPlayerEntity p){var s=SESSIONS.get(p.getUuid());if(s!=null&&s.pendingToggle!=null&&p.getServer().getTicks()-s.lastToggle>=5){boolean value=s.pendingToggle;s.pendingToggle=null;s.lastToggle=p.getServer().getTicks();toggle(p,value);}}
 public static JsonObject view(ServerPlayerEntity p){return view(p,SESSIONS.computeIfAbsent(p.getUuid(),id->new Session()));}
 private static JsonObject view(ServerPlayerEntity p,Session s){String dimension=p.getServerWorld().getRegistryKey().getValue().toString();if(!dimension.equals(s.dimension)){s.enabled=false;s.pendingToggle=null;s.dimension=dimension;}var j=new JsonObject();j.addProperty("enabled",s.enabled);j.addProperty("dimension",p.getServerWorld().getRegistryKey().getValue().toString());j.addProperty("hint",s.enabled?"search":"off");if(p.getHealth()<=0||p.isSpectator()){s.enabled=false;s.pendingToggle=null;j.addProperty("enabled",false);return j;}var c=active(p,s);if(c==null)return j;var i=c.investigation;j.addProperty("contract",c.id().toString());j.addProperty("stage",i.stage.name().toLowerCase(Locale.ROOT));j.addProperty("objective",i.stage==ContractInvestigation.Stage.TRACKING?(i.current==0?"first":"second"):i.stage.name().toLowerCase(Locale.ROOT));j.addProperty("target_dimension",i.dimension);j.addProperty("progress",i.current);j.addProperty("total",i.clues.size());if(c.hunt!=null&&c.hunt.status==SwampHunt.Status.WAITING)j.addProperty("hint","unavailable");if(i.current>0)j.addProperty("last",description(c,i.clues.get(i.current-1)));
  if(!i.dimension.equals(p.getServerWorld().getRegistryKey().getValue().toString())){j.addProperty("hint","dimension");return j;}
  var clue=i.next();var pos=i.stage==ContractInvestigation.Stage.TRACKING&&clue!=null?clue.position:i.lair;if(pos==null)return j;var area=new JsonObject();area.addProperty("x",Math.floorDiv(pos.getX(),16)*16+8);area.addProperty("z",Math.floorDiv(pos.getZ(),16)*16+8);area.addProperty("radius",20);j.add("area",area);double distance=p.squaredDistanceTo(pos.toCenterPos());if(distance<96*96){j.addProperty("hint",s.enabled?"area":"activate");if(s.enabled&&distance>settings.radius()*settings.radius()){var delta=pos.toCenterPos().subtract(p.getPos());int bearing=Math.floorMod((int)Math.floor(Math.toDegrees(Math.atan2(delta.x,-delta.z))/45+.5),8);j.addProperty("bearing",bearing);}}
  int radius=s.enabled?settings.radius():8;if(distance<=radius*radius&&p.getServerWorld().getChunkManager().getWorldChunk(pos.getX()>>4,pos.getZ()>>4)!=null){var point=new JsonObject();point.addProperty("x",pos.getX());point.addProperty("y",pos.getY());point.addProperty("z",pos.getZ());boolean tracking=i.stage==ContractInvestigation.Stage.TRACKING&&clue!=null;point.addProperty("type",tracking?clue.type.name():c.definition().target().getPath().equals("foglet")?"MIST_RESIDUE":"REMAINS");if(tracking){point.addProperty("id",clue.id.toString());var destination=clue.next==null?i.lair:i.clues.get(clue.order+1).position;var direction=destination.toCenterPos().subtract(pos.toCenterPos());point.addProperty("yaw",Math.toDegrees(Math.atan2(direction.x,direction.z)));}point.addProperty("lair",!tracking);j.add("point",point);j.addProperty("hint",tracking?"near":"lair");}
  if(i.stage==ContractInvestigation.Stage.COMPLETED)j.addProperty("hint","completed");return j;
 }
 private static String dialogue(ContractInstance c, String stage, int count) {
  long seed = c.procedural.seed() ^ stage.hashCode();
  return "tracking.witchersbestiary.dialogue." + c.procedural.species() + "." + stage + "." + Math.floorMod(seed,count);
 }
 public static String description(ContractInstance c,ContractClue clue){
  if(c.procedural!=null)return dialogue(c,clue.order==0?"first":"second",3);
  return "tracking.witchersbestiary.finding."+c.definition().target().getPath()+"."+clue.type.name().toLowerCase(Locale.ROOT);}
 private static void send(ServerPlayerEntity p,Session s){if(!ServerPlayNetworking.canSend(p,TrackingPackets.Snapshot.ID))return;var snapshot=view(p,s);com.witchersbestiary.quest.QuestServer.addSenseClue(p,snapshot);String json=snapshot.toString();if(!json.equals(s.sent)){s.sent=json;ServerPlayNetworking.send(p,new TrackingPackets.Snapshot(json));}}
 public static void initialize(){settings=InvestigationSettings.load();PayloadTypeRegistry.playC2S().register(TrackingPackets.Toggle.ID,TrackingPackets.Toggle.CODEC);PayloadTypeRegistry.playC2S().register(TrackingPackets.Inspect.ID,TrackingPackets.Inspect.CODEC);PayloadTypeRegistry.playS2C().register(TrackingPackets.Snapshot.ID,TrackingPackets.Snapshot.CODEC);
  ServerPlayNetworking.registerGlobalReceiver(TrackingPackets.Toggle.ID,(packet,ctx)->ctx.server().execute(()->{if(!ctx.player().isRemoved()&&ctx.player().getHealth()>0)requestToggle(ctx.player(),packet.enabled());}));
  ServerPlayNetworking.registerGlobalReceiver(TrackingPackets.Inspect.ID,(packet,ctx)->ctx.server().execute(()->{var p=ctx.player();if(p.isRemoved()||p.getHealth()<=0)return;var s=SESSIONS.computeIfAbsent(p.getUuid(),id->new Session());int tick=p.getServer().getTicks();if(tick-s.lastAction>=5){s.lastAction=tick;if(!inspect(p,packet.clue()))com.witchersbestiary.quest.QuestServer.inspectSenseClue(p,packet.clue());send(p,s);}}));
  ServerTickEvents.END_SERVER_TICK.register(server->{if(server.getTicks()%10!=0)return;for(var p:server.getPlayerManager().getPlayerList()){var s=SESSIONS.computeIfAbsent(p.getUuid(),id->new Session());String dim=p.getServerWorld().getRegistryKey().getValue().toString();if(!dim.equals(s.dimension)){s.dimension=dim;s.enabled=false;s.pendingToggle=null;s.sent="";}flushToggle(p);var c=active(p,s);if(c!=null&&c.investigation.stage==ContractInvestigation.Stage.LAIR_FOUND&&(!com.witchersbestiary.contracts.procedural.LegendaryHunts.variant(c.definition().id())||c.hunt.status!=SwampHunt.Status.WAITING)&&server.getTicks()>=s.nextSpawn){s.nextSpawn=server.getTicks()+100;trySpawn(p,c);}send(p,s);}});
  ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->disconnected(handler.player.getUuid()));ServerLifecycleEvents.SERVER_STOPPED.register(server->SESSIONS.clear());
 }
}
