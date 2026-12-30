package cn.qszzhiyuan.qiying_npc.mixin.sable;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=ServerLevelPlot.class,remap=false)
abstract class PlotMixin {
    // Plot ids may change on load. Keep a per-chunk local copy independent of world chunk attachments.
    @Inject(method="save",at=@At(value="INVOKE",
        target="Ldev/ryanhcode/sable/platform/SablePlotPlatform;writeChunkAttachments(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/LevelChunk;)V"))
    private void qiyingNpc$save(CallbackInfoReturnable<CompoundTag> ci,
            @Local LevelChunk chunk, @Local(name="chunkTag") CompoundTag chunkTag) {
        BlockDisguises.savePlot(chunk,chunkTag);
    }

    @Inject(method="load",at=@At(value="INVOKE",shift=At.Shift.AFTER,
        target="Ldev/ryanhcode/sable/platform/SablePlotPlatform;readChunkAttachments(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/level/chunk/LevelChunk;)V"))
    private void qiyingNpc$load(CompoundTag tag, CallbackInfo ci,
            @Local LevelChunk chunk, @Local(name="chunkTag") CompoundTag chunkTag) {
        BlockDisguises.loadPlot(chunk,chunkTag);
    }
}
