package cn.qszzhiyuan.qiying_npc;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.ContraptionHandler;
import java.util.*;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;

public final class CreateTargets {
    private static final Direction[] NEIGHBORS=Direction.values();

    static BlockRef.Hit resolve(ServerLevel level,BlockRef ref) {
        if(!(level.getEntity(ref.entity()) instanceof AbstractContraptionEntity entity) || !entity.isAlive()) return null;
        var c=entity.getContraption();
        if(c==null || c.isHiddenInPortal(ref.block())) return null;
        var info=c.getBlocks().get(ref.block());
        return info==null?null:new BlockRef.Hit(ref,info.state(),entity.toGlobalVector(ref.block().getCenter(),1));
    }

    static GuideTool.Step waypoint(ServerLevel level,BlockRef.Hit hit) {
        var ref=hit.ref();
        if(!(level.getEntity(ref.entity()) instanceof AbstractContraptionEntity e) || e.getContraption()==null) return null;
        var pos=ref.block();
        var local=e.toLocalVector(hit.location(),1);
        double x=Math.clamp(local.x-pos.getX(),.02,.98),z=Math.clamp(local.z-pos.getZ(),.02,.98);
        var shape=hit.state().getCollisionShape(e.getContraption().getContraptionWorld(),pos);
        double top=shape.max(Direction.Axis.Y,z,x);
        return new GuideTool.Step(pos.getX()+x,Double.isFinite(top)?pos.getY()+top:local.y,pos.getZ()+z,ref);
    }

    // Run the same short, terrain-clipped ray on both sides. The server never trusts a reported hit.
    static BlockRef.Hit pick(Player player,Vec3 end) {
        var start=player.getEyePosition();
        BlockRef.Hit nearest=null;
        double distance=start.distanceToSqr(end);
        var bounds=new AABB(start,end).inflate(1);
        // A long train or a bearing's arm may extend far beyond the chunk containing its entity.
        for(var weak:ContraptionHandler.loadedContraptions.get(player.level()).values()) {
            var e=weak.get();
            if(e==null || !e.isAlive() || e.level()!=player.level() || !e.getBoundingBox().intersects(bounds)) continue;
            var c=e.getContraption();
            if(c==null) continue;
            var from=e.toLocalVector(start,1);
            var to=e.toLocalVector(end,1);
            // Create shapes can protrude into adjacent cells. Clip each candidate once and keep the nearest hit.
            var candidates=new LinkedHashSet<BlockPos>();
            BlockGetter.traverseBlocks(from,to,candidates,(positions,cursor)->{
                positions.add(cursor.immutable());
                for(var face:NEIGHBORS) positions.add(cursor.relative(face));
                return null;
            },ignored->null);
            for(var pos:candidates) {
                var info=c.getBlocks().get(pos);
                if(info==null || c.isHiddenInPortal(pos)) continue;
                var clip=info.state().getShape(c.getContraptionWorld(),pos).clip(from,to,pos);
                if(clip==null) continue;
                var location=e.toGlobalVector(clip.getLocation(),1);
                double d=start.distanceToSqr(location);
                if(d>=distance) continue;
                nearest=new BlockRef.Hit(new BlockRef(e.getUUID(),pos.asLong()),info.state(),location);
                distance=d;
            }
        }
        return nearest;
    }

    public static void assembled(ServerLevel level,Contraption structure,BlockPos origin) {
        if(structure.entity==null) return;
        var id=structure.entity.getUUID();
        move(level,ref->{
            if(ref.moving()) return ref;
            var local=ref.block().subtract(origin);
            if(!structure.getBlocks().containsKey(local) || !level.hasChunkAt(ref.block())) return ref;
            // Synthetic anchors (cart assemblers, piston bases) are not removed from the level.
            var remaining=level.getBlockState(ref.block());
            return remaining.isAir() || remaining.is(Blocks.WATER)?new BlockRef(id,local.asLong()):ref;
        },UnaryOperator.identity());
    }
    public static void placed(ServerLevel level,Contraption structure,Map<Long,BlockPos> positions) {
        placed(level,structure,positions,UnaryOperator.identity());
    }
    public static void placed(ServerLevel level,Contraption structure,Map<Long,BlockPos> positions,UnaryOperator<Vec3> rotate) {
        if(structure.entity==null || positions.isEmpty()) return;
        var id=structure.entity.getUUID();
        move(level,ref->{
            var dest=id.equals(ref.entity())?positions.get(ref.pos()):null;
            // Some blocks are immediately dropped after a vertical rotation.
            return dest==null || level.isEmptyBlock(dest)?ref:BlockRef.fixed(dest);
        },rotate);
    }
    private static void move(ServerLevel level,UnaryOperator<BlockRef> transform,UnaryOperator<Vec3> rotate) {
        var world=NpcWorld.of(level.getServer());
        var dim=level.dimension().location().toString();
        int revision=world.tasks.revision;
        boolean changed=false;
        for(var q:world.tasks.list()) for(var g:q.goals) {
            if(!g.block() || g.point==null || !dim.equals(g.point.dimension)) continue;
            var ref=g.point.ref();
            var next=transform.apply(ref);
            if(!next.equals(ref)) {g.point.bound=next;changed=true;}
        }
        if(changed) world.tasks.revision++;
        changed|=world.guides.move(dim,transform,rotate);
        GuideTool.moveDrafts(level.getServer(),dim,revision,world.tasks.revision,transform,rotate);
        changed|=world.ponders.move(dim,transform);
        PonderTool.moveDrafts(level.getServer(),dim,transform);
        if(changed) world.setDirty();
    }
}
