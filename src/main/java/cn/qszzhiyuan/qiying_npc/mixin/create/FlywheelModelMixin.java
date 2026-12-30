package cn.qszzhiyuan.qiying_npc.mixin.create;

import cn.qszzhiyuan.qiying_npc.CreateDisguiseClient;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets="dev.engine_room.flywheel.lib.model.baked.BakedModelBufferer",remap=false)
abstract class FlywheelModelMixin {
    @ModifyExpressionValue(method="bufferBlocks",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;getBlockModel(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/client/resources/model/BakedModel;"))
    private static BakedModel qiyingNpc$texture(BakedModel model, @Local(argsOnly=true) BlockAndTintGetter world, @Local BlockPos pos) {
        return world instanceof CreateDisguiseClient.VisualWorld visual ?
            CreateDisguiseClient.texture(visual.structure,pos,model) : model;
    }
}
