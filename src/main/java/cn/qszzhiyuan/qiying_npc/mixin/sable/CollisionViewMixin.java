package cn.qszzhiyuan.qiying_npc.mixin.sable;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import dev.ryanhcode.sable.util.LevelAccelerator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

// The entity collision solver queries an accelerated BlockGetter rather than the normal level.
@Mixin(value=LevelAccelerator.class,remap=false)
abstract class CollisionViewMixin implements BlockDisguises.ChunkView {
    @Shadow public abstract LevelChunk getChunk(BlockPos pos);
    @Override public LevelChunk qiyingNpc$chunk(BlockPos pos) { return getChunk(pos); }
}
