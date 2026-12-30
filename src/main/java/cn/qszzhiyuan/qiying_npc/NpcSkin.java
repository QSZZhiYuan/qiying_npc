package cn.qszzhiyuan.qiying_npc;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.regex.Pattern;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** A snapshot of one 64x64 skin. No URLs, image decoders or account lookups on receiving clients. */
public record NpcSkin(String name, boolean slim, String pixels) {
    static final Pattern NAME=Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final int BYTES=64*64*Integer.BYTES;

    static NpcSkin pack(String name,boolean slim,int[] rgba) throws IOException {
        if(!NAME.matcher(name).matches() || rgba.length!=64*64) throw new IOException("Invalid player skin");
        var raw=ByteBuffer.allocate(BYTES);
        raw.asIntBuffer().put(rgba);
        var bytes=new ByteArrayOutputStream();
        try(var out=new DeflaterOutputStream(bytes)) { out.write(raw.array()); }
        return new NpcSkin(name,slim,Base64.getEncoder().withoutPadding().encodeToString(bytes.toByteArray()));
    }

    // Limit both wire size and decompressed size, including when loading a copied NPC.
    int[] unpack() {
        if(name==null || !NAME.matcher(name).matches() || pixels==null || pixels.length()>22000) return null;
        try(var in=new InflaterInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(pixels)))) {
            byte[] bytes=in.readNBytes(BYTES+1);
            if(bytes.length!=BYTES) return null;
            int[] rgba=new int[64*64];
            ByteBuffer.wrap(bytes).asIntBuffer().get(rgba);
            return rgba;
        } catch(IOException | IllegalArgumentException ex) { return null; }
    }
}
