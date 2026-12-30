package cn.qszzhiyuan.qiying_npc.mixin;

import cn.qszzhiyuan.qiying_npc.DisguiseSound;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.*;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundEngine.class)
abstract class DisguiseSoundMixin {
    @Shadow @Final private Map<SoundInstance,ChannelAccess.ChannelHandle> instanceToChannel;
    @Shadow protected abstract float calculateVolume(SoundInstance sound);
    @Unique private final Set<SoundInstance> qiyingNpc$quiet = new HashSet<>();

    @ModifyExpressionValue(method="play",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"))
    private float qiyingNpc$initial(float volume, SoundInstance sound) {
        if (!DisguiseSound.silent(sound)) return volume;
        if (!(sound instanceof TickableSoundInstance) && (sound.canStartSilent() || sound.isLooping()))
            qiyingNpc$quiet.add(sound);
        return 0;
    }

    @ModifyExpressionValue(method="play",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/resources/sounds/SoundInstance;canStartSilent()Z"))
    private boolean qiyingNpc$keepLoop(boolean allowed, SoundInstance sound) {
        return allowed || ((sound.isLooping() || sound instanceof TickableSoundInstance) && DisguiseSound.silent(sound));
    }

    @ModifyExpressionValue(method="tickNonPaused",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F"))
    private float qiyingNpc$moving(float volume, @Local TickableSoundInstance sound) {
        return DisguiseSound.silent(sound) ? 0 : volume;
    }

    // Static and streaming channels do not get a volume update when the listener crosses a boundary.
    @Inject(method="tickNonPaused",at=@At("TAIL"))
    private void qiyingNpc$refresh(CallbackInfo ci) {
        qiyingNpc$quiet.retainAll(instanceToChannel.keySet());
        instanceToChannel.forEach((sound,handle) -> {
            if (sound instanceof TickableSoundInstance) return;
            boolean mute = DisguiseSound.silent(sound);
            if (mute ? qiyingNpc$quiet.add(sound) : qiyingNpc$quiet.remove(sound)) {
                float volume = mute ? 0 : calculateVolume(sound);
                handle.execute(channel -> channel.setVolume(volume));
            }
        });
    }

    @Inject(method="updateCategoryVolume",at=@At("TAIL"))
    private void qiyingNpc$sliders(CallbackInfo ci) {
        instanceToChannel.forEach((sound,handle) -> {
            if (DisguiseSound.silent(sound)) handle.execute(channel -> channel.setVolume(0));
        });
    }

    @Inject(method="stopAll",at=@At("TAIL"))
    private void qiyingNpc$clear(CallbackInfo ci) { qiyingNpc$quiet.clear(); }
}
