package cn.qszzhiyuan.qiying_npc.mixin.create;

import cn.qszzhiyuan.qiying_npc.*;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.render.ClientContraption;
import com.simibubi.create.content.contraptions.render.ClientContraption.RenderedBlocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=ClientContraption.class,remap=false)
abstract class ClientContraptionMixin implements CreateDisguiseClient.StructureView {
    @Shadow @Final private Contraption contraption;
    @Override public Contraption qiyingNpc$structure() { return contraption; }

    @ModifyVariable(method="setupRenderLevelAndRenderedBlockEntities",at=@At("STORE"),ordinal=0)
    private StructureBlockInfo qiyingNpc$display(StructureBlockInfo info) {
        var skin = CreateDisguiseClient.skin(contraption,info.pos());
        // Never pass a real block entity's NBT to the visual substitute.
        return skin == null ? info : new StructureBlockInfo(info.pos(),skin.state(),null);
    }

    @ModifyReturnValue(method="getRenderedBlocks",at=@At("RETURN"))
    private RenderedBlocks qiyingNpc$render(RenderedBlocks original) {
        if (BlockDisguises.of(contraption).empty()) return original;
        return new RenderedBlocks(pos -> {
            var skin = CreateDisguiseClient.skin(contraption,pos);
            return skin == null ? original.lookup().apply(pos) : skin.state();
        },original.positions());
    }
}
