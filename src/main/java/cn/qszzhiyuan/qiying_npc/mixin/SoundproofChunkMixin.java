package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(LevelChunk.class)
abstract class SoundproofChunkMixin {
    @Inject(method="replaceWithPacketData",at=@At("TAIL"))
    private void qiyingNpc$index(CallbackInfo ci) {
        var chunk = (LevelChunk)(Object)this;
        if (chunk.getLevel().isClientSide) DisguiseSound.loaded(chunk);
    }

    @Inject(method="setBlockState",at=@At("RETURN"))
    private void qiyingNpc$update(BlockPos pos, BlockState state, boolean moved, CallbackInfoReturnable<BlockState> ci) {
        var chunk = (LevelChunk)(Object)this;
        if (!chunk.getLevel().isClientSide || ci.getReturnValue() == null) return;
        var block = QiyingNpc.SOUNDPROOF.get();
        if (state.is(block) || ci.getReturnValue().is(block)) DisguiseSound.changed(chunk,pos,chunk.getBlockState(pos).is(block));
    }
}
