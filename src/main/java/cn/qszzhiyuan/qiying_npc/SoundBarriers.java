package cn.qszzhiyuan.qiying_npc;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** One spatial index serves the sound engine and the editing overlay. Tracing never loads chunks. */
final class SoundBarriers {
    private final Long2ObjectOpenHashMap<Set<BlockPos>> chunks = new Long2ObjectOpenHashMap<>();

    void clear() { chunks.clear(); }
    void unload(ChunkPos chunk) { chunks.remove(chunk.toLong()); }
    boolean empty() { return chunks.isEmpty(); }
    Set<BlockPos> walls(ChunkPos chunk) { return chunks.getOrDefault(chunk.toLong(),Set.of()); }

    void set(BlockPos pos, boolean wall) {
        var key = ChunkPos.asLong(pos);
        if (wall) chunks.computeIfAbsent(key,k -> new HashSet<>()).add(pos.immutable());
        else {
            var group = chunks.get(key);
            if (group != null && group.remove(pos) && group.isEmpty()) chunks.remove(key);
        }
    }

    private static final Direction.Axis[] AXES = Direction.Axis.values();

    // The game's voxel traversal also visits cells touched only at a corner, and slightly
    // extends the ray at both ends. Require a nonzero length inside a panel in either direction.
    private static boolean crosses(BlockPos pos, Vec3 from, Vec3 to) {
        double enter = 0, exit = 1;
        for (var axis : AXES) {
            double start = from.get(axis), delta = to.get(axis) - start;
            int low = pos.get(axis);
            if (delta == 0) {
                if (start < low || start >= low+1) return false;
                continue;
            }
            double a = (low-start)/delta, b = (low+1-start)/delta;
            enter = Math.max(enter,Math.min(a,b));
            exit = Math.min(exit,Math.max(a,b));
            if (exit <= enter) return false;
        }
        return true;
    }

    boolean blocks(Vec3 source, Vec3 ear) {
        if (empty() || source.equals(ear)) return false;
        // Ordinary positional sounds cross only a few voxels. Keep sub-block coordinates for diagonal edges.
        if (source.distanceToSqr(ear) < 512*512)
            return BlockGetter.traverseBlocks(source,ear,chunks,(index,pos) -> {
                var group = index.get(ChunkPos.asLong(pos));
                return group != null && group.contains(pos) && crosses(pos,source,ear) ? Boolean.TRUE : null;
            },ignored -> false);

        // Distant or mod-provided coordinates can be millions of blocks away. Bound work by loaded barriers.
        for (var entry : chunks.long2ObjectEntrySet()) {
            var chunk = new ChunkPos(entry.getLongKey());
            if (Math.max(source.x,ear.x) < chunk.getMinBlockX() || Math.min(source.x,ear.x) >= chunk.getMinBlockX()+16
                    || Math.max(source.z,ear.z) < chunk.getMinBlockZ() || Math.min(source.z,ear.z) >= chunk.getMinBlockZ()+16) continue;
            for (var pos : entry.getValue()) if (crosses(pos,source,ear)) return true;
        }
        return false;
    }
}
