package com.witchersbestiary.client.tracking;
import com.google.gson.*;
import com.witchersbestiary.contracts.tracking.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.client.rendering.v1.*;
import net.fabricmc.fabric.api.event.player.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.render.*;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import java.util.*;
import org.lwjgl.glfw.GLFW;

/** Private cached clue rendering and toggle input. Never searches client chunks/entities. */
public final class WitcherSensesClient {
 public static KeyBinding KEY;private static KeyBinding JOURNAL;private static JsonObject snapshot=new JsonObject();private static boolean enabled,desired;private static String dimension="";private static Point point;private static List<QuestTraceRenderer.Target> questTargets=List.of();private static String pendingSnapshot;private static int lastInspect=-100,ticks,lastProgress;
 private record Point(BlockPos position,ContractClue.Type type,UUID id,boolean lair,float yaw,float[] color,boolean inspectable,boolean tallDoor){}
 private static final int[] FACES={0,1,5,4,2,6,7,3,0,2,3,1,4,5,7,6,0,4,6,2,1,3,7,5};
 public static boolean enabled(){return enabled;}
 public static JsonObject snapshot(){return snapshot.deepCopy();}
 private static void clear(){snapshot=new JsonObject();point=null;questTargets=List.of();QuestPropRenderer.clear();enabled=false;desired=false;dimension="";lastProgress=0;lastInspect=-100;}
 private static void receive(MinecraftClient c,String json){var j=JsonParser.parseString(json).getAsJsonObject();if(c.world==null||!j.get("dimension").getAsString().equals(c.world.getRegistryKey().getValue().toString()))return;int progress=j.has("progress")?j.get("progress").getAsInt():0;if(progress>lastProgress&&snapshot.has("contract")&&j.has("contract")&&snapshot.get("contract").equals(j.get("contract"))&&c.player!=null){if(j.has("last"))c.player.sendMessage(Text.translatable(j.has("stage")&&j.get("stage").getAsString().equals("hunting")?"tracking.witchersbestiary.hint.lair":j.get("last").getAsString()),true);c.player.playSound(SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME,.55f,1.2f);if(point!=null)for(int n=0;n<6;n++)c.world.addParticle(ParticleTypes.ENCHANT,point.position.getX()+.5,point.position.getY()+.2,point.position.getZ()+.5,(n%3-1)*.015,.04,0);}
  lastProgress=progress;dimension=j.get("dimension").getAsString();snapshot=j;
  var journal=j.getAsJsonObject("questHud");
  com.witchersbestiary.client.quest.DialogueScreen.refreshJournal(c,
          journal==null?Text.empty():localized(journal,"title"),
          journal==null?Text.translatable("quest.witchersbestiary.inactive"):journalGoal(journal));
  var targets=j.getAsJsonArray("questTargets");questTargets=targets==null?List.of():java.util.stream.StreamSupport.stream(targets.spliterator(),false).map(row->QuestTraceRenderer.Target.read(row.getAsJsonObject())).toList();QuestPropRenderer.receive(j.getAsJsonArray("questProps"));enabled=j.get("enabled").getAsBoolean();point=null;if(j.has("point")){var p=j.getAsJsonObject("point");var type=ContractClue.Type.valueOf(p.get("type").getAsString());point=new Point(new BlockPos(p.get("x").getAsInt(),p.get("y").getAsInt(),p.get("z").getAsInt()),type,p.has("id")?UUID.fromString(p.get("id").getAsString()):null,p.get("lair").getAsBoolean(),p.has("yaw")?p.get("yaw").getAsFloat():0,ClueVisuals.color(type),!p.has("inspectable")||p.get("inspectable").getAsBoolean(),p.has("tallDoor")&&p.get("tallDoor").getAsBoolean());}
 }
 public static boolean inspect(){var c=MinecraftClient.getInstance();if(c.player==null||c.world==null||ticks-lastInspect<5)return false;if(snapshot.has("questHud")){var target=QuestTraceRenderer.aimed(c,questTargets);if(!enabled||target==null||!target.inspectable())return false;lastInspect=ticks;ClientPlayNetworking.send(new TrackingPackets.Inspect(target.id()));return true;}if(point==null||point.id==null||!point.inspectable)return false;var eye=c.player.getEyePos();var end=eye.add(c.player.getRotationVec(1).multiply(4.5));var box=(point.tallDoor?Box.enclosing(point.position,point.position.up()):new Box(point.position)).expand(.18,.1,.18);if(box.raycast(eye,end).isEmpty()||c.player.squaredDistanceTo(point.position.toCenterPos())>20.25)return false;lastInspect=ticks;ClientPlayNetworking.send(new TrackingPackets.Inspect(point.id));return true;}
 private static void render(WorldRenderContext ctx){var c=MinecraftClient.getInstance();if(snapshot.has("questHud")||point==null||c.player==null||c.world==null||ctx.matrixStack()==null||ctx.consumers()==null||c.player.squaredDistanceTo(point.position.toCenterPos())>32*32)return;var matrix=ctx.matrixStack();var camera=ctx.camera().getPos();matrix.push();matrix.translate(point.position.getX()-camera.x,point.position.getY()-camera.y,point.position.getZ()-camera.z);matrix.translate(.5,0,.5);matrix.multiply(net.minecraft.util.math.RotationAxis.POSITIVE_Y.rotationDegrees(point.yaw));matrix.translate(-.5,0,-.5);var fill=ctx.consumers().getBuffer(RenderLayer.getDebugQuads());var entry=matrix.peek();float a=point.type==ContractClue.Type.MIST_RESIDUE?(enabled?.6f:.25f):(enabled?.95f:.65f);for(var box:ClueVisuals.shapes(point.type)){for(int index:FACES){float x=(float)((index&1)==0?box.minX:box.maxX),y=(float)((index&2)==0?box.minY:box.maxY),z=(float)((index&4)==0?box.minZ:box.maxZ);fill.vertex(entry,x,y,z).color(point.color[0],point.color[1],point.color[2],a);}}
  if(enabled){var lines=ctx.consumers().getBuffer(RenderLayer.getLines());for(var box:ClueVisuals.shapes(point.type))WorldRenderer.drawBox(matrix,lines,box,1,.78f,.23f,.9f);WorldRenderer.drawBox(matrix,lines,new Box(-.15,.02,-.15,1.15,1.4,1.15),1,.5f+.25f*(float)Math.sin(ticks*.12),.08f,1);}matrix.pop();
 }
 public static void initialize(){QuestPropRenderer.initialize();KEY=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.witchersbestiary.senses",InputUtil.Type.KEYSYM,GLFW.GLFW_KEY_V,"category.witchersbestiary"));JOURNAL=KeyBindingHelper.registerKeyBinding(new KeyBinding("key.witchersbestiary.quest_journal",InputUtil.Type.KEYSYM,GLFW.GLFW_KEY_F7,"category.witchersbestiary"));ClientPlayNetworking.registerGlobalReceiver(TrackingPackets.Snapshot.ID,(packet,ctx)->ctx.client().execute(()->{var c=ctx.client();if(c.world==null||c.player==null)pendingSnapshot=packet.json();else {pendingSnapshot=null;receive(c,packet.json());}}));ClientPlayConnectionEvents.DISCONNECT.register((handler,c)->{pendingSnapshot=null;clear();});net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((c,w)->clear());
  ClientTickEvents.END_CLIENT_TICK.register(c->{ticks++;if(c.world==null||c.player==null){if(!dimension.isEmpty())clear();return;}if(c.player.getHealth()<=0||c.player.isSpectator()){if(enabled&&ClientPlayNetworking.canSend(TrackingPackets.Toggle.ID))ClientPlayNetworking.send(new TrackingPackets.Toggle(false));clear();return;}String dim=c.world.getRegistryKey().getValue().toString();if(!dimension.equals(dim)){boolean was=enabled;clear();dimension=dim;if(ClientPlayNetworking.canSend(TrackingPackets.Toggle.ID))ClientPlayNetworking.send(new TrackingPackets.Toggle(false));}if(pendingSnapshot!=null){String delayed=pendingSnapshot;pendingSnapshot=null;receive(c,delayed);}while(JOURNAL.wasPressed())if(c.currentScreen==null)openQuestJournal(c);while(KEY.wasPressed())if(ClientPlayNetworking.canSend(TrackingPackets.Toggle.ID)){desired=!desired;ClientPlayNetworking.send(new TrackingPackets.Toggle(desired));}if(enabled&&!snapshot.has("questHud")&&point!=null&&ticks%10==0&&c.player.squaredDistanceTo(point.position.toCenterPos())<=32*32)c.world.addParticle(point.type==ContractClue.Type.MIST_RESIDUE?ParticleTypes.CLOUD:ParticleTypes.END_ROD,point.position.getX()+.5,point.position.getY()+.18,point.position.getZ()+.5,0,.015,0);});
  UseItemCallback.EVENT.register((p,w,hand)->w.isClient&&inspect()?TypedActionResult.success(p.getStackInHand(hand)):TypedActionResult.pass(p.getStackInHand(hand)));UseBlockCallback.EVENT.register((p,w,hand,hit)->w.isClient&&inspect()?ActionResult.SUCCESS:ActionResult.PASS);
  WorldRenderEvents.AFTER_ENTITIES.register(WitcherSensesClient::render);
  WorldRenderEvents.AFTER_TRANSLUCENT.register(ctx -> {
   if (enabled) QuestTraceRenderer.render(ctx, questTargets, ticks + ctx.tickCounter().getTickDelta(false));
  });
  HudRenderCallback.EVENT.register((draw,delta)->{var c=MinecraftClient.getInstance();if(c.player==null||c.currentScreen!=null||c.options.hudHidden||c.getDebugHud().shouldShowDebugHud()||!enabled&&!snapshot.has("contract")&&!snapshot.has("questHud"))return;int width=c.getWindow().getScaledWidth(),height=c.getWindow().getScaledHeight();if(enabled){draw.fill(0,0,width,16,0x102e7677);draw.fill(0,height-12,width,height,0x102e7677);draw.fill(0,16,10,height-12,0x102e7677);draw.fill(width-10,16,width,height-12,0x102e7677);}var bounds=trackingBounds(width,height);if(bounds[4]==0)return;QuestTraceRenderer.hint(c,draw,questTargets,width,height);float scale=bounds[4]/10000f;int py=bounds[1];draw.getMatrices().push();draw.getMatrices().translate(bounds[0],py,0);draw.getMatrices().scale(scale,scale,1);
  if(snapshot.has("questHud")){drawQuestHud(c,draw,snapshot.getAsJsonObject("questHud"));draw.getMatrices().pop();return;}
  String hint=snapshot.has("hint")?snapshot.get("hint").getAsString():"search";
  Text objective=Text.translatable("tracking.witchersbestiary.stage."+(snapshot.has("objective")?snapshot.get("objective").getAsString():snapshot.has("stage")?snapshot.get("stage").getAsString():"searching"));
  draw.drawTextWithShadow(c.textRenderer,c.textRenderer.trimToWidth(objective.getString(),210),4,4,0xffe5cc8f);
  int row=18;if(snapshot.has("area")){var area=snapshot.getAsJsonObject("area");draw.drawTextWithShadow(c.textRenderer,Text.translatable("tracking.witchersbestiary.search_area",area.get("x").getAsInt(),area.get("z").getAsInt()),4,row,0xffffcc55);row+=14;}
  if(hint.equals("dimension")&&snapshot.has("target_dimension")){String dimension=snapshot.get("target_dimension").getAsString();Text label=Text.translatableWithFallback("tracking.witchersbestiary.dimension."+dimension,dimension);draw.drawTextWithShadow(c.textRenderer,Text.translatable("tracking.witchersbestiary.target_dimension",label),4,row,0xffdfd4b8);row+=14;}
  Text text=Text.translatable("tracking.witchersbestiary.hint."+hint);if(snapshot.has("bearing"))text=Text.translatable("tracking.witchersbestiary.direction",Text.translatable("tracking.witchersbestiary.bearing."+snapshot.get("bearing").getAsInt()));if(hint.equals("activate")||hint.equals("off"))text=text.copy().append(" [").append(KEY.getBoundKeyLocalizedText()).append("]");var lines=c.textRenderer.wrapLines(text,210);for(int line=0;line<Math.min(2,lines.size());line++)draw.drawTextWithShadow(c.textRenderer,lines.get(line),4,row+line*11,0xffdfd4b8);draw.getMatrices().pop();});
 }
 public static void openQuestJournal(MinecraftClient client) {
  var data=snapshot.getAsJsonObject("questHud");
  if(data!=null) com.witchersbestiary.client.quest.DialogueScreen.openJournal(client,localized(data,"title"),journalGoal(data));
  else com.witchersbestiary.client.quest.DialogueScreen.openJournal(client,Text.empty(),Text.translatable("quest.witchersbestiary.inactive"));
 }

 private static Text journalGoal(JsonObject data) {
  var goal=questGoal(data).copy();
  var rows=data.getAsJsonArray("items");
  if(rows!=null) for(var row:rows)
   net.minecraft.text.TextCodecs.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,row).result()
           .ifPresent(text->goal.append("\n").append(text));
  return goal;
 }

 private static Text questGoal(JsonObject data) {
  boolean paused=data.get("paused").getAsBoolean();
  Text objective=paused?Text.translatable("quest.witchersbestiary.hud_paused"):data.has("objective")
          ? localized(data,"objective"):Text.translatable("quest.witchersbestiary.hud_continue");
  int total=data.get("total").getAsInt();
  if(!paused&&total>0&&(!data.has("showProgress")||data.get("showProgress").getAsBoolean())) objective=objective.copy().append("  ").append(Text.translatable("quest.witchersbestiary.hud_progress",
          data.get("done").getAsInt(),total));
  return objective;
 }

 private static void drawQuestHud(MinecraftClient client, net.minecraft.client.gui.DrawContext draw, JsonObject data) {
  boolean paused=data.get("paused").getAsBoolean();
  Text objective=questGoal(data);
  var title=client.textRenderer.wrapLines(localized(data,"title"),208);
  var goal=client.textRenderer.wrapLines(objective,208);
  Text hintText=data.has("navigation")?questNavigation(data.getAsJsonObject("navigation")):
          data.has("hint")?localized(data,"hint"):null;
  var hint=paused||hintText==null?List.<net.minecraft.text.OrderedText>of():
          client.textRenderer.wrapLines(hintText,208);
  int titleRows=Math.min(2,title.size()), goalRows=Math.min(3,goal.size());
  int hintRows=Math.min(5-titleRows-goalRows,hint.size());
  draw.fill(0,0,218,10+titleRows*11+goalRows*11+hintRows*11,0xc9181715);
  draw.fill(0,0,2,10+titleRows*11+goalRows*11+hintRows*11,0xffa47a40);
  int y=5;
  for(int i=0;i<titleRows;i++,y+=11)draw.drawTextWithShadow(client.textRenderer,title.get(i),7,y,0xffe5cc8f);
  for(int i=0;i<goalRows;i++,y+=11)draw.drawTextWithShadow(client.textRenderer,goal.get(i),7,y,0xfff5efe2);
  for(int i=0;i<hintRows;i++,y+=11)draw.drawTextWithShadow(client.textRenderer,hint.get(i),7,y,0xffd7cbb4);
 }

 private static Text questNavigation(JsonObject data) {
  Text area=localized(data,"area");
  String prefix="quest.witchersbestiary.navigation.";
  if(!data.has("direction")) return Text.translatable(prefix+"dimension",area,data.get("dimension").getAsString());
  String direction=data.get("direction").getAsString();
  if(direction.equals("near")) return Text.translatable(prefix+"near",area);
  Text heading=Text.translatable(prefix+direction);
  return data.has("distance")?Text.translatable(prefix+"distance",area,heading,data.get("distance").getAsInt()):
          Text.translatable(prefix+"heading",area,heading);
 }

 private static Text localized(JsonObject owner,String field){
  var text=owner.getAsJsonObject(field);
  return Text.translatableWithFallback(text.get("key").getAsString(),text.get("fallback").getAsString());
 }

 public static int[] trackingBounds(int width,int height){
  var panel=com.witchersbestiary.client.fist.FistHudSettings.bounds(width,height,68);
  if(com.witchersbestiary.client.fist.FistClient.status()!=null)
   com.witchersbestiary.client.HudPlacement.avoidOverlap(panel,com.witchersbestiary.client.fist.FistHudSettings.bounds(width,height),width,height,218,68);
  return panel;
 }
}
