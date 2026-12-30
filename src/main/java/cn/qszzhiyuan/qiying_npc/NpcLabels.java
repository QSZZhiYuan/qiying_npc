package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

final class NpcLabels {
    static String category(String id) {
        return switch(id) {
            case "" -> tr("qiying.quest.uncategorized");
            case "主线" -> tr("qiying.quest.main");
            case "支线" -> tr("qiying.quest.side");
            case "日常" -> tr("qiying.quest.daily");
            default -> id;
        };
    }
    static String distance(String value) {
        if(value.startsWith("qiying.distance.")) return tr(value);
        boolean estimate=value.startsWith("~");
        String amount=estimate?value.substring(1):value;
        if(!amount.matches("[0-9]+[.][0-9]")) return value;
        return (estimate?tr("qiying.distance.about")+" ":"")+tr("qiying.distance.blocks", amount);
    }
    static String npc(Map<String,String> names,String id) {
        return names.getOrDefault(id,id)+(names.containsKey("missing:"+id)?tr("qiying.status.missing"):"");
    }
    static String entity(String id) {
        var key=ResourceLocation.tryParse(id);
        if(key==null) return id;
        var type=BuiltInRegistries.ENTITY_TYPE.getOptional(key).orElse(null);
        return type==null || !I18n.exists(type.getDescriptionId())?id:type.getDescription().getString();
    }
    static String model(String id) {
        var preset=NpcPreset.find(id);
        if(preset!=null) return tr(preset.nameKey);
        if(id.equals(NpcClient.STEVE_GEO.toString())) return tr("qiying.ui.steve");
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
    static String advancement(String id,String fallback) {
        var key=ResourceLocation.tryParse(id);
        if(key==null) return fallback;
        var connection=net.minecraft.client.Minecraft.getInstance().getConnection();
        var entry=connection==null?null:connection.getAdvancements().get(key);
        if(entry!=null && entry.value().display().isPresent()) return entry.value().display().get().getTitle().getString();
        String lang="advancements."+key.getPath().replace('/','.')+".title";
        return key.getNamespace().equals("minecraft") && I18n.exists(lang)?I18n.get(lang):fallback;
    }
    static String item(String id) {
        var stack=NpcConfig.stack(id,1);
        return stack.isEmpty()?id:stack.getHoverName().getString();
    }
    static String place(String id,boolean biome) {
        if(id.equals("#minecraft:village")) return tr("qiying.objective.village");
        var loc=ResourceLocation.tryParse(id);
        if(loc==null) return id;
        String lang=(biome?"biome.":"structure.")+loc.toLanguageKey();
        return I18n.exists(lang)?I18n.get(lang):id;
    }
    static String block(String id) {
        var key=ResourceLocation.tryParse(id);
        return key==null?id:BuiltInRegistries.BLOCK.getOptional(key).map(b->b.getName().getString()).orElse(id);
    }
    static String goal(NpcConfig.Goal goal,Map<String,String> names) {
        return goal.hint.isBlank()?generated(goal,names):goal.hint;
    }
    static String progress(NpcConfig.Goal goal,int count,long elapsed,Map<String,String> names) {
        String score=score(goal,count,elapsed);
        if(count>=goal.count || !goal.type.equals("TALK")) return score;
        String range=names.get("range:"+goal.target);
        return range==null?score:distance(range)+"  "+score;
    }
    static String score(NpcConfig.Goal goal,int count,long elapsed) {
        if(goal.deadline()) {
            long remaining=goal.duration()-elapsed;
            return remaining>0?tr("qiying.objective.time_left")+" "+clock(remaining):count>0?tr("qiying.objective.finished_in_time"):tr("qiying.objective.timed_out");
        }
        if(!goal.waiting() && !goal.stay()) return count+"/"+goal.count;
        if(goal.days()) return elapsed+"/"+goal.timeValue+" "+tr("qiying.objective.days");
        if(goal.duration()<60) return elapsed+"/"+goal.duration()+" "+tr("qiying.objective.seconds");
        return clock(elapsed)+"/"+clock(goal.duration());
    }
    private static String clock(long seconds) {
        String minutes=seconds>=3600?seconds/3600+":"+twoDigits(seconds/60%60):Long.toString(seconds/60);
        return minutes+":"+twoDigits(seconds%60);
    }
    private static String twoDigits(long n) {return n<10?"0"+n:Long.toString(n);}
    static String generated(NpcConfig.Goal goal,Map<String,String> names) {
        String duration=goal.timeValue+switch(goal.timeUnit) {
            case "HOURS" -> " "+tr("qiying.objective.hours");
            case "MINUTES" -> " "+tr("qiying.objective.minutes");
            default -> " "+tr("qiying.objective.seconds");
        };
        String label=switch(goal.type) {
            case "LIMIT" -> tr("qiying.objective.deadline", duration);
            case "WAIT" -> (goal.realTime?tr("qiying.objective.real_time"):tr("qiying.objective.game_time"))+(goal.days()?" · "+tr("qiying.objective.wait_day", goal.timeValue):" · "+tr("qiying.goal.wait")+" "+duration);
            case "CRAFT" -> tr("qiying.objective.craft")+" · "+item(goal.target);
            case "ADVANCEMENT" -> tr("qiying.goal.earn_advancement")+" · "+advancement(goal.target,names.getOrDefault("adv:"+goal.target,goal.target));
            case "QUEST" -> tr("qiying.goal.complete_quest")+" · "+names.getOrDefault("quest:"+goal.target,goal.target);
            case "CLICK","PLACE","BREAK" -> {
                String action=switch(goal.type) {
                    case "PLACE" -> tr("qiying.objective.place");
                    case "BREAK" -> tr("qiying.objective.break");
                    default -> {
                        String click=goal.button.equals("LEFT")?tr("qiying.goal.left_click"):tr("qiying.goal.right_click");
                        String use=goal.held.isEmpty()?click:tr("qiying.objective.held", item(goal.held), click);
                        yield use+(goal.seconds>0?" "+goal.seconds+" "+tr("qiying.objective.seconds"):"");
                    }
                };
                var t=goal.point;
                yield action+" · "+block(goal.target)+(t==null?"":"  "+t.dimension+
                    (t.ref().moving()?" · "+tr("qiying.objective.moving_contraption"):"")+" ("+t.ref().block().toShortString()+")");
            }
            case "ITEM" -> tr("qiying.objective.deliver")+" · "+item(goal.target);
            case "KILL" -> tr("qiying.objective.kill")+" · "+entity(goal.target)+switch(goal.killArea) {
                case "BIOME" -> " · "+tr("qiying.goal.biome")+" "+place(goal.areaId,true);
                case "STRUCTURE" -> " · "+tr("qiying.goal.structure")+" "+place(goal.areaId,false);
                case "POSITION" -> {
                    var t=goal.point;
                    yield t==null?" · "+tr("qiying.objective.no_coordinates"):" · "+tr("qiying.objective.position", t.dimension, t.x, t.y, t.z, goal.radius);
                }
                default -> "";
            };
            case "TALK" -> tr("qiying.motion.talk")+" · "+npc(names,goal.target);
            case "BIOME" -> tr("qiying.goal.reach_biome")+" · "+place(goal.target,true);
            case "STRUCTURE" -> tr("qiying.goal.visit_structure")+" · "+place(goal.target,false);
            case "POSITION" -> {
                var t=goal.point;
                yield t==null?tr("qiying.objective.no_coordinates"):tr("qiying.objective.go_to")+" "+tr("qiying.objective.position", t.dimension, t.x, t.y, t.z, goal.radius);
            }
            default -> tr("qiying.objective.not_set");
        };
        return goal.stay()?label+" · "+tr("qiying.goal.stay_duration")+" "+duration:label;
    }
}
