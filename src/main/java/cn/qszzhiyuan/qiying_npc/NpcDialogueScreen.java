package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import net.minecraft.client.gui.GuiGraphics;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.List;

final class NpcDialogueScreen extends Screen {
    private final int entity;
    private final NpcNetwork.Scene scene;
    private boolean sent;
    private int top, visible, offset, page, per, pages, optionX;
    private List<FormattedCharSequence> lines=List.of(),names=List.of(),titles=List.of();
    NpcDialogueScreen(int entity,NpcNetwork.Scene scene) { super(NpcText.styled(scene.name())); this.entity=entity; this.scene=scene; }
    boolean faces(CustomNpc npc) {
        return scene.facePlayer() && entity==npc.getId() && scene.uuid().equals(npc.getUUID());
    }
    @Override protected void init() {
        int w=Math.min(540,width-64);
        visible=Math.clamp(height/105,2,4);
        lines=font.split(Component.literal(scene.text()),w);
        visible=Math.max(1,Math.min(visible,lines.size()));
        offset=Math.clamp(offset,0,Math.max(0,lines.size()-visible));
        int panel=Math.min(width-24,612);
        names=font.split(getTitle(),panel-62);
        titles=scene.title().isBlank()?List.of():font.split(NpcText.styled(scene.title()),(int)((panel-40)/NpcText.TITLE_SCALE));
        top=height-50-visible*12-13*(names.size()-1)-11*titles.size()-(lines.size()>visible?12:0);
        int count=scene.options().size()+(scene.leave()?1:0);
        per=Math.clamp((top-54)/24,1,3); pages=Math.max(1,(count+per-1)/per); page=Math.clamp(page,0,pages-1);
        int n=Math.min(per,count-page*per),ww=Math.clamp(width*2/5,139,265);
        optionX=width-ww-Math.max(9,width/14);
        int y=top-6-n*24;
        if(pages>1) {
            addRenderableWidget(RpgUi.button(optionX+ww-62,y-20,27,17,"‹",()->flip(-1))).active=page>0;
            addRenderableWidget(RpgUi.button(optionX+ww-30,y-20,27,17,"›",()->flip(1))).active=page+1<pages;
        }
        for(int i=0;i<n;i++) {
            int index=page*per+i;
            boolean leave=index==scene.options().size();
            String text=leave?tr("qiying.ui.leave"):scene.options().get(index);
            addRenderableWidget(RpgUi.button(optionX,y+24*i,ww,20,text,()->{ if(leave) onClose(); else choose(index); })).active=!sent;
        }
    }
    private void flip(int delta) { page+=delta; clearWidgets(); setFocused(null); init(); }
    private void choose(int index) {
        if(sent) return;
        sent=true;
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("option",entity,scene.uuid(),scene.token(),Integer.toString(index)));
        flip(0);
    }
    @Override public void onClose() {
        if(!sent) PacketDistributor.sendToServer(new NpcNetwork.ToServer("leave",entity,scene.uuid(),scene.token(),""));
        super.onClose();
    }
    @Override public void tick() {
        var npc=minecraft.level==null?null:minecraft.level.getEntity(entity);
        if(npc==null || !npc.isAlive() || minecraft.player==null || minecraft.player.distanceToSqr(npc)>64) minecraft.setScreen(null);
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy) {
        int dir=sy<0?1:-1;
        if(my<top-10 && mx>=optionX && pages>1) flip(dir);
        else offset=Math.clamp(offset+dir,0,Math.max(0,lines.size()-visible));
        return true;
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta) {
        g.fillGradient(0,height/2,width,height,0x0023170b,0x9b170e05);
        int mid=width/2, w=Math.min(width-24,612), x=mid-w/2;
        RpgUi.frame(g,x,top,w,height-top-9);
        int gap=names.stream().mapToInt(font::width).max().orElse(0)/2+8;
        int size=Math.min(48,w/2-gap-26);
        if(size>8) {
            RpgUi.art(g,"filigree",mid-gap-size,top+6,size,16,48,16);
            RpgUi.art(g,"filigree_r",mid+gap,top+6,size,16,48,16);
        }
        RpgUi.art(g,"seal",x+7,top+5,16,16,16,16);
        if(mx>=x+6 && mx<=x+24 && my>=top+4 && my<top+22) setTooltipForNextRenderPass(Component.translatable("qiying.reputation",scene.personalFavor(),scene.factionFavor()));
        int divider=top+10;
        for(var name:names) {
            g.drawString(font,name,mid-font.width(name)/2,divider,RpgUi.GOLD,false);
            divider+=13;
        }
        for(var line:titles) {
            g.pose().pushPose();
            g.pose().translate(mid,divider,0);
            g.pose().scale(NpcText.TITLE_SCALE,NpcText.TITLE_SCALE,1);
            g.drawString(font,line,-font.width(line)/2,0,RpgUi.MINT,false);
            g.pose().popPose();
            divider+=11;
        }
        g.fill(x+14,divider,x+w-14,divider+1,0x998b5e31);
        g.fill(x+14,divider+1,x+w-14,divider+2,0x99fff0be);
        for(int i=0;i<visible && i+offset<lines.size();i++) {
            var line=lines.get(offset+i);
            g.drawString(font,line,mid-font.width(line)/2,divider+7+i*12,RpgUi.TEXT,false);
        }
        if(lines.size()>visible) RpgUi.center(g,"↕  "+(offset+1)+" / "+(lines.size()-visible+1),mid,height-24,RpgUi.GOLD);
    }
}
