package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;

import net.minecraft.world.phys.*;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

final class QuestBlockClient {
    private static final DustParticleOptions GOLD=new DustParticleOptions(new Vector3f(1f,.74f,.12f),.55f);
    private static final StringBuilder parts=new StringBuilder();
    private static QuestBlocks.Markers markers;
    private static QuestBlocks.Mark pressed;
    private static int duration;
    static void receive(String part) {
        if(!part.isEmpty()) {parts.append(part);return;}
        markers=NpcConfig.JSON.fromJson(parts.toString(),QuestBlocks.Markers.class);
        parts.setLength(0);
    }
    static void clear() {markers=null;pressed=null;parts.setLength(0);}
    private static boolean active(Minecraft mc) {
        return mc.player!=null && mc.level!=null && markers!=null && !mc.player.isSpectator()
            && mc.level.dimension().location().toString().equals(markers.dimension());
    }
    private static boolean matches(Minecraft mc,QuestBlocks.Mark m,BlockRef.Hit hit) {
        return hit!=null && hit.ref().equals(m.ref()) && hit.type().equals(m.target())
            && (m.held().isEmpty() || BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()).toString().equals(m.held()));
    }
    private static void send(int button) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("input",0,pressed.carrier()==null?NpcNetwork.EMPTY:pressed.carrier(),button,Long.toString(pressed.pos())));
    }
    static void input(InputEvent.InteractionKeyMappingTriggered e) {
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.level==null || mc.screen!=null || (!e.isAttack() && !e.isUseItem())) return;
        if(NpcEditorScreen.picking()) {
            e.setCanceled(true);e.setSwingHand(false);
            NpcEditorScreen.picked(mc,e.isAttack()?null:BlockRef.pick(mc.player));return;
        }
        var stack=mc.player.getItemInHand(e.getHand());
        if(stack.is(QiyingNpc.DISGUISE.get())) return;
        if(stack.is(QiyingNpc.GUIDE.get()) || stack.is(QiyingNpc.PONDER.get())) {
            if(e.isUseItem() && BlockRef.create()) {
                var hit=BlockRef.pick(mc.player);
                if(hit!=null && hit.ref().moving()) {
                    e.setCanceled(true);e.setSwingHand(false);
                    PacketDistributor.sendToServer(new NpcNetwork.ToServer("mobile",0,hit.ref().entity(),
                        e.getHand()==net.minecraft.world.InteractionHand.MAIN_HAND?0:1,Long.toString(hit.ref().pos())));
                }
            }
            return;
        }
        if(!active(mc) || markers.marks().isEmpty()) return;
        String key=e.isAttack()?"LEFT":"RIGHT";
        if(pressed!=null) {
            if(key.equals(pressed.button())) {e.setCanceled(true);e.setSwingHand(false);}
            return;
        }
        var hit=BlockRef.pick(mc.player);
        for(var m:markers.marks()) if(m.button().equals(key) && matches(mc,m,hit)
            && (pressed==null || m.ticks()>pressed.ticks())) pressed=m;
        if(pressed!=null) {
            duration=-1;
            e.setCanceled(true);send(e.isAttack()?1:2);return;
        }
    }
    static float progress() {
        return pressed!=null && pressed.bar() && pressed.ticks()>0 && duration>=0 && duration<=pressed.ticks()
            ?(float)duration/pressed.ticks():-1;
    }
    static void tick(Minecraft mc) {
        if(pressed!=null) {
            boolean left=pressed.button().equals("LEFT");
            if(!active(mc) || !markers.marks().contains(pressed) || mc.screen!=null || !(left?mc.options.keyAttack:mc.options.keyUse).isDown() || !matches(mc,pressed,BlockRef.pick(mc.player))) {
                if(mc.getConnection()!=null) send(0);
                pressed=null;
            } else {
                duration++;
                if(pressed.ticks()>0 && duration>0 && (duration%2==0 || duration==pressed.ticks())) send(left?3:4);
            }
        }
        if(!active(mc) || markers.marks().isEmpty() || mc.player.tickCount%5!=0) return;
        var positions=new HashSet<BlockRef>();
        var guide=GuideScreen.highlight(mc);
        if(guide!=null) positions.add(guide.highlighted());
        for(var mark:markers.marks()) if(mark.particles() && positions.add(mark.ref())) {
            if(mark.carrier()!=null) {
                var v=BlockRef.create()?CreateTargetClient.center(mark.ref(),1):null;
                if(v!=null) mc.level.addParticle(GOLD,true,v.x,v.y+.65,v.z,0,0,0);
                continue;
            }
            var pos=BlockPos.of(mark.pos());
            if(mc.level.hasChunkAt(pos) && pos.closerToCenterThan(mc.player.position(),48)) outline(mc,pos);
        }
    }
    // Three axes, four edges per axis. Leave the particle centers just outside solid faces.
    private static void outline(Minecraft mc,BlockPos p) {
        for(int side=0;side<4;side++) {
            double a=(side&1)*1.06-.03, b=(side>>1)*1.06-.03;
            for(int i=0;i<4;i++) {
                double t=i*.265-.03;
                dot(mc,p,t,a,b);dot(mc,p,a,t,b);dot(mc,p,a,b,t);
            }
        }
    }
    private static void dot(Minecraft mc,BlockPos p,double x,double y,double z) {
        mc.level.addParticle(GOLD,true,p.getX()+x,p.getY()+y,p.getZ()+z,0,0,0);
    }
}
