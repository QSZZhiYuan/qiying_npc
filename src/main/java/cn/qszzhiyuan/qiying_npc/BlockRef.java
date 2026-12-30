package cn.qszzhiyuan.qiying_npc;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.fml.ModList;

/** World coordinates when stationary; entity UUID and local coordinates when assembled. */
record BlockRef(UUID entity,long pos) {
    static boolean create() {return ModList.get()!=null && ModList.get().isLoaded("create");}
    static BlockRef fixed(BlockPos pos) {return new BlockRef(null,pos.asLong());}
    BlockPos block() {return BlockPos.of(pos);}
    boolean moving() {return entity!=null;}
    record Hit(BlockRef ref,BlockState state,Vec3 location) {
        String type() {return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();}
    }
    static Hit pick(Player p) {
        var hit=p.pick(p.blockInteractionRange(),1,false);
        if(create()) {
            var mobile=CreateTargets.pick(p,hit.getLocation());
            if(mobile!=null) return mobile;
        }
        if(hit instanceof BlockHitResult b && hit.getType()==HitResult.Type.BLOCK)
            return new Hit(fixed(b.getBlockPos()),p.level().getBlockState(b.getBlockPos()),b.getLocation());
        return null;
    }
    Hit resolve(ServerLevel level) {
        if(moving()) return create()?CreateTargets.resolve(level,this):null;
        var p=block();
        return level.hasChunkAt(p)?new Hit(this,level.getBlockState(p),p.getCenter()):null;
    }
}
