package cn.qszzhiyuan.qiying_npc;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** Keep the editable value intact. Only names and titles interpret ampersand colors. */
final class NpcText {
    static final float TITLE_SCALE = .8f;

    private NpcText() {}

    static Component styled(String raw) {
        if (raw.indexOf('&')<0) return Component.literal(raw);
        var result=Component.empty();
        StringBuilder text=new StringBuilder();
        Integer color=null;
        for(int i=0;i<raw.length();i++) {
            char ch=raw.charAt(i);
            if(ch!='&' || i+1==raw.length()) { text.append(ch); continue; }
            char code=raw.charAt(i+1);
            if(code=='&') { text.append('&');i++;continue; }
            var format=ChatFormatting.getByCode(code);
            if(format==null || !(format.isColor() || format==ChatFormatting.RESET)) {
                text.append('&');
                continue;
            }
            if(!text.isEmpty()) {
                var part=Component.literal(text.toString());
                result.append(color==null?part:part.withColor(color));
                text.setLength(0);
            }
            color=format.getColor();
            i++;
        }
        if(!text.isEmpty()) {
            var part=Component.literal(text.toString());
            result.append(color==null?part:part.withColor(color));
        }
        return result;
    }

    static String dialogue(String text,String playerName) {
        return text.replace("@p",playerName);
    }

    static String plain(String raw) {
        return raw.indexOf('&')<0?raw:styled(raw).getString();
    }
}
