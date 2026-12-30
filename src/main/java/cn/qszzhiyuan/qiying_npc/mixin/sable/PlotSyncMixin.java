package cn.qszzhiyuan.qiying_npc.mixin.sable;

import cn.qszzhiyuan.qiying_npc.BlockDisguises;
import dev.ryanhcode.sable.sublevel.plot.SubLevelPlayerChunkSender;
import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=SubLevelPlayerChunkSender.class,remap=false)
abstract class PlotSyncMixin {
    @Inject(method="sendChunk",at=@At("TAIL"))
    private static void qiyingNpc$send(Consumer<Packet<? super ClientGamePacketListener>> listener,
            LevelLightEngine lights, LevelChunk chunk, CallbackInfo ci) {
        var update = BlockDisguises.snapshot(chunk);
        if (update != null) listener.accept(new ClientboundCustomPayloadPacket(update));
    }
}
