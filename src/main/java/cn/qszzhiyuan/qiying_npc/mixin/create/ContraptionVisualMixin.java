package cn.qszzhiyuan.qiying_npc.mixin.create;

import cn.qszzhiyuan.qiying_npc.*;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ClientContraption;
import com.simibubi.create.content.contraptions.render.ContraptionVisual;
import java.util.List;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.apache.commons.lang3.tuple.MutablePair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=ContraptionVisual.class,remap=false)
abstract class ContraptionVisualMixin {
    @ModifyArg(method="setupStructure",index=0,at=@At(value="INVOKE",
        target="Ldev/engine_room/flywheel/lib/model/baked/BlockModelBuilder;<init>(Lnet/minecraft/world/level/BlockAndTintGetter;Ljava/lang/Iterable;)V"))
    private BlockAndTintGetter qiyingNpc$view(BlockAndTintGetter world, @Local(argsOnly=true) ClientContraption client) {
        var structure = ((CreateDisguiseClient.StructureView)client).qiyingNpc$structure();
        return BlockDisguises.of(structure).empty() ? world : new CreateDisguiseClient.VisualWorld(world,structure);
    }

    @ModifyExpressionValue(method="setupChildren",at=@At(value="INVOKE",
        target="Lcom/simibubi/create/content/contraptions/Contraption;getActors()Ljava/util/List;"))
    private List<MutablePair<StructureBlockInfo,MovementContext>> qiyingNpc$actors(
            List<MutablePair<StructureBlockInfo,MovementContext>> actors, @Local(argsOnly=true) Contraption structure) {
        return CreateDisguiseClient.visibleActors(structure,actors);
    }
}
