package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class RpgUi {
    static final int GOLD=0xff742e1c, TEXT=0xff362111, MINT=0xff1b5044, EDGE=0xff88572d;
    static final int MUTED=0xff654229, INK=0xff38241c, PANEL=0xffefd6a2, PANEL_DARK=0xffe0bf87;
    static final int BRASS=0xffe6b44c, IVORY=0xffffebbc;
    static void center(GuiGraphics g,String text,int x,int y,int color) {
        var font=Minecraft.getInstance().font;
        g.drawString(font,text,x-font.width(text)/2,y,color,false);
    }
    static void centerFit(GuiGraphics g,String text,int center,int y,int width,int color) {
        int span=Math.min(width,Minecraft.getInstance().font.width(text));
        fit(g,text,center-span/2,y,width,color);
    }
    static void fit(GuiGraphics g,String text,int x,int y,int width,int color) {
        var font=Minecraft.getInstance().font;
        int measured=font.width(text);
        if(measured<=width) {g.drawString(font,text,x,y,color,false);return;}
        if(width<1) return;
        float scale=Math.max(.75f,width/(float)measured);
        int limit=(int)(width/scale);
        String visible=measured>limit?font.plainSubstrByWidth(text,Math.max(0,limit-font.width("…")))+"…":text;
        g.pose().pushPose();
        g.pose().translate(x,y+(1-scale)*4,0);
        g.pose().scale(scale,scale,1);
        g.drawString(font,visible,0,0,color,false);
        g.pose().popPose();
    }
    static void art(GuiGraphics g,String name,int x,int y,int w,int h,int sw,int sh) {
        g.blit(QiyingNpc.id("textures/gui/"+name+".png"),x,y,w,h,0f,0f,sw,sh,sw,sh);
    }
    static void diamond(GuiGraphics g,int x,int y,int color) {
        for(int i=-5;i<=5;i++) {
            int r=5-Math.abs(i);
            g.fill(x-r,y+i,x+r+1,y+i+1,INK);
            if(r>0) g.fill(x-r+1,y+i,x+r,y+i+1,0xff000000|color);
        }
        g.fill(x-1,y-2,x+1,y,0x88ffffff);
    }
    private static void stud(GuiGraphics g,int x,int y) {
        g.fill(x-2,y-1,x+3,y+2,INK); g.fill(x-1,y-2,x+2,y+3,INK);
        g.fill(x-1,y-1,x+2,y+2,BRASS); g.fill(x-1,y-1,x,y,IVORY);
        g.fill(x+1,y,x+2,y+2,EDGE);
    }
    private static final class Tile extends Button {
        private final ResourceLocation portrait;
        Tile(int x,int y,int w,int h,String caption,Runnable action,ResourceLocation portrait) {
            super(x,y,w,h,Component.literal(caption),b->action.run(),DEFAULT_NARRATION);
            this.portrait=portrait;
            if(Minecraft.getInstance().font.width(caption)>w-10-(portrait==null || h>=70?0:h)) setTooltip(Tooltip.create(getMessage()));
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float delta) {
            boolean selected=getMessage().getString().startsWith("◆"), hot=isHoveredOrFocused() && active;
            int x=getX(),y=getY(),w=getWidth(),h=getHeight();
            boolean danger=getMessage().getString().startsWith(tr("qiying.ai.delete")) || getMessage().getString().equals(tr("qiying.dialog.confirm_delete")) || getMessage().getString().equals(tr("qiying.journal.confirm_abandon")) || getMessage().getString().equals(tr("qiying.journal.abandon"));
            int border=hot || selected?0xff43221a:active?0xff704421:0xff997b53;
            int upper=hot?0xffa34d31:selected?0xff376453:active?0xfff5d99b:0xffd2b991;
            int lower=hot?0xff702b23:selected?0xff193e37:active?0xffd5a766:0xffbca079;
            g.fill(x+2,y+2,x+w-1,y+h+1,0x6632180e);
            g.fill(x+2,y,x+w-2,y+h,border); g.fill(x,y+2,x+w,y+h-2,border);
            g.fillGradient(x+1,y+1,x+w-1,y+h-1,upper,lower);
            g.fill(x+2,y+1,x+w-2,y+2,selected||hot?BRASS:0xffffebb8);
            g.fill(x+2,y+h-3,x+w-2,y+h-1,0x4d401713);
            if(w>65 && (hot||selected)) {stud(g,x+4,y+h/2);stud(g,x+w-5,y+h/2);}
            if(portrait!=null) {
                boolean stacked=h>=70;
                int size=stacked?Math.min(h-28,66):Math.min(h-6,36);
                int left=stacked?x+(w-size)/2:x+6, top=stacked?y+(h-size-15)/2:y+(h-size)/2;
                g.fill(left-1,top-1,left+size+1,top+size+1,INK);
                g.blit(portrait,left,top,size,size,0f,0f,48,48,48,48);
                if(stacked) { y+=size+5;h-=size+5; } else { x+=size+7; w-=size+7; }
            }
            var f=Minecraft.getInstance().font;
            String label=getMessage().getString().replaceFirst("^◆ *","");
            int pad=(hot||selected)&&w>65?16:8;
            int color=!active?0xff715638:hot||selected?IVORY:danger?0xff8e221b:TEXT;
            if(f.width(label)>w-pad) fit(g,label,x+pad/2,y+(h-8)/2,w-pad,color);
            else center(g,label,x+w/2,y+(h-8)/2,color);
        }
    }
    static Button button(int x,int y,int w,int h,String caption,Runnable action) { return new Tile(x,y,w,h,caption,action,null); }
    static Button portrait(int x,int y,int w,int h,String caption,Runnable action,ResourceLocation icon) {
        return new Tile(x,y,w,h,caption,action,icon);
    }
    static EditBox input(int x,int y,int w,int h,String label) {
        var box=new EditBox(Minecraft.getInstance().font,x,y,w,h,Component.literal(label)) {
            @Override public void renderWidget(GuiGraphics g,int mx,int my,float delta) {
                super.renderWidget(g,mx,my,delta);
                g.renderOutline(getX(),getY(),getWidth(),getHeight(),isFocused()?BRASS:EDGE);
            }
        };
        box.setTextColor(IVORY);
        return box;
    }
    static MultiLineEditBox prose(int x,int y,int w,int h,String label) {
        return new MultiLineEditBox(Minecraft.getInstance().font,x,y,w,h,Component.literal(label),Component.literal(label)) {
            @Override protected void renderBackground(GuiGraphics g) {
                g.fill(getX(),getY(),getX()+getWidth(),getY()+getHeight(),INK);
                g.renderOutline(getX(),getY(),getWidth(),getHeight(),isFocused()?BRASS:EDGE);
            }
        };
    }
    private static void paper(GuiGraphics g,int x,int y,int w,int h) {
        var id=QiyingNpc.id("textures/gui/parchment.png");
        for(int i=0;i<w;i+=256) for(int j=0;j<h;j+=256)
            g.blit(id,x+i,y+j,0,0,Math.min(256,w-i),Math.min(256,h-j),256,256);
        g.fillGradient(x,y,x+w,y+Math.min(h/2,24),0x446e3913,0x006e3913);
        g.fillGradient(x,y+h-Math.min(h/2,24),x+w,y+h,0x006e3913,0x486e3913);
    }
    static void panel(GuiGraphics g,int x,int y,int w,int h) {
        paper(g,x,y,w,h);
        g.renderOutline(x,y,w,h,EDGE);
        g.renderOutline(x+1,y+1,w-2,h-2,0x88ffeebb);
        for(int i:new int[]{x+2,x+w-3}) for(int j:new int[]{y+2,y+h-3}) {
            g.fill(i-1,j-1,i+2,j+2,EDGE); g.fill(i,j,i+1,j+1,BRASS);
        }
    }
    static void section(GuiGraphics g,int x,int y,int w,String title) {
        fit(g,title,x+9,y+7,w-18,GOLD);
        g.fill(x+7,y+19,x+w-7,y+20,0x9989572d);
        g.fill(x+7,y+20,x+w-7,y+21,0x99ffecb6);
    }
    static void frame(GuiGraphics g,int x,int y,int w,int h) {
        g.fill(x-2,y+3,x+w+3,y+h+4,0x880e0907);
        g.fill(x,y,x+w,y+h,INK);
        g.renderOutline(x+1,y+1,w-2,h-2,BRASS);
        paper(g,x+3,y+3,w-6,h-6);
        for(int i:new int[]{x+1,x+w-2}) for(int j:new int[]{y+1,y+h-2}) stud(g,i,j);
    }
    static void desk(GuiGraphics g,int w,int h) {
        g.fillGradient(0,0,w,h,0xff452b1f,0xff211812);
        for(int y=0;y<h;y+=29) {
            g.fill(0,y,w,y+2,0xff241712); g.fill(0,y+2,w,y+3,0xff66412a);
            for(int j=0;j<9;j++) {
                int l=(j*131+y*17)%w;
                g.fill(l,y+j*3+3,l+48+(j*73)%117,y+j*3+4,0x22200f09);
            }
        }
        g.fillGradient(0,0,w,h,0x1a120c06,0x660f0a05);
    }
}
