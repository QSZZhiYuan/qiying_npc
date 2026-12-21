package cn.qszzhiyuan.qiying_npc;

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
        return range==null?score:range+"  "+score;
    }
    static String score(NpcConfig.Goal goal,int count,long elapsed) {
        if(goal.deadline()) {
            long remaining=goal.duration()-elapsed;
            return remaining>0?"剩余 "+clock(remaining):count>0?"已按时完成":"已超时";
        }
        if(!goal.waiting() && !goal.stay()) return count+"/"+goal.count;
        if(goal.days()) return elapsed+"/"+goal.timeValue+" 天";
        if(goal.duration()<60) return elapsed+"/"+goal.duration()+" 秒";
        return clock(elapsed)+"/"+clock(goal.duration());
    }
    private static String clock(long seconds) {
        String minutes=seconds>=3600?seconds/3600+":"+twoDigits(seconds/60%60):Long.toString(seconds/60);
        return minutes+":"+twoDigits(seconds%60);
    }
    private static String twoDigits(long n) {return n<10?"0"+n:Long.toString(n);}
    static String generated(NpcConfig.Goal goal,Map<String,String> names) {
        String duration=goal.timeValue+switch(goal.timeUnit) {
            case "HOURS" -> " 小时";
            case "MINUTES" -> " 分钟";
            default -> " 秒";
        };
        String label=switch(goal.type) {
            case "LIMIT" -> "限时 · "+duration+"内交付";
            case "WAIT" -> (goal.realTime?"现实":"游戏")+(goal.days()?" · 等到第 "+goal.timeValue+" 天":" · 等待 "+duration);
            case "CRAFT" -> "合成 · "+item(goal.target);
            case "ADVANCEMENT" -> "达成进度 · "+names.getOrDefault("adv:"+goal.target,goal.target);
            case "QUEST" -> "完成任务 · "+names.getOrDefault("quest:"+goal.target,goal.target);
            case "CLICK","PLACE","BREAK" -> {
                String action=switch(goal.type) {
                    case "PLACE" -> "放置";
                    case "BREAK" -> "破坏";
                    default -> (goal.held.isEmpty()?"":"手持 "+item(goal.held)+" ")+(goal.button.equals("LEFT")?"左击":"右击")
                        +(goal.seconds>0?" "+goal.seconds+" 秒":"");
                };
                var t=goal.point;
                yield action+" · "+block(goal.target)+(t==null?"":"  "+t.dimension+" ("+(int)Math.floor(t.x)+", "+(int)Math.floor(t.y)+", "+(int)Math.floor(t.z)+")");
            }
            case "ITEM" -> "交付 · "+item(goal.target);
            case "KILL" -> "击杀 · "+entity(goal.target)+switch(goal.killArea) {
                case "BIOME" -> " · 群系 "+place(goal.areaId,true);
                case "STRUCTURE" -> " · 结构 "+place(goal.areaId,false);
                case "POSITION" -> {
                    var t=goal.point;
                    yield t==null?" · 未设置坐标":" · "+t.dimension+" ("+t.x+", "+t.y+", "+t.z+") 半径 "+goal.radius+" 格";
                }
                default -> "";
            };
            case "TALK" -> "交谈 · "+names.getOrDefault(goal.target,goal.target);
            case "BIOME" -> "到达群系 · "+place(goal.target,true);
            case "STRUCTURE" -> "访问结构 · "+place(goal.target,false);
            case "POSITION" -> {
                var t=goal.point;
                yield t==null?"未设置坐标":"前往 "+t.dimension+" ("+t.x+", "+t.y+", "+t.z+") 半径 "+goal.radius+" 格";
            }
            default -> "未设置";
        };
        return goal.stay()?label+" · 连续停留 "+duration:label;
    }
}
