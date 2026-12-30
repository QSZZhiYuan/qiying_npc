package cn.qszzhiyuan.qiying_npc;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.ContraptionHandler;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

final class CreateTargetClient {
    private static final Map<UUID,WeakReference<AbstractContraptionEntity>> cache=new WeakHashMap<>();
    private static AbstractContraptionEntity entity(BlockRef ref) {
        var level=Minecraft.getInstance().level;
        if(level==null) return null;
        var cached=cache.get(ref.entity());
        var e=cached==null?null:cached.get();
        if(e==null || e.level()!=level || !e.isAlive()) {
            e=null;
            for(var weak:ContraptionHandler.loadedContraptions.get(level).values()) {
                var c=weak.get();
                if(c==null || !c.isAlive() || c.level()!=level || !c.getUUID().equals(ref.entity())) continue;
                e=c;cache.put(c.getUUID(),weak);break;
            }
        }
        if(e==null || e.getContraption()==null || e.getContraption().isHiddenInPortal(ref.block())
            || !e.getContraption().getBlocks().containsKey(ref.block())) return null;
        return e;
    }
    static Vec3 center(BlockRef ref,float partial) {
        var e=entity(ref);
        return e==null?null:global(e,ref.block().getCenter(),partial);
    }
    private static Vec3 global(AbstractContraptionEntity e,Vec3 local,float partial) {
        return e.toGlobalVector(local,partial).add(e.getPosition(partial).subtract(e.position()));
    }
    static Vec3 waypoint(GuideTool.Step step,float partial,boolean particles) {
        var e=entity(step.anchor());
        if(e==null) return null;
        var pos=step.anchor().block();
        var local=step.position();
        // A goal copied by coordinate is at the block center. Lift only its particles to the local surface.
        if(particles && local.equals(pos.getCenter())) {
            var world=e.getContraption().getContraptionWorld();
            var shape=world.getBlockState(pos).getShape(world,pos);
            if(!shape.isEmpty()) local=local.add(0,shape.max(Direction.Axis.Y)-.5,0);
        }
        return global(e,local,partial);
    }
    static void highlight(RenderLevelStageEvent event,BlockRef ref,int color) {
        var e=entity(ref);
        if(e==null) return;
        var world=e.getContraption().getOrCreateClientContraptionLazy().getRenderLevel();
        var pose=event.getPoseStack();
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var origin=e.getPosition(partial).subtract(event.getCamera().getPosition());
        pose.pushPose();
        try {
            pose.translate(origin.x,origin.y,origin.z);
            e.applyLocalTransforms(pose,partial);
            var pos=ref.block();
            pose.translate(pos.getX(),pos.getY(),pos.getZ());
            GuideHighlight.draw(event,world,pos,world.getBlockState(pos),color);
        } finally {pose.popPose();}
    }
}
