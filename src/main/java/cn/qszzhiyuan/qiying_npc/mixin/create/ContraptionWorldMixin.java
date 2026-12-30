package cn.qszzhiyuan.qiying_npc.mixin.create;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.ContraptionWorld;
import org.spongepowered.asm.mixin.*;

@Mixin(value=ContraptionWorld.class,remap=false)
abstract class ContraptionWorldMixin implements BlockDisguises.Carrier {
    @Shadow @Final Contraption contraption;
    @Override public BlockDisguises qiyingNpc$disguises() { return BlockDisguises.of(contraption); }
}
