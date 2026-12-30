package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class DisguiseCleanupMixin {
    // Only committed replacements reach this hook. Canceled break/place events must not remove a disguise.
    @Inject(method="onBlockStateChange",at=@At("TAIL"))
    private void qiyingNpc$clearDisguise(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        BlockDisguises.replaced((ServerLevel)(Object)this,pos,oldState,newState);
    }
}
