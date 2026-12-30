package cn.qszzhiyuan.qiying_npc;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Resolve editor strings only for display. Network messages retain their translation keys. */
final class NpcLang {
    private NpcLang() {}

    static String tr(String key) {
        return Language.getInstance().getOrDefault(key);
    }

    static String tr(String key, Object... args) {
        return Component.translatable(key,args).getString();
    }

    // A new NPC's name becomes editable world data. Pick the creator's language once.
    private static final Map<String,String> names=new ConcurrentHashMap<>();
    static String initialName(String locale) {
        String language=switch(locale) {
            case "zh_cn","ko_kr","ja_jp" -> locale;
            default -> "en_us";
        };
        return names.computeIfAbsent(language,code->{
            try(var in=NpcLang.class.getResourceAsStream("/assets/qiying_npc/lang/"+code+".json")) {
                if(in==null) return "NPC";
                var json=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8));
                return json.getAsJsonObject().get("qiying.default.traveler").getAsString();
            } catch(java.io.IOException | RuntimeException ignored) {return "NPC";}
        });
    }
}
