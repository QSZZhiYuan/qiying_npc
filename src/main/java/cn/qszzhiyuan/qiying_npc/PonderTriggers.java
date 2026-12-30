package cn.qszzhiyuan.qiying_npc;

import java.util.*;
import java.util.function.UnaryOperator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** World-owned bindings and per-player receipts. No client or optional mod classes here. */
final class PonderTriggers {
    static final int MAX_RADIUS = 128;
    static final String ENTITY_DIMENSION = "@entity";

    record Rule(UUID id, String dimension, BlockRef anchor, String target, int radius, String scene) {
        Rule {
            Objects.requireNonNull(id);
            Objects.requireNonNull(dimension);
            // Old bookmarks contained only a position. Never infer a block from a later occupant.
            target = Objects.requireNonNullElse(target, "");
            if (!validScene(scene)) scene = "";
            radius = anchor == null && !ENTITY_DIMENSION.equals(dimension) ? 0 : Math.clamp(radius, 1, MAX_RADIUS);
        }
        boolean entity() { return anchor == null && ENTITY_DIMENSION.equals(dimension); }
        boolean item() { return anchor == null && !entity(); }
        boolean active() {
            return !target.isEmpty() && !scene.isEmpty()
                && (entity() || item() == dimension.isEmpty());
        }
        boolean near(String dim, Vec3 player, String block, Vec3 center) {
            return !item() && dimension.equals(dim) && target.equals(block)
                && player.distanceToSqr(center) <= radius * radius;
        }
        Rule move(String dim, UnaryOperator<BlockRef> transform) {
            if (item() || entity() || !dimension.equals(dim)) return this;
            var next = transform.apply(anchor);
            return next.equals(anchor) ? this : new Rule(id, dimension, next, target, radius, scene);
        }
    }

    static boolean validScene(String scene) {
        if (scene == null || scene.length() > 512) return false;
        int i = scene.indexOf('|');
        return i > 0 && i < scene.length()-1 && validId(scene.substring(0, i)) && validId(scene.substring(i+1));
    }

    static boolean validId(String value) {
        if (value == null || value.length() > 256) return false;
        var id = ResourceLocation.tryParse(value);
        return id != null && !id.getPath().isEmpty() && id.toString().equals(value);
    }

    static final class Progress {
        final Set<UUID> shown = new HashSet<>();
        final Set<UUID> waiting = new LinkedHashSet<>();
        // If the player already met a condition at configuration time, wait for a fresh entry.
        final Set<UUID> occupied = new HashSet<>();

        boolean needsCheck(UUID id) { return !shown.contains(id) && !waiting.contains(id); }
        boolean observe(UUID id, boolean matches, boolean baseline) {
            if (!needsCheck(id)) return false;
            if (!matches) return occupied.remove(id);
            if (baseline) return occupied.add(id);
            return !occupied.contains(id) && waiting.add(id);
        }
        boolean opened(UUID id) {
            return waiting.remove(id) && shown.add(id);
        }
        void forget(UUID id) {
            shown.remove(id);
            waiting.remove(id);
            occupied.remove(id);
        }
        boolean empty() { return shown.isEmpty() && waiting.isEmpty() && occupied.isEmpty(); }
    }

    final Map<UUID, Rule> rules = new LinkedHashMap<>();
    private final Map<UUID, Progress> players = new HashMap<>();

    Progress progress(UUID player) { return players.computeIfAbsent(player, key -> new Progress()); }
    void remove(UUID id) {
        rules.remove(id);
        players.values().removeIf(progress -> { progress.forget(id); return progress.empty(); });
    }
    boolean move(String dimension, UnaryOperator<BlockRef> transform) {
        boolean changed = false;
        for (var entry : rules.entrySet()) {
            var moved = entry.getValue().move(dimension, transform);
            if (moved != entry.getValue()) {
                entry.setValue(moved);
                changed = true;
            }
        }
        return changed;
    }

    private static ListTag ids(Set<UUID> values) {
        var result = new ListTag();
        for (var id : values) result.add(NbtUtils.createUUID(id));
        return result;
    }
    private void readIds(CompoundTag tag, String key, Set<UUID> dest) {
        for (var value : tag.getList(key, Tag.TAG_INT_ARRAY)) {
            try {
                var id = NbtUtils.loadUUID(value);
                if (rules.containsKey(id)) dest.add(id);
            } catch (IllegalArgumentException ignored) {}
        }
    }
    void save(CompoundTag root) {
        var data = new CompoundTag();
        rules.forEach((id, rule) -> data.putString(id.toString(), NpcConfig.JSON.toJson(rule)));
        root.put("PonderRules", data);
        var records = new CompoundTag();
        players.forEach((player, progress) -> {
            if (progress.empty()) return;
            var tag = new CompoundTag();
            tag.put("Shown", ids(progress.shown));
            tag.put("Waiting", ids(progress.waiting));
            tag.put("Occupied", ids(progress.occupied));
            records.put(player.toString(), tag);
        });
        root.put("PonderPlayers", records);
    }
    void load(CompoundTag root) {
        rules.clear();
        players.clear();
        var data = root.getCompound("PonderRules");
        for (var key : data.getAllKeys()) {
            try {
                var id = UUID.fromString(key);
                var rule = NpcConfig.JSON.fromJson(data.getString(key), Rule.class);
                if (rule != null && id.equals(rule.id()) && rule.item() == rule.dimension().isEmpty())
                    rules.put(id, rule);
            } catch (RuntimeException ignored) {
                // One damaged optional binding must not prevent loading NPCs and quests.
            }
        }
        var records = root.getCompound("PonderPlayers");
        for (var key : records.getAllKeys()) {
            try {
                var tag = records.getCompound(key);
                var state = progress(UUID.fromString(key));
                readIds(tag, "Shown", state.shown);
                readIds(tag, "Waiting", state.waiting);
                readIds(tag, "Occupied", state.occupied);
                state.waiting.removeAll(state.shown);
            } catch (IllegalArgumentException ignored) {}
        }
    }
}
