package cn.qszzhiyuan.qiying_npc;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Resolve a surface from collision boxes, including both halves of a stair. */
final class Ground {
    static double top(Level level,BlockPos pos,double x,double z,double radius) {
        double top=Double.NEGATIVE_INFINITY;
        if(!level.hasChunkAt(pos)) return top;
        var shape=level.getBlockState(pos).getCollisionShape(level,pos);
        for(var box:shape.toAabbs()) {
            if(x+radius<box.minX || x-radius>box.maxX || z+radius<box.minZ || z-radius>box.maxZ) continue;
            top=Math.max(top,pos.getY()+box.maxY);
        }
        return top;
    }
    static Vec3 home(Level level,BlockPos anchor) {
        // Old placements stored the air block above a carpet or slab. Respawns
        // and copies may instead record the partially occupied block itself.
        double y=top(level,anchor.below(),.5,.5,.299);
        double inside=top(level,anchor,.5,.5,.299);
        if(inside<anchor.getY()+1) y=Math.max(y,inside);
        if(!Double.isFinite(y)) y=anchor.getY();
        return new Vec3(anchor.getX()+.5,y,anchor.getZ()+.5);
    }
}
