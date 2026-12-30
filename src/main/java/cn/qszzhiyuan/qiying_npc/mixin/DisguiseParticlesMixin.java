package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.DisguiseClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
abstract class DisguiseParticlesMixin {
    @Shadow protected ClientLevel level;

    @Inject(method="addBlockHitEffects",at=@At("HEAD"),cancellable=true)
    private void qiyingNpc$maskHit(BlockPos pos, BlockHitResult hit, CallbackInfo ci) {
        if (DisguiseClient.masked(level,pos)) ci.cancel();
    }

    @Inject(method="destroy",at=@At("HEAD"),cancellable=true)
    private void qiyingNpc$maskDebris(BlockPos pos, BlockState state, CallbackInfo ci) {
        if (DisguiseClient.masked(level,pos)) ci.cancel();
    }
}
