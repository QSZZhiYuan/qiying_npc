package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import java.util.List;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="net.minecraft.client.renderer.chunk.RenderChunk")
abstract class DisguiseRenderChunkMixin {
    @Shadow @Final private List<PalettedContainer<BlockState>> sections;

    @Inject(method="<init>",at=@At("RETURN"))
    private void qiyingNpc$visualStates(LevelChunk chunk, CallbackInfo ci) {
        if (sections == null || !BlockDisguises.hasAny(chunk)) return;
        for (int i=0;i<sections.size();i++) {
            var copy = sections.get(i);
            if (copy != null) BlockDisguises.applyToCopy(chunk,chunk.getSectionYFromSectionIndex(i),copy);
        }
    }
}
