package cn.qszzhiyuan.qiying_npc;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;

final class CopyScreen extends ToolScreen {
    private final CopyTool.Panel panel;
    private final List<CopyTool.Card> local=new ArrayList<>();
    private final Path dir=FMLPaths.CONFIGDIR.get().resolve("qiying_npc/copies");
    private boolean server;
    private CopyTool.Card selected;
    private String titleText;
    CopyScreen(CopyTool.Panel panel) {
        super("祈樱 · NPC 复制工具");this.panel=panel;
        if(panel.source()!=null) titleText=panel.source().title();
        else {loadLocal();server=local.isEmpty() && !panel.cards().isEmpty();}
    }
    private void send(String kind,String data) {
        PacketDistributor.sendToServer(new NpcNetwork.ToServer(kind,0,panel.session(),0,data));
    }
    private Path path(UUID id) {return dir.resolve(id+".json");}
    private String read(UUID id) throws IOException {
        var file=path(id);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)>CopyTool.MAX_UPLOAD*4L) throw new IOException();
        String json=Files.readString(file);
        if(json.length()>CopyTool.MAX_UPLOAD) throw new IOException();
        return json;
    }
    private void loadLocal() {
        local.clear();
        if(!Files.isDirectory(dir)) return;
        try(var files=Files.newDirectoryStream(dir,"*.json")) {
            for(var file:files) try {
                String name=file.getFileName().toString();UUID id=UUID.fromString(name.substring(0,name.length()-5));
                if(!file.equals(path(id))) continue;
                var t=NpcConfig.JSON.fromJson(read(id),CopyTool.Template.class);
                if(t!=null && t.config()!=null && t.origin()!=null && t.title()!=null) local.add(new CopyTool.Card(id,t.title(),NpcText.plain(t.config().name)));
            } catch(IOException | RuntimeException | StackOverflowError bad) {status="已跳过无效模板";}
            local.sort(Comparator.comparing(CopyTool.Card::title));
        } catch(IOException ex) {status="无法读取本地模板目录";}
    }
    private void store(boolean remote) {
        String name=titleText.strip();
        if(name.isEmpty()) {status="请填写模板名称";return;}
        if(remote) {send("copySave",name);onClose();return;}
        var source=panel.source();
        try {
            Files.createDirectories(dir);
            var data=new CopyTool.Template(name,source.origin(),source.config());
            Files.writeString(path(UUID.randomUUID()),NpcConfig.JSON.toJson(data),StandardOpenOption.CREATE_NEW);
            minecraft.player.displayClientMessage(Component.literal("已保存到本地 · "+name),true);
            onClose();
        } catch(IOException ex) {status="本地保存失败，请检查配置目录";}
    }
    private void tab(boolean remote) {server=remote;selected=null;search="";status="";page=0;layout();}
    private void place(boolean cage) {
        if(!server) try {
            NpcNetwork.chunks(read(selected.id()),19000,part->send("copyPart",part));
        } catch(IOException ex) {status="模板已移动或无法读取";return;}
        send(cage?"copyCage":"copyPlace",server?selected.id().toString():"");minecraft.setScreen(null);
    }
    private void remove() {
        if(server) {send("copyDelete",selected.id().toString());return;}
        try {Files.deleteIfExists(path(selected.id()));local.remove(selected);selected=null;layout();}
        catch(IOException ex) {status="删除失败";layout();}
    }
    @Override public void onClose() {
        if(selected!=null && !confirming()) {selected=null;layout();return;}
        super.onClose();
    }
    @Override void content() {
        int l=x+12,b=w-24,half=(b-4)/2,top=y+35;
        button(x+w-59,y+5,50,"返回",this::onClose);
        if(panel.source()!=null) {
            text(top,"保存模板 · "+NpcText.plain(panel.source().config().name));
            var name=RpgUi.input(l,top+23,b,19,"模板名称");name.setMaxLength(48);name.setValue(titleText);name.setResponder(v->titleText=v);
            name.setHint(Component.literal("模板名称"));addRenderableWidget(name);
            button(l,top+52,half,"保存到本地",()->store(false));
            button(l+half+4,top+52,half,"保存到服务端",()->store(true));
            text(top+79,"本地模板可跨存档使用，服务端模板供本世界的 OP 使用。");
            text(top+100,"模板保留任务引用，不复制全局任务或玩家进度。");
        } else if(selected==null) {
            button(l,top,half,(server?"":"◆ ")+"本地模板 · "+local.size(),()->tab(false));
            button(l+half+4,top,half,(server?"◆ ":"")+"服务端模板 · "+panel.cards().size(),()->tab(true));
            list(top+23,y+h-37,server?panel.cards():local,c->c.title()+"   /   "+c.name()+"   ·   "+c.id().toString().substring(0,6),c->{selected=c;layout();});
            if(status.isEmpty()) status="右键 NPC 保存模板，点击列表中的模板选择操作。";
        } else {
            status="";
            text(top,(server?"服务端":"本地")+" · "+selected.title());
            text(top+22,"角色 · "+selected.name());
            button(l,top+48,b,panel.atFeet()?"在我的当前位置放置":"在选定方块旁放置",()->place(false));
            if(panel.atFeet()) button(l,top+71,b,"获得此 NPC 的刷怪笼",()->place(true));
            button(l,y+h-58,half,"‹ 返回模板列表",this::onClose);
            button(l+half+4,y+h-58,half,"删除模板",()->ask("删除"+(server?"服务端":"本地")+"模板「"+selected.title()+"」？",this::remove));
        }
    }
}
