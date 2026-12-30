package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSection",remap=false)
abstract class DisguiseSodiumMixin {
    // Sodium may share its cached palette between rebuilds. Give only affected sections a private copy.
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="<init>",require=0,
        at=@At(value="INVOKE",target="Lnet/minecraft/world/level/chunk/LevelChunkSection;getStates()Lnet/minecraft/world/level/chunk/PalettedContainer;"))
    private PalettedContainer<BlockState> qiyingNpc$visualStates(PalettedContainer<BlockState> original,
            Level level, LevelChunk chunk, LevelChunkSection section, SectionPos pos) {
        if (!BlockDisguises.hasAny(chunk)) return original;
        var copy = original.copy();
        BlockDisguises.applyToCopy(chunk,pos.y(),copy);
        return copy;
    }
}
