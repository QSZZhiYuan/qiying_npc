package cn.qszzhiyuan.qiying_npc;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sound.MovingSoundInstanceDelegate;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import java.util.function.Consumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

final class SableDisguiseClient {
    static DisguiseClient.Placement placement(BlockPos pos, float partial) {
        var sub = Sable.HELPER.getContainingClient(pos);
        if (sub == null) return null;
        var pose = sub.renderPose(partial);
        return new DisguiseClient.Placement(pose.transformPosition(Vec3.atLowerCornerOf(pos)),new Quaternionf(pose.orientation()));
    }

    static void nearby(ClientLevel level, Vec3 camera, Consumer<ChunkPos> visit) {
        for (var sub : Sable.HELPER.getAllIntersecting(level,new BoundingBox3d(new AABB(camera,camera).inflate(14)))) {
            var center = new ChunkPos(BlockPos.containing(sub.logicalPose().transformPositionInverse(camera)));
            for (int x=center.x-1;x<=center.x+1;x++) for (int z=center.z-1;z<=center.z+1;z++) visit.accept(new ChunkPos(x,z));
        }
    }

    static Vec3 globalPosition(Vec3 source) {
        var sub = Sable.HELPER.getContainingClient(source);
        return sub == null ? source : sub.renderPose().transformPosition(source);
    }

    static boolean silent(ClientLevel level, SoundInstance sound, Vec3 source, Vec3 listener, boolean block, boolean walls) {
        if (block && sound instanceof MovingSoundInstanceDelegate moving) {
            var raw = moving.instance;
            var pos = BlockPos.containing(raw.getX(),raw.getY(),raw.getZ());
            var entry = BlockDisguises.entry(level,pos);
            if (entry != null && entry.muted()) return true;
        }
        if (!block && !walls) return false;
        // The moving wall may be between two stationary points, with neither endpoint on the ship.
        var bounds = new BoundingBox3d(new AABB(source,walls ? listener : source).inflate(.5));
        for (var sub : Sable.HELPER.getAllIntersecting(level,bounds)) {
            if (!(sub instanceof ClientSubLevel client)) continue;
            var pose = client.renderPose();
            if (DisguiseSound.blocked(level,pose.transformPositionInverse(source),
                    pose.transformPositionInverse(listener),block)) return true;
        }
        return false;
    }
}
