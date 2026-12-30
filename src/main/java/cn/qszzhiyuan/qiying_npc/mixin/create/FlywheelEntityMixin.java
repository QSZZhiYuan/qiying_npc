package cn.qszzhiyuan.qiying_npc.mixin.create;

import cn.qszzhiyuan.qiying_npc.DisguiseClient;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets="dev.engine_room.flywheel.impl.visualization.storage.BlockEntityStorage",remap=false)
abstract class FlywheelEntityMixin {
    @Inject(method="willAccept(Lnet/minecraft/world/level/block/entity/BlockEntity;)Z",at=@At("HEAD"),cancellable=true)
    private void qiyingNpc$hide(BlockEntity entity, CallbackInfoReturnable<Boolean> ci) {
        if (DisguiseClient.masked(entity.getLevel(),entity.getBlockPos())) ci.setReturnValue(false);
    }
}
