package cn.qszzhiyuan.qiying_npc;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FastColor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

@EventBusSubscriber(modid=QiyingNpc.MOD_ID,value=Dist.CLIENT)
final class GuideArrow {
    // Local +Z is the tip. Keep a stable roll even when looking straight up or down the shaft.
    record Aim(float yaw,float pitch,double height) {
        Matrix4f orient(Matrix4f matrix) {return matrix.rotateY(yaw).rotateX(-pitch);}
    }
    static Aim aim(GuideTool.Trail trail,Vec3 feet,float viewYaw) {
        if(!trail.arrow() || trail.points().isEmpty()) return null;
        var end=trail.points().getLast();
        return aim(trail,feet,viewYaw,new Vec3(end.x(),end.y(),end.z()));
    }
    private static Aim aim(GuideTool.Trail trail,Vec3 feet,float viewYaw,Vec3 destination) {
        if(destination==null) return null;
        double x=destination.x-feet.x,y=destination.y-feet.y,z=destination.z-feet.z;
        if(x*x+y*y+z*z<=trail.hideWithin()*trail.hideWithin()) return null;
        double horizontal=Math.hypot(x,z);
        float yaw=horizontal<1e-6?-viewYaw:(float)Math.atan2(x,z);
        return new Aim(yaw,(float)Math.atan2(y,horizontal),y);
    }

    static Vec3 frontOffset(float playerYaw,boolean firstPerson) {
        // Only the player's horizontal facing controls the anchor, never the target or F5 camera.
        return Vec3.directionFromRotation(0,playerYaw).scale(firstPerson?.8:1.25);
    }
    private record Pointer(Aim aim,Vec3 center,float scale,int color,boolean inset) {}
    private static Pointer pointer(Minecraft mc,Camera camera,float partial) {
        var trail=GuideScreen.arrow(mc);
        if(trail==null || camera.getEntity()!=mc.player) return null;
        var feet=mc.player.getPosition(partial);
        float viewYaw=(float)Math.toRadians(camera.getYRot());
        var end=trail.points().getLast();
        var aim=end.anchor()!=null && end.anchor().moving()?aim(trail,feet,viewYaw,BlockRef.create()?CreateTargetClient.waypoint(end,partial,false):null)
            :aim(trail,feet,viewYaw);
        if(aim==null) return null;
        boolean first=mc.options.getCameraType().isFirstPerson();
        float scale=trail.size().scale*(first?.55f:1);
        double lift=.16+.54*scale*Math.abs(Math.sin(aim.pitch))+.025*Math.sin((mc.player.tickCount+partial)*.15);
        Vec3 center=feet.subtract(camera.getPosition()).add(frontOffset(mc.player.getViewYRot(partial),first)).add(0,lift,0);
        // When the feet are out of view, move the same mesh to the HUD instead of drawing it twice.
        boolean inset=first && center.normalize().dot(new Vec3(camera.getLookVector()))
            <Math.cos(Math.toRadians(mc.options.fov().get()*.34));
        return new Pointer(aim,center,inset?trail.size().scale:scale,trail.color(),inset);
    }

    @SubscribeEvent public static void world(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc=Minecraft.getInstance();
        var p=pointer(mc,event.getCamera(),event.getPartialTick().getGameTimeDeltaPartialTick(false));
        if(p==null || p.inset) return;
        var matrix=new Matrix4f(event.getPoseStack().last().pose());
        // Scale position and mesh together about the camera: same projection, clear of the player's back.
        if(mc.options.getCameraType()==CameraType.THIRD_PERSON_BACK) matrix.scale(.5f);
        matrix.translate((float)p.center.x,(float)p.center.y,(float)p.center.z).scale(p.scale);
        draw(mc.renderBuffers().bufferSource().getBuffer(RenderType.debugQuads()),p.aim.orient(matrix),p.color);
    }

    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) {
        var mc=Minecraft.getInstance();
        if(mc.screen!=null || !mc.options.getCameraType().isFirstPerson()) return;
        var camera=mc.gameRenderer.getMainCamera();
        var p=pointer(mc,camera,event.getPartialTick().getGameTimeDeltaPartialTick(false));
        if(p==null || !p.inset) return;
        var g=event.getGuiGraphics();
        int x=g.guiWidth()/2,y=g.guiHeight()-73;
        if(QuestBlockClient.progress()>=0) y=Math.max(y,g.guiHeight()/2+54);
        float pixels=30*p.scale;
        // Do not let a steep descent ahead project as "turn back" in the overhead view.
        float tilt=Math.abs(p.aim.pitch)>1.48f?p.aim.pitch:p.aim.pitch*.3f;
        var matrix=new Matrix4f(g.pose().last().pose()).translate(x,y,100).scale(-pixels)
            .rotateX(-.88f).rotateY((float)Math.toRadians(camera.getYRot())+p.aim.yaw).rotateX(-tilt);
        var buffers=g.bufferSource();
        draw(buffers.getBuffer(RenderType.debugQuads()),matrix,p.color);
        buffers.endBatch(RenderType.debugQuads());
        if(Math.abs(p.aim.height)>=1) {
            String height=(p.aim.height>0?"↑ ":"↓ ")+Math.round(Math.abs(p.aim.height));
            g.drawString(mc.font,height,x+(int)(pixels*.6f)+2,y-4,0xff000000|p.color);
        }
    }

    // Two mirrored halves, each with a raised ridge, bright bevel and dark outer edge.
    private static final float[] X={0,.34f,.11f,.11f,0}, Z={.54f,-.09f,0,-.46f,-.40f};
    private static void draw(VertexConsumer out,Matrix4f pose,int rgb) {
        int base=0xff000000|rgb;
        int rim=FastColor.ARGB32.lerp(.67f,base,0xff271524);
        int bevel=FastColor.ARGB32.lerp(.60f,base,0xffffffff);
        int shade=FastColor.ARGB32.lerp(.30f,base,0xff391723);
        for(int side=-1;side<=1;side+=2) {
            for(int i=0;i<4;i++) {
                float ax=side*X[i],az=Z[i],bx=side*X[i+1],bz=Z[i+1];
                out.addVertex(pose,ax,-.04f,az).setColor(rim);
                out.addVertex(pose,bx,-.04f,bz).setColor(rim);
                out.addVertex(pose,bx,.04f,bz).setColor(rim);
                out.addVertex(pose,ax,.04f,az).setColor(rim);
                for(int face=-1;face<=1;face+=2) {
                    float outer=face*.04f,inner=face*.077f,ridge=face*.135f;
                    out.addVertex(pose,ax,outer,az).setColor(rim);
                    out.addVertex(pose,bx,outer,bz).setColor(rim);
                    out.addVertex(pose,bx*.80f,inner,bz*.87f).setColor(bevel);
                    out.addVertex(pose,ax*.80f,inner,az*.87f).setColor(bevel);
                    if(i==1 || i==3) continue;
                    int tint=side==face?base:shade;
                    out.addVertex(pose,ax*.80f,inner,az*.87f).setColor(tint);
                    out.addVertex(pose,bx*.80f,inner,bz*.87f).setColor(tint);
                    out.addVertex(pose,side*X[i+2]*.80f,inner,Z[i+2]*.87f).setColor(tint);
                    out.addVertex(pose,0,ridge,0).setColor(side==face?bevel:base);
                }
            }
        }
    }
}
