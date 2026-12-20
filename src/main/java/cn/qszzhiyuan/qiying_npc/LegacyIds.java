package cn.qszzhiyuan.qiying_npc;

import net.minecraft.resources.ResourceLocation;

/** 仅用于读取早期开发版存档中的实体、编辑器和资源路径。 */
final class LegacyIds {
    static final String NAMESPACE = "npc_geckolib_npc_geckoli";

    private LegacyIds() {}

    static void registerAliases() {
        QiyingNpc.ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath(NAMESPACE, "npc_editor"), QiyingNpc.EDITOR.getId());
        QiyingNpc.ENTITIES.addAlias(ResourceLocation.fromNamespaceAndPath(NAMESPACE, "npc"), QiyingNpc.NPC.getId());
    }

    static String migrate(String value) {
        if (value.startsWith(NAMESPACE + ":")) {
            return QiyingNpc.MOD_ID + value.substring(NAMESPACE.length());
        }
        return value;
    }
}
