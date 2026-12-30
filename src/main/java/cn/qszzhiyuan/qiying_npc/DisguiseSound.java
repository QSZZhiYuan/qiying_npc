package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/** Client-side positional sound filtering. Never change a global sound category or an audio asset. */
public final class DisguiseSound {
    private static final SoundBarriers barriers = new SoundBarriers();
    private static final boolean SABLE = ModList.get().isLoaded("sable");
    private static final boolean CREATE = ModList.get().isLoaded("create");

    static void clear() {
        barriers.clear();
        if (CREATE) CreateDisguiseClient.clearWalls();
    }
    static void unload(ChunkPos chunk) { barriers.unload(chunk); }
    static Set<BlockPos> walls(ChunkPos chunk) { return barriers.walls(chunk); }

    public static void changed(LevelChunk chunk, BlockPos pos, boolean wall) {
        // Virtual render levels use local positions and must not create walls in the main world.
        if (chunk.getLevel() == Minecraft.getInstance().level) barriers.set(pos,wall);
    }

    public static void loaded(LevelChunk chunk) {
        if (chunk.getLevel() != Minecraft.getInstance().level) return;
        unload(chunk.getPos());
        var block = QiyingNpc.SOUNDPROOF.get();
        for (int i=0; i<chunk.getSectionsCount(); i++) {
            var section = chunk.getSection(i);
            if (section.hasOnlyAir() || !section.maybeHas(s -> s.is(block))) continue;
            int y0 = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y=0;y<16;y++) for (int z=0;z<16;z++) for (int x=0;x<16;x++)
                if (section.getBlockState(x,y,z).is(block)) barriers.set(chunk.getPos().getBlockAt(x,y0+y,z),true);
        }
    }

    static boolean blocked(ClientLevel level, Vec3 source, Vec3 listener, boolean blockSound) {
        if (blockSound) {
            var entry = BlockDisguises.entry(level,BlockPos.containing(source));
            if (entry != null && entry.muted()) return true;
        }
        return barriers.blocks(source,listener);
    }

    public static boolean silent(SoundInstance sound) {
        if (sound.isRelative()) return false;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.isSameThread()) return false;
        boolean block = sound.getSource() == SoundSource.BLOCKS || sound.getSource() == SoundSource.RECORDS;
        if (!block && barriers.empty() && !(CREATE && CreateDisguiseClient.hasWalls())) return false;
        var source = new Vec3(sound.getX(),sound.getY(),sound.getZ());
        var listener = mc.gameRenderer.getMainCamera().getPosition();
        if (SABLE) source = SableDisguiseClient.globalPosition(source);
        if (blocked(mc.level,source,listener,block)) return true;
        if (SABLE && SableDisguiseClient.silent(mc.level,sound,source,listener,block,!barriers.empty())) return true;
        return CREATE && CreateDisguiseClient.silent(mc.level,source,listener,block,mc.getTimer().getGameTimeDeltaPartialTick(false));
    }
}
