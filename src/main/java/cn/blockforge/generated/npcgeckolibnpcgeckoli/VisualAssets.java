package cn.blockforge.generated.npcgeckolibnpcgeckoli;

import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import software.bernie.geckolib.cache.GeckoLibCache;
import java.util.*;

final class VisualAssets {
    record Size(float height, float width) {}
    private static final Size HUMAN = new Size(2,1);
    private static final Map<Object,Size> sizes = new WeakHashMap<>();
    private static Object cache;
    private static List<ResourceLocation> textures;
    static boolean living(EntityType<?> type) {
        return type!=GeneratedMod.NPC.get() && type!=EntityType.PLAYER && (DefaultAttributes.hasSupplier(type) || net.neoforged.neoforge.common.CommonHooks.getAttributesView().containsKey(type));
    }
    static List<String> entities() {
        return BuiltInRegistries.ENTITY_TYPE.entrySet().stream().filter(e -> living(e.getValue()))
            .map(e -> e.getKey().location().toString()).sorted(Comparator.comparing((String s)->s.startsWith("minecraft:")).thenComparing(s->s)).toList();
    }
    static Size size(NpcConfig.Visual v) {
        if (v.appearance().equals("vanilla")) {
            var loc=ResourceLocation.tryParse(v.vanilla());
            var type=loc==null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(loc).orElse(null);
            if(type!=null) return new Size(type.getHeight(),type.getWidth());
        }
        if(!v.appearance().equals("geo")) return HUMAN;
        var id=NpcClient.resolved(v.geometry(),"geo/",".geo.json");
        var baked=id==null?null:GeckoLibCache.getBakedModels().get(id);
        return baked==null?HUMAN:sizes.computeIfAbsent(baked,ignored->measure(id));
    }
    private static Size measure(ResourceLocation id) {
        try(var reader=Minecraft.getInstance().getResourceManager().openAsReader(id)) {
            var model=JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            float top=0, side=0;
            for(var bone:model.getAsJsonArray("bones")) {
                var cubes=bone.getAsJsonObject().getAsJsonArray("cubes"); if(cubes==null) continue;
                for(var cube:cubes) {
                    var obj=cube.getAsJsonObject(); var origin=obj.getAsJsonArray("origin"); var size=obj.getAsJsonArray("size");
                    if(origin==null || size==null) continue;
                    float pad=obj.has("inflate")?Math.max(0,obj.get("inflate").getAsFloat()):0;
                    top=Math.max(top,origin.get(1).getAsFloat()+size.get(1).getAsFloat()+pad);
                    for(int i=0;i<=2;i+=2) {
                        float start=origin.get(i).getAsFloat();
                        side=Math.max(side,Math.max(Math.abs(start),Math.abs(start+size.get(i).getAsFloat()))+pad);
                    }
                }
            }
            if(top>0) return new Size(Math.min(64,top/16),Math.max(.25f,side/8));
        } catch(Exception ignored) { }
        return HUMAN;
    }
    private static String stem(ResourceLocation id) {
        return id.getPath().replaceFirst("^(geo|animations|textures)/", "").replaceFirst("^(entity|entities|mob|mobs)/", "").replaceFirst("(\\.geo\\.json|\\.animation\\.json|\\.png|\\.json)$", "");
    }
    private static String clean(String s) { return s.substring(s.lastIndexOf('/')+1).replaceAll("[_-]?(model|texture|animations?|geo)$", "").replaceAll("[^a-z0-9]", ""); }
    private record Match(String path,int rank) {}
    static List<String> candidates(String geometry,boolean texture,boolean automatic) {
        var model=NpcClient.resolved(geometry,"geo/",".geo.json");
        if(cache!=GeckoLibCache.getBakedModels()) { cache=GeckoLibCache.getBakedModels(); textures=null; }
        if(texture && textures==null) textures=new ArrayList<>(Minecraft.getInstance().getResourceManager().listResources("textures",id->id.getPath().endsWith(".png")).keySet());
        Collection<ResourceLocation> pool=texture?textures:GeckoLibCache.getBakedAnimations().keySet();
        String path=model==null?"":stem(model), key=clean(path);
        var result=new ArrayList<Match>();
        for(var id:pool) {
            boolean same=model!=null && id.getNamespace().equals(model.getNamespace());
            if(automatic && !same) continue;
            String p=stem(id), name=clean(p);
            int score=p.equals(path)?100:name.equals(key)?90:!key.isEmpty() && p.contains(key+"/")?75:key.length()>=3 && name.startsWith(key)?60:name.length()>=4 && key.startsWith(name)?45:0;
            if(p.matches(".*(_eyes|_emissive|_glow|_overlay|_armor|_hurt|_e)$")) score-=65;
            if(automatic && (key.isEmpty() || score<45)) continue;
            boolean entity=id.getPath().startsWith("textures/entity/") || id.getPath().startsWith("textures/entities/");
            result.add(new Match(id.toString(),score+(same?120:0)+(entity?5:0)));
        }
        result.sort(Comparator.comparingInt(Match::rank).reversed().thenComparingInt(m->m.path.length()).thenComparing(Match::path));
        return result.stream().map(Match::path).toList();
    }
}
