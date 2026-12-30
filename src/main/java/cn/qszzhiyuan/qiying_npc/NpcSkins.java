package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.util.UndashedUuid;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/** Client-only player lookup, import and rendering. */
final class NpcSkins {
    private static final Pattern TEXTURE=Pattern.compile("https?://textures[.]minecraft[.]net/texture/([0-9a-f]{40,64})");
    private static final Pattern PLAYER_UUID=Pattern.compile("(?i)[0-9a-f]{32}|[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Map<String,ResourceLocation> textures=new HashMap<>();

    static CompletableFuture<NpcSkin> fetch(String query) {
        var mc=Minecraft.getInstance();
        UUID id=PLAYER_UUID.matcher(query).matches()?UndashedUuid.fromStringLenient(query):null;
        if(id==null && !NpcSkin.NAME.matcher(query).matches())
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid player ID"));
        // Read the player list on the client thread. The target need not be online.
        var connection=mc.getConnection();
        GameProfile online=connection==null?null:connection.getOnlinePlayers().stream()
            .map(info->info.getProfile()).filter(p->id==null?query.equalsIgnoreCase(p.getName()):id.equals(p.getId()))
            .findFirst().orElse(null);
        return CompletableFuture.supplyAsync(()->{
            try {
                var session=mc.getMinecraftSessionService();
                boolean listed=online!=null && session.getTextures(online).skin()!=null;
                UUID uuid=listed?online.getId():id;
                if(uuid==null) {
                    var json=download("https://api.mojang.com/users/profiles/minecraft/"+query);
                    uuid=UndashedUuid.fromString(JsonParser.parseString(new String(json,StandardCharsets.UTF_8))
                        .getAsJsonObject().get("id").getAsString());
                }
                // An explicit import should see skin changes without waiting for authlib's six-hour cache.
                var result=session.fetchProfile(uuid,true);
                if(result==null && !listed) throw new IOException("Profile unavailable");
                var profile=result!=null?result.profile():online;
                var skin=session.getTextures(profile).skin();
                if(skin==null) {
                    var fallback=DefaultPlayerSkin.get(profile);
                    try(var in=mc.getResourceManager().open(fallback.texture());var image=NativeImage.read(in)) {
                        return snapshot(profile.getName(),fallback.model()==PlayerSkin.Model.SLIM,image);
                    }
                }
                var url=TEXTURE.matcher(skin.getUrl());
                if(!url.matches()) throw new IOException("Unsupported skin host");
                byte[] data=download("https://textures.minecraft.net/texture/"+url.group(1));
                try(var image=NativeImage.read(data)) {
                    return snapshot(profile.getName(),"slim".equals(skin.getMetadata("model")),image);
                }
            } catch(IOException ex) { throw new CompletionException(ex); }
        },Util.ioPool()).orTimeout(20,TimeUnit.SECONDS);
    }

    static String error(Throwable error) {
        if(error instanceof CompletionException && error.getCause()!=null) error=error.getCause();
        if(error instanceof IllegalArgumentException) return tr("qiying.skin.enter_a_player_name_or_uuid");
        if(error instanceof FileNotFoundException) return tr("qiying.skin.player_not_found_check_the_id");
        if(error instanceof TimeoutException || error instanceof java.net.SocketTimeoutException) return tr("qiying.skin.skin_request_timed_out_try_again");
        return tr("qiying.skin.skin_unavailable_check_the_id_and");
    }

    private static byte[] download(String url) throws IOException {
        var connection=(HttpURLConnection)URI.create(url).toURL().openConnection(Minecraft.getInstance().getProxy());
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(7000);
        try {
            int code=connection.getResponseCode();
            if(code==404 || code==204) throw new FileNotFoundException();
            if(code!=200) throw new IOException("HTTP "+code);
            try(var in=connection.getInputStream()) {
                byte[] data=in.readNBytes(131073);
                if(data.length>131072) throw new IOException("Oversized skin");
                return data;
            }
        } finally { connection.disconnect(); }
    }

    private static NpcSkin snapshot(String name,boolean slim,NativeImage image) throws IOException {
        int height=image.getHeight();
        if(image.getWidth()!=64 || height!=32 && height!=64) throw new IOException("Invalid skin dimensions");
        return NpcSkin.pack(name,slim,normalize(image.getPixelsRGBA()));
    }

    // Expand pre-1.8 skins by mirroring the six faces of the right limbs onto the left.
    static int[] normalize(int[] pixels) {
        if(pixels.length==64*32) {
            pixels=Arrays.copyOf(pixels,64*64);
            mirrorLimb(pixels,0,16);
            mirrorLimb(pixels,40,32);
            boolean opaque=true;
            for(int y=0;y<32;y++) for(int x=32;x<64;x++) if((pixels[y*64+x]>>>24)<128) opaque=false;
            if(opaque) for(int y=0;y<16;y++) Arrays.fill(pixels,y*64+32,y*64+64,0);
        }
        for(int y=0;y<64;y++) for(int x=0;x<64;x++) {
            if((y<16 && x<32) || (y>=16 && y<32) || (y>=48 && x>=16 && x<48)) pixels[y*64+x]|=0xff000000;
        }
        return pixels;
    }

    private static void mirrorLimb(int[] pixels,int from,int to) {
        for(int y=0;y<16;y++) for(int face=0;face<4;face++) {
            if(y<4 && (face==0 || face==3)) continue;
            int target=y<4?face:switch(face) {case 0->2;case 2->0;default->face;};
            for(int x=0;x<4;x++) pixels[(y+48)*64+to+target*4+x]=pixels[(y+16)*64+from+face*4+3-x];
        }
    }

    static ResourceLocation texture(NpcSkin skin) {
        return textures.computeIfAbsent(skin.pixels(),key->{
            int[] rgba=skin.unpack();
            if(rgba==null) return NpcClient.STEVE_TEX;
            var image=new NativeImage(64,64,false);
            for(int i=0;i<rgba.length;i++) image.setPixelRGBA(i%64,i/64,rgba[i]);
            return Minecraft.getInstance().getTextureManager().register("qiying_npc_skin",new DynamicTexture(image));
        });
    }

    static void clear() {
        var manager=Minecraft.getInstance().getTextureManager();
        for(var id:textures.values()) if(!id.equals(NpcClient.STEVE_TEX)) manager.release(id);
        textures.clear();
    }
}
