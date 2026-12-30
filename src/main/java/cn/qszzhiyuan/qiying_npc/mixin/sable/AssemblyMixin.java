package cn.qszzhiyuan.qiying_npc.mixin.sable;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=SubLevelAssemblyHelper.class,remap=false)
abstract class AssemblyMixin {
    // Sable uses this same move for assembly, split, dimension transfer and disassembly.
    @WrapOperation(method="moveBlocks",at=@At(value="INVOKE",ordinal=0,
        target="Lnet/minecraft/world/level/chunk/LevelChunk;setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"))
    private static BlockState qiyingNpc$move(LevelChunk chunk, BlockPos to, BlockState state, boolean moving,
            Operation<BlockState> place, @Local(argsOnly=true) ServerLevel level,
            @Local(argsOnly=true) AssemblyTransform transform, @Local(name="block") BlockPos from) {
        var entry = BlockDisguises.entry(level,from);
        var previous = place.call(chunk,to,state,moving);
        if (previous != null && !state.isAir() && chunk.getBlockState(to).is(state.getBlock())) {
            var target = transform.getLevel();
            if (entry != null) {
                var moved = entry.moved(state.getBlock(),transform::apply);
                BlockDisguises.set(target,to,moved.skin(),moved.muted(),moved.collision());
            } else if (BlockDisguises.hasAny(chunk)) BlockDisguises.set(target,to,null,false,false);
        }
        return previous;
    }
}
