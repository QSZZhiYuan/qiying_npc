package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.DisguiseClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class DisguiseEffectsMixin {
    @Inject(method="doAnimateTick",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/multiplayer/ClientLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
        ordinal=0),cancellable=true)
    private void qiyingNpc$hideParticles(int x, int y, int z, int radius, RandomSource random, Block marker,
                                        BlockPos.MutableBlockPos pos, CallbackInfo ci) {
        if (DisguiseClient.masked((ClientLevel)(Object)this,pos)) ci.cancel();
    }
}
