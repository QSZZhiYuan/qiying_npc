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
    private static boolean matches(Minecraft mc,QuestBlocks.Mark m) {
        return mc.hitResult instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK
            && hit.getBlockPos().asLong()==m.pos()
            && BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(hit.getBlockPos()).getBlock()).toString().equals(m.target())
            && (m.held().isEmpty() || BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem()).toString().equals(m.held()));
    }
    private static void send(int button) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer("input",0,NpcNetwork.EMPTY,button,Long.toString(pressed.pos())));
    }
    static void input(InputEvent.InteractionKeyMappingTriggered e) {
        var mc=Minecraft.getInstance();
        if(!active(mc) || mc.screen!=null || (!e.isAttack() && !e.isUseItem())) return;
        String key=e.isAttack()?"LEFT":"RIGHT";
        if(pressed!=null) {
            if(key.equals(pressed.button())) {e.setCanceled(true);e.setSwingHand(false);}
            return;
        }
        for(var m:markers.marks()) if(m.button().equals(key) && matches(mc,m)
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
            if(!active(mc) || !markers.marks().contains(pressed) || mc.screen!=null || !(left?mc.options.keyAttack:mc.options.keyUse).isDown() || !matches(mc,pressed)) {
                if(mc.getConnection()!=null) send(0);
                pressed=null;
            } else {
                duration++;
                if(pressed.ticks()>0 && duration>0 && (duration%2==0 || duration==pressed.ticks())) send(left?3:4);
            }
        }
        if(!active(mc) || markers.marks().isEmpty() || mc.player.tickCount%5!=0) return;
        var positions=new HashSet<Long>();
        for(var mark:markers.marks()) if(positions.add(mark.pos())) {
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
