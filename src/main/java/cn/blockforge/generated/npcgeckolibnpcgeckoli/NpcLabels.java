package cn.blockforge.generated.npcgeckolibnpcgeckoli;

import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

final class NpcLabels {
    static String entity(String id) {
        var key=ResourceLocation.tryParse(id);
        if(key==null) return id;
        var type=BuiltInRegistries.ENTITY_TYPE.getOptional(key).orElse(null);
        return type==null || !I18n.exists(type.getDescriptionId())?id:type.getDescription().getString();
    }
    static String model(String id) {
        var preset=NpcPreset.find(id);
        if(preset!=null) return preset.name;
        if(id.equals(NpcClient.STEVE_GEO.toString())) return "史蒂夫";
        var key=ResourceLocation.tryParse(id);
        if(key==null) return id;
        String file=key.getPath().replaceFirst("^geo/","").replace(".geo.json","");
        String name=file.substring(file.lastIndexOf('/')+1);
        for(String prefix:List.of("model.","entity.")) for(String part:List.of(file.replace('/','.'),name)) {
            String lang=prefix+key.getNamespace()+"."+part;
            if(I18n.exists(lang)) return I18n.get(lang);
        }
        return LocalPack.label(id,name.replace('_',' '));
    }
    static String item(String id) {
        var stack=NpcConfig.stack(id,1);
        return stack.isEmpty()?id:stack.getHoverName().getString();
    }
    static String place(String id,boolean biome) {
        if(id.equals("#minecraft:village")) return "村庄";
        var loc=ResourceLocation.tryParse(id);
        if(loc==null) return id;
        String lang=(biome?"biome.":"structure.")+loc.toLanguageKey();
        return I18n.exists(lang)?I18n.get(lang):id;
    }
    static String goal(NpcConfig.Goal goal,Map<String,String> names) {
        return switch(goal.type) {
            case "ITEM" -> "交付 · "+item(goal.target);
            case "KILL" -> "击杀 · "+entity(goal.target);
            case "TALK" -> "交谈 · "+names.getOrDefault(goal.target,goal.target);
            case "BIOME" -> "到达群系 · "+place(goal.target,true);
            case "STRUCTURE" -> "访问结构 · "+place(goal.target,false);
            case "POSITION" -> {
                var t=goal.point;
                yield t==null?"未设置坐标":"前往 "+t.dimension+" ("+t.x+", "+t.y+", "+t.z+") 半径 "+goal.radius+" 格";
            }
            default -> "未设置";
        };
    }
}