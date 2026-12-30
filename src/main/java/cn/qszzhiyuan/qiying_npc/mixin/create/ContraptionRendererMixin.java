package cn.qszzhiyuan.qiying_npc.mixin.create;

import cn.qszzhiyuan.qiying_npc.CreateDisguiseClient;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionEntityRenderer;
import java.util.List;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.apache.commons.lang3.tuple.MutablePair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=ContraptionEntityRenderer.class,remap=false)
abstract class ContraptionRendererMixin {
    @ModifyExpressionValue(method="buildStructureBuffer",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;getBlockModel(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/client/resources/model/BakedModel;"))
    private static BakedModel qiyingNpc$texture(BakedModel model, @Local(argsOnly=true) Contraption structure, @Local BlockPos pos) {
        return CreateDisguiseClient.texture(structure,pos,model);
    }

    @ModifyExpressionValue(method="renderActors",at=@At(value="INVOKE",
        target="Lcom/simibubi/create/content/contraptions/Contraption;getActors()Ljava/util/List;"))
    private static List<MutablePair<StructureBlockInfo,MovementContext>> qiyingNpc$actors(
            List<MutablePair<StructureBlockInfo,MovementContext>> actors, @Local(argsOnly=true) Contraption structure) {
        return CreateDisguiseClient.visibleActors(structure,actors);
    }
}
