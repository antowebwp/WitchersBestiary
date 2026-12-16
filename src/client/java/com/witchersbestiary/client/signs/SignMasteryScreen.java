package com.witchersbestiary.client.signs;

import com.witchersbestiary.signs.*;
import java.util.Locale;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

public final class SignMasteryScreen extends Screen {
    private final Screen parent;
    private SignType sign;
    private int tab=2, slot;
    private SignPackets.Mastery displayed;

    public SignMasteryScreen(Screen parent, SignType sign) {
        super(Text.translatable("sign.mastery.open"));
        this.parent=parent;
        this.sign=sign;
    }

    @Override protected void init() {
        displayed=SignsClient.mastery;
        int w=Math.min(330,width-12), x=(width-w)/2, y=top();
        for(var branch:SignType.values()){
            var label=Text.translatable("sign.witchersbestiary."+branch.name().toLowerCase(Locale.ROOT));
            button(label,x+branch.ordinal()*(w/5),y,w/5-2,()->{sign=branch;clearAndInit();}).active=branch!=sign;
        }
        boolean integrated=displayed!=null&&displayed.integrated();
        if(integrated){
            tab=2;
            button(Text.translatable("sign.mastery.tree"),x,y+23,w,()->SignsClient.send(SignPackets.OPEN_TREE,0));
        }else{
            String[] tabs={"upgrades","forms","loadout"};
            for(int i=0;i<3;i++){
                int selected=i;
                button(Text.translatable("sign.mastery."+tabs[i]),x+i*(w/3),y+23,w/3-2,()->{tab=selected;clearAndInit();}).active=i!=tab;
            }
        }
        if(displayed!=null)populate(x,y+49,w);
        button(Text.translatable("gui.done"),x,Math.min(height-21,y+178),w,this::close);
    }

    private void populate(int x,int y,int width) {
        int branch=sign.ordinal();
        boolean learned=SignsClient.view!=null&&(SignsClient.view.learned()&(1<<branch))!=0;
        if(tab==0) {
            for(var node:SignPlayerState.Upgrade.values()){
                int i=node.ordinal(),level=displayed.level(branch,i),cost=2+level*2;
                String key="sign.mastery.node."+node.name().toLowerCase(Locale.ROOT);
                var label=Text.translatable("sign.mastery.upgrade_row",Text.translatable(key),level,level==3?"–":cost);
                var widget=button(label,x+(i%2)*(width/2),y+(i/2)*22,width/2-2,()->SignsClient.send(3,branch*16+i));
                widget.active=learned&&level<3&&displayed.points()>=cost;
                widget.setTooltip(Tooltip.of(Text.translatable(key+".tip")));
            }
        } else if(tab==1) {
            int total=0;for(int i=0;i<6;i++)total+=displayed.level(branch,i);
            for(int form=0;form<4;form++){
                int choice=form;
                boolean unlocked=(displayed.unlocked(branch)&(1<<form))!=0;
                var label=Text.translatable(unlocked?"sign.mastery.known":"sign.mastery.unlock",formName(sign,form),form+2,form*2);
                var widget=button(label,x,y+form*21,width,()->SignsClient.send(4,branch*16+choice));
                widget.active=learned&&!unlocked&&total>=form*2&&displayed.points()>=form+2;
                widget.setTooltip(Tooltip.of(Text.translatable(formKey(sign,form)+".tip").append("\n").append(damageSummary(sign,form))));
            }
        } else {
            for(int i=0;i<2;i++){
                int choice=i;
                button(Text.translatable("sign.mastery.slot."+i,formName(sign,displayed.form(branch,i))),
                    x+i*(width/2),y,width/2-2,()->{slot=choice;clearAndInit();}).active=i!=slot;
            }
            for(int form=0;form<=SignTechniques.REFORGED;form++){
                int selected=form, selectedSlot=slot;
                boolean unlocked=(displayed.unlocked(branch)&(1<<form))!=0;
                boolean holdOnly=sign==SignType.QUEN&&form==SignTechniques.REFORGED;
                var title=Text.translatable(unlocked?"sign.mastery.known":"sign.mastery.requirement",formName(sign,form));
                var widget=button(title,x,y+22+form*20,width,()->SignsClient.send(5,branch*16+selectedSlot*5+selected));
                widget.active=learned&&unlocked&&displayed.form(branch,slot)!=form&&(!holdOnly||slot==1);
                var tip=Text.translatable(formKey(sign,form)+".tip").append("\n").append(damageSummary(sign,form));
                if(!unlocked)tip.append("\n").append(Text.translatable(displayed.integrated()?"sign.mastery.requires_tree":"sign.mastery.requires_legacy",
                    formName(sign,form==SignTechniques.REFORGED?2:form)));
                if(holdOnly)tip.append("\n").append(Text.translatable("sign.mastery.hold_only"));
                widget.setTooltip(Tooltip.of(tip));
            }
        }
    }

    private ButtonWidget button(Text label,int x,int y,int w,Runnable press){
        return addDrawableChild(ButtonWidget.builder(label,b->press.run()).dimensions(x,y,w,20).build());
    }
    private int top(){return Math.max(25,(height-215)/2);}
    private static String formKey(SignType sign,int form){return "sign.mastery.form."+sign.name().toLowerCase(Locale.ROOT)+"."+form;}
    public static Text damageSummary(SignType sign, int form) {
        var mastery = SignsClient.mastery;
        var node = sign == SignType.QUEN ? SignPlayerState.Upgrade.EFFECT : SignPlayerState.Upgrade.POWER;
        int rank = mastery == null ? 0 : mastery.level(sign.ordinal(), node.ordinal());
        var format = new java.text.DecimalFormat("0.##");
        if (sign==SignType.QUEN && mastery!=null && (mastery.shared()&1)!=0) rank++;
        double percent = com.witchersbestiary.combat.StageCombatBalance.signPercent(sign,form,rank);
        double flat = com.witchersbestiary.combat.StageCombatBalance.signFlat(sign,form,rank);
        Text damage = percent == 0 ? Text.translatable("book.combat.no_direct_damage") :
            Text.translatable(form==4&&sign==SignType.IGNI?"sign.mastery.storm_damage":"sign.mastery.damage",
                format.format(flat),format.format(percent));
        int costRank=mastery==null?0:mastery.level(sign.ordinal(),SignPlayerState.Upgrade.COST.ordinal());
        int durationRank=mastery==null?0:mastery.level(sign.ordinal(),SignPlayerState.Upgrade.DURATION.ordinal());
        int rangeRank=mastery==null?0:mastery.level(sign.ordinal(),SignPlayerState.Upgrade.RANGE.ordinal());
        int shared=mastery==null?0:mastery.shared();
        var details=Text.empty().append(damage);
        details.append("\n").append(Text.translatable("sign.mastery.payment",
            sign==SignType.IGNI&&form==2?"0":SignTechniques.cost(sign,form,costRank),
            format.format(SignTechniques.cooldown(sign,form,(shared&8)!=0)/20.0)));
        if(sign==SignType.IGNI&&form==SignTechniques.REFORGED)
            details.append("\n").append(Text.translatable("sign.mastery.storm_stats",SignTechniques.stormDuration(durationRank)/20,
                format.format(SignTechniques.stormRadius(rangeRank))));
        if(sign==SignType.IGNI&&form==2||sign==SignType.QUEN&&form==SignTechniques.REFORGED)
            details.append("\n").append(Text.translatable("sign.mastery.drain",
                format.format(20*SignTechniques.drain(sign,costRank,(shared&16)!=0))));
        return details;
    }

    public static Text formName(SignType sign,int form){return Text.translatable(formKey(sign,form));}
    @Override public void tick(){if(displayed!=SignsClient.mastery)clearAndInit();}
    @Override public void render(DrawContext draw,int x,int y,float delta){
        super.render(draw,x,y,delta);
        SignsClient.symbol(draw,sign,width/2-textRenderer.getWidth(title)/2-14,top()-25,10);
        draw.drawCenteredTextWithShadow(textRenderer,title,width/2,top()-23,0xffe4cc98);
        if(displayed!=null&&!displayed.integrated())draw.drawCenteredTextWithShadow(textRenderer,Text.translatable("sign.mastery.points",displayed.points()),width/2,top()-12,0xffffffff);
    }
    @Override public boolean shouldPause(){return false;}
    @Override public void close(){client.setScreen(parent);}
}
