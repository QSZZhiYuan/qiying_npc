package cn.qszzhiyuan.qiying_npc.mixin.sable;

import cn.qszzhiyuan.qiying_npc.DisguiseClient;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.render.dispatcher.VanillaSubLevelRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=VanillaSubLevelRenderDispatcher.class,remap=false)
abstract class SingleBlockMixin {
    // The one-block shortcut bypasses both section palettes and custom geometry.
    @ModifyReturnValue(method="isSingleBlock",at=@At("RETURN"))
    private static boolean qiyingNpc$useSection(boolean single, ClientSubLevel level) {
        if (!single) return false;
        var box = level.getPlot().getBoundingBox();
        return !DisguiseClient.masked(level.getLevel(),new BlockPos(box.minX(),box.minY(),box.minZ()));
    }
}
