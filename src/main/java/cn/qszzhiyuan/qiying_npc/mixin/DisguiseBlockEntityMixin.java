package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.DisguiseClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
abstract class DisguiseBlockEntityMixin {
    @Inject(method="render",at=@At("HEAD"),cancellable=true)
    private void qiyingNpc$hideOriginal(BlockEntity entity, float partial, PoseStack pose,
                                        MultiBufferSource buffers, CallbackInfo ci) {
        if (DisguiseClient.masked(entity.getLevel(),entity.getBlockPos())) ci.cancel();
    }
}
