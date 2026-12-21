package cn.qszzhiyuan.qiying_npc;

/** A preset fills the ordinary GeckoLib fields, so saves need no extra format. */
enum NpcPreset {
    MOON("月辉法师", "mage_moon"),
    SUN("日耀法师", "mage_sun"),
    VEIL("帷幕法师", "mage_veil"),
    SWORD("金发女剑士", "swordswoman"),
    OTTO("机械师 · 奥托", "mechanic_otto"),
    // Keep Marco's original resource paths for worlds saved before the role correction.
    MARCO("机械师 · 马可", "chef_marco"),
    DOCTOR("医生", "doctor"),
    CHEF("厨师", "chef"),
    ELDER("长耳精灵 · 长老", "grove_elder"),
    HERBALIST("长耳精灵 · 药师", "grove_herbalist"),
    RANGER("长耳精灵 · 游侠", "grove_ranger"),
    WARDEN("长耳精灵 · 守卫", "grove_warden");

    final String name, geometry, texture, animation, portrait;

    NpcPreset(String name, String file) {
        this.name = name;
        String prefix = QiyingNpc.MOD_ID + ":";
        portrait = "textures/gui/presets/" + file + ".png";
        geometry = prefix + "geo/presets/" + file + ".geo.json";
        texture = prefix + "textures/entity/presets/" + file + ".png";
        animation = prefix + "animations/presets/" + file + ".animation.json";
    }

    static NpcPreset find(String geometry) {
        for (var preset : values()) if (preset.geometry.equals(geometry)) return preset;
        return null;
    }

    void apply(NpcConfig config) {
        config.appearance = "geo";
        config.geometry = geometry;
        config.texture = texture;
        config.animation = animation;
        config.idle = "idle";
        config.walk = "walk";
        config.ride = "sit";
        config.attack = "attack";
    }
}
