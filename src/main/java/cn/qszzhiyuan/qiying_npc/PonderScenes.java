package cn.qszzhiyuan.qiying_npc;

import com.mojang.logging.LogUtils;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.createmod.catnip.gui.ScreenOpener;
import net.createmod.ponder.api.registration.StoryBoardEntry;
import net.createmod.ponder.foundation.PonderIndex;
import net.createmod.ponder.foundation.registration.PonderLocalization;
import net.createmod.ponder.foundation.registration.PonderSceneRegistry;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;

/** Client only, after checking for Create and Ponder. */
final class PonderScenes {
    record Scene(String item, String id, String title) {
        String key() { return item + "|" + id; }
    }

    // Ponder replaces the entries on index reload. Never retain their worlds or instructions.
    private static final Map<StoryBoardEntry, Optional<Scene>> cache = new WeakHashMap<>();
    private static Language language;

    private static Optional<Scene> describe(StoryBoardEntry entry) {
        if (language != Language.getInstance()) {
            language = Language.getInstance();
            cache.clear();
        }
        return cache.computeIfAbsent(entry, board -> {
            try {
                // Same world-free compilation as Ponder's language generator. A schematic
                // can be shared by multiple chapters, so its path is not a scene ID.
                var text = new PonderLocalization();
                var scene = PonderSceneRegistry.compileScene(text, board, null);
                var id = scene.getId();
                String title = scene.getTitle();
                if (title == null || title.isBlank() || title.endsWith(".header"))
                    title = text.specific.getOrDefault(id, Map.of()).getOrDefault("header", id.toString());
                return Optional.of(new Scene(board.getComponent().toString(), id.toString(), title));
            } catch (RuntimeException | LinkageError ex) {
                LogUtils.getLogger().warn("Skipping Ponder scene for {}", board.getComponent(), ex);
                return Optional.empty();
            }
        });
    }

    static List<Scene> list() {
        return PonderIndex.getSceneAccess().getRegisteredEntries().stream()
            .filter(e -> BuiltInRegistries.ITEM.containsKey(e.getKey()))
            .flatMap(e -> describe(e.getValue()).stream())
            .distinct().sorted(Comparator.comparing(Scene::item)).toList();
    }

    static String title(String key) {
        if (!PonderTriggers.validScene(key)) return "";
        var item = ResourceLocation.parse(key.substring(0, key.indexOf('|')));
        for (var entry : PonderIndex.getSceneAccess().getRegisteredEntries()) {
            if (!entry.getKey().equals(item)) continue;
            var scene = describe(entry.getValue()).filter(value -> value.key().equals(key));
            if (scene.isPresent()) return scene.get().title();
        }
        return "";
    }

    static Screen open(String binding) {
        var scenes = compile(binding);
        if (scenes.isEmpty()) return null;
        var parent = Minecraft.getInstance().screen;
        var screen = new PonderUI(scenes) {
            @Override public void onClose() {
                if (parent instanceof PonderScreen && minecraft.level != null) {
                    ScreenOpener.clearStack();
                    minecraft.setScreen(parent);
                } else super.onClose();
            }
        };
        ScreenOpener.open(screen);
        return screen;
    }

    static List<net.createmod.ponder.foundation.PonderScene> compile(String binding) {
        if (Minecraft.getInstance().level == null || !PonderTriggers.validScene(binding)) return List.of();
        String item = binding.substring(0, binding.indexOf('|'));
        String id = binding.substring(binding.indexOf('|') + 1);
        var key = ResourceLocation.parse(item);
        if (!BuiltInRegistries.ITEM.containsKey(key)) return List.of();
        try {
            var registry = PonderIndex.getSceneAccess();
            for (var entry : registry.getRegisteredEntries()) {
                if (!entry.getKey().equals(key)) continue;
                var board = entry.getValue();
                if (describe(board).filter(s -> s.id().equals(id)).isEmpty()) continue;
                var scenes = registry.compile(List.of(board));
                if (scenes.size() != 1 || !scenes.getFirst().getId().toString().equals(id)) return List.of();
                return scenes;
            }
        } catch (RuntimeException | LinkageError ex) {
            LogUtils.getLogger().warn("Cannot open Ponder scene {} for {}", id, item, ex);
        }
        return List.of();
    }
}
