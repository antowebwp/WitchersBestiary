package com.witchersbestiary.client.merchant;

import com.google.gson.JsonObject;
import com.witchersbestiary.merchant.*;
import java.util.*;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.*;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.*;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.enchantment.*;
import net.minecraft.registry.*;

public final class MerchantScreen extends HandledScreen<MerchantHandler> {
 private static final String[] GROUPS={"all","book","weapon","upgrade","alchemy","heraldry","resource","loot","rare","armor","misc"};
 private record Row(JsonObject data,ItemStack stack,String name){
  long price(){return data.get("price").getAsLong();}
 }
 private final List<Row> rows=new ArrayList<>();
 private int offset,group,sort,quantity=1;
 private boolean sell,owned;
 private String query="";
 private TextFieldWidget search;
 private final ButtonWidget[] actions=new ButtonWidget[5];
 public MerchantScreen(MerchantHandler h,PlayerInventory inv,Text title){
  super(h,inv,title);backgroundWidth=316;backgroundHeight=232;
 }
 private Text t(String key,Object... values){return Text.translatable("merchant.witchersbestiary."+key,values);}
 private ButtonWidget button(int dx,int dy,int width,String label,Runnable action){
  return addDrawableChild(ButtonWidget.builder(Text.literal(label),b->action.run()).dimensions(x+dx,y+dy,width,17).build());
 }
 private void tab(boolean selling){
  sell=selling;offset=group=0;quantity=1;query="";clearAndInit();
 }
 @Override protected void init(){
  super.init();
  button(7,28,69,t("buy").getString(),()->tab(false)).active=sell;
  button(78,28,69,t("sell").getString(),()->tab(true)).active=!sell;
  button(149,28,100,t(GROUPS[group]).getString(),()->{group=(group+1)%GROUPS.length;offset=0;clearAndInit();});
  button(251,28,58,t("sort").getString()+new String[]{""," ↑"," ↓"}[sort],()->{sort=(sort+1)%3;clearAndInit();});
  search=addDrawableChild(new TextFieldWidget(textRenderer,x+9,y+49,135,15,t("search")));
  search.setPlaceholder(t("search"));search.setText(query);
  search.setChangedListener(value->{query=value;offset=0;update();});
  button(149,48,100,(owned?"✓ ":"")+t("owned").getString(),()->{owned=!owned;offset=0;clearAndInit();}).active=sell;
  button(251,48,17,"−",()->{quantity=Math.max(1,quantity-1);update();});
  button(292,48,17,"+",()->{quantity=Math.min(64,quantity+1);update();});
  for(int i=0;i<5;i++){
   int index=i;
   actions[i]=button(236,72+26*i,72,"",()->{
    if(handler.session==null||offset+index>=rows.size())return;
    var row=rows.get(offset+index);
    String request=row.data.get("id").getAsString()+"@"+quantity+"@"+row.price();
    net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new MerchantPackets.Buy(handler.syncId,handler.session,handler.nonce,request));
   });
  }
  button(7,207,21,"<",()->{offset=Math.max(0,offset-5);update();});
  button(288,207,21,">",()->{offset+=5;update();});
  update();
 }
 @Override public boolean keyPressed(int key,int scan,int mods){
  if(search.isFocused()&&key!=256)return search.keyPressed(key,scan,mods)||key==69;
  return super.keyPressed(key,scan,mods);
 }
 @Override public boolean mouseScrolled(double mx,double my,double horizontal,double vertical){
  offset-=Math.signum(vertical);update();return true;
 }
 public void update(){
  rows.clear();
  if(actions[0]==null)return;
  var offers=handler.snapshot.getAsJsonArray("offers");
  if(offers!=null)for(var element:offers){
   var data=element.getAsJsonObject();
   if(sell!=data.get("sell").getAsBoolean()||sell&&owned&&data.get("owned").getAsInt()<quantity
      ||group!=0&&!GROUPS[group].equals(data.get("category").getAsString()))continue;
   var stack=new ItemStack(Registries.ITEM.get(Identifier.of(data.get("item").getAsString())));
   String name=stack.getName().getString();
   if(data.has("book")){
    var ref=client.world.getRegistryManager().get(RegistryKeys.ENCHANTMENT).getEntry(Identifier.of(data.get("book").getAsString()));
    if(ref.isEmpty())continue;
    int level=data.get("level").getAsInt();
    stack=EnchantedBookItem.forEnchantment(new EnchantmentLevelEntry(ref.get(),level));
    name=Enchantment.getName(ref.get(),level).getString();
   }
   if((name+" "+stack.getName().getString()).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))rows.add(new Row(data,stack,name));
  }
  if(sort!=0)rows.sort(Comparator.comparingLong(row->sort==1?row.price():-row.price()));
  offset=Math.clamp(offset,0,Math.max(0,rows.size()-5));
  for(int i=0;i<5;i++){
   var b=actions[i];
   b.visible=offset+i<rows.size();
   if(!b.visible)continue;
   var row=rows.get(offset+i);
   long total=row.price()*quantity;
   b.setMessage(Text.literal((sell?"+":"−")+total));
   String reason=row.data.get("stock").getAsInt()<quantity?(sell?"limit":"stock"):
       sell&&row.data.get("owned").getAsInt()<quantity?"missing":
       handler.snapshot.get(sell?"capital":"balance").getAsLong()<total?(sell?"poor":"funds"):"";
   b.active=reason.isEmpty();
   b.setTooltip(reason.isEmpty()?null:net.minecraft.client.gui.tooltip.Tooltip.of(t(reason)));
  }
 }
 @Override protected void drawBackground(DrawContext c,float delta,int mx,int my){
  c.fill(x,y,x+316,y+232,0xff30251c);
  c.fill(x+2,y+2,x+314,y+230,0xff53432e);
  c.fill(x+4,y+67,x+312,y+201,0xff211d18);
  for(int i=0;i<5&&offset+i<rows.size();i++){
   int yy=y+70+i*26;
   var row=rows.get(offset+i);
   if(i%2==1)c.fill(x+5,yy-2,x+311,yy+23,0xff302a21);
   c.drawItem(row.stack,x+9,yy+2);
   c.drawText(textRenderer,textRenderer.trimToWidth(row.name,202),x+29,yy,0xfff5dfb6,false);
   c.drawText(textRenderer,t(sell?"bid":"price",row.price(),row.data.get("stock").getAsInt()),x+29,yy+11,0xffc7b28b,false);
  }
 }
 @Override protected void drawForeground(DrawContext c,int mx,int my){
  if(!handler.snapshot.has("balance"))return;
  c.drawText(textRenderer,t("mode."+handler.snapshot.get("mode").getAsString().toLowerCase(Locale.ROOT)),8,5,0xfff5dfb6,false);
  c.drawText(textRenderer,(rows.isEmpty()?0:offset+1)+"–"+Math.min(offset+5,rows.size())+" / "+rows.size(),235,5,0xffead6ad,false);
  c.drawText(textRenderer,t("balance",handler.snapshot.get("balance").getAsLong()),8,16,0xffdfbd73,false);
  c.drawText(textRenderer,t("capital",handler.snapshot.get("capital").getAsLong()),162,16,0xffdfbd73,false);
  c.drawCenteredTextWithShadow(textRenderer,"×"+quantity,280,53,0xffead6ad);
  String status=handler.snapshot.get("message").getAsString();
  if(!status.isEmpty())c.drawCenteredTextWithShadow(textRenderer,t(status),158,212,0xffead6ad);
 }
 @Override public void render(DrawContext c,int mx,int my,float delta){
  super.render(c,mx,my,delta);drawMouseoverTooltip(c,mx,my);
  int index=(my-y-68)/26;
  if(mx>=x+6&&mx<x+235&&my>=y+68&&index<5&&offset+index<rows.size())c.drawItemTooltip(textRenderer,rows.get(offset+index).stack,mx,my);
 }
}
