package cn.qszzhiyuan.qiying_npc;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.repository.*;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.world.flag.FeatureFlagSet;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Read-only resource pack. The file index is rebuilt when Minecraft reopens the pack. */
final class LocalPack extends AbstractPackResources {
    static final String NS="qiying_local";
    private static volatile Map<String,String> labels=Map.of();
    private final Map<ResourceLocation,IoSupplier<InputStream>> files=new HashMap<>();
    private final Map<String,String> names=new HashMap<>();
    private final Map<String,Object> sounds=new TreeMap<>();
    static String label(String id,String fallback) {return labels.getOrDefault(id,fallback);}
    static void register(AddPackFindersEvent event) {
        if(event.getPackType()!=PackType.CLIENT_RESOURCES) return;
        var title=Component.translatable("qiying.pack.qiying_local_assets");
        var info=new PackLocationInfo(NS,title,PackSource.BUILT_IN,Optional.empty());
        event.addRepositorySource(out->out.accept(new Pack(info,new Pack.ResourcesSupplier() {
            public PackResources openPrimary(PackLocationInfo i) { return new LocalPack(i,FMLPaths.CONFIGDIR.get().resolve("qiying_npc")); }
            public PackResources openFull(PackLocationInfo i,Pack.Metadata m) { return openPrimary(i); }
        },new Pack.Metadata(title,PackCompatibility.COMPATIBLE,FeatureFlagSet.of(),List.of(),true),
            new PackSelectionConfig(true,Pack.Position.TOP,true))));
    }
    LocalPack(PackLocationInfo info,Path root) {
        super(info);
        for(String folder:List.of("geo","models","animations","textures","sounds")) {
            Path base=root.resolve(folder);
            try {
                Files.createDirectories(base);
                try(var stream=Files.walk(base,12)) {
                    stream.filter(f->Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)).sorted().forEach(f->{
                        try { index(folder,base.relativize(f).toString().replace('\\','/'),f); }
                        catch(Exception ex) { LogUtils.getLogger().warn("Skipping NPC asset {}",f,ex); }
                    });
                }
            } catch(IOException | UncheckedIOException ex) { LogUtils.getLogger().warn("Cannot read {}",base,ex); }
        }
        byte[] bytes=NpcConfig.JSON.toJson(sounds).getBytes(StandardCharsets.UTF_8);
        files.put(loc("sounds.json"),()->new ByteArrayInputStream(bytes));
        labels=Map.copyOf(names);
    }
    private static ResourceLocation loc(String path) {return ResourceLocation.fromNamespaceAndPath(NS,path);}
    private void index(String folder,String path,Path file) throws IOException {
        String ext=switch(folder) {case "textures"->".png";case "sounds"->".ogg";default->".json";};
        if(!path.toLowerCase(Locale.ROOT).endsWith(ext)) return;
        String name=path.substring(0,path.length()-ext.length());
        if(ext.equals(".json")) {
            boolean anim=folder.equals("animations");
            try(var reader=Files.newBufferedReader(file)) {
                var root=JsonParser.parseReader(reader).getAsJsonObject();
                if(!root.has(anim?"animations":"minecraft:geometry")) return;
            }
            name=name.replaceFirst(anim?"(?i)\\.animation$":"(?i)\\.geo$","");
            folder=anim?"animations":"geo"; ext=anim?".animation.json":".geo.json";
        }
        StringBuilder safe=new StringBuilder();
        name.toLowerCase(Locale.ROOT).codePoints().forEach(cp->{
            if(cp<128 && ResourceLocation.validPathChar((char)cp)) safe.append((char)cp);
            else safe.append("_u").append(Integer.toHexString(cp)).append('_');
        });
        String stem=safe.toString();
        if(stem.isBlank() || stem.endsWith("/") || Arrays.stream(stem.split("/")).anyMatch(v->v.equals(".") || v.equals(".."))) return;
        var id=loc(folder+"/"+stem+ext);
        if(id.toString().length()>220 || files.containsKey(id)) {
            LogUtils.getLogger().warn("Duplicate or long NPC asset path {}",file); return;
        }
        files.put(id,()->Files.newInputStream(file));
        if(folder.equals("sounds")) {
            sounds.put(stem,Map.of("sounds",List.of(Map.of("name",NS+":"+stem,"stream",true))));
            names.put(NS+":"+stem,name);
        }
        names.put(id.toString(),name);
    }
    @Override public IoSupplier<InputStream> getRootResource(String... path) {return null;}
    @Override public IoSupplier<InputStream> getResource(PackType type,ResourceLocation key) {
        return type==PackType.CLIENT_RESOURCES?files.get(key):null;
    }
    @Override public void listResources(PackType type,String namespace,String path,ResourceOutput output) {
        if(type!=PackType.CLIENT_RESOURCES || !NS.equals(namespace)) return;
        files.forEach((key,value)->{if(path.isEmpty() || key.getPath().startsWith(path+"/")) output.accept(key,value);});
    }
    @Override public Set<String> getNamespaces(PackType t) {return t==PackType.CLIENT_RESOURCES?Set.of(NS):Set.of();}
    @Override public void close() {}
}