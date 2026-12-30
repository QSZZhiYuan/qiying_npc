package cn.qszzhiyuan.qiying_npc.mixin.sable;

import cn.qszzhiyuan.qiying_npc.DisguiseClient;
import dev.ryanhcode.sable.sublevel.plot.ClientLevelPlot;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=ClientLevelPlot.class,remap=false)
abstract class ClientPlotMixin {
    @Inject(method="onRemoveChunkHolder",at=@At("HEAD"))
    private void qiyingNpc$forget(LevelChunk chunk, CallbackInfo ci) {
        DisguiseClient.forget(chunk.getPos());
    }
}
