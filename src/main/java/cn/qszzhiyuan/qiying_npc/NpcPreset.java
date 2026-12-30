package cn.qszzhiyuan.qiying_npc;

/** A preset fills the ordinary GeckoLib fields, so saves need no extra format. */
enum NpcPreset {
    MOON("qiying.preset.moon_mage", "mage_moon"),
    SUN("qiying.preset.sun_mage", "mage_sun"),
    VEIL("qiying.preset.veil_mage", "mage_veil"),
    SWORD("qiying.preset.blond_swordswoman", "swordswoman"),
    OTTO("qiying.preset.mechanic_otto", "mechanic_otto"),
    // Keep Marco's original resource paths for worlds saved before the role correction.
    MARCO("qiying.preset.mechanic_marco", "chef_marco"),
    DOCTOR("qiying.preset.doctor", "doctor"),
    CHEF("qiying.preset.chef", "chef"),
    ELDER("qiying.preset.wood_elf_elder", "grove_elder"),
    HERBALIST("qiying.preset.wood_elf_herbalist", "grove_herbalist"),
    RANGER("qiying.preset.wood_elf_ranger", "grove_ranger"),
    WARDEN("qiying.preset.wood_elf_guard", "grove_warden");

    final String nameKey, geometry, texture, animation, portrait;

    NpcPreset(String nameKey, String file) {
        this.nameKey = nameKey;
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
