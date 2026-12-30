package cn.qszzhiyuan.qiying_npc;

import static cn.qszzhiyuan.qiying_npc.NpcLang.tr;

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
        super(tr("qiying.copy.qiying_npc_copy_tool"));this.panel=panel;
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
            } catch(IOException | RuntimeException | StackOverflowError bad) {status=tr("qiying.copy.skipped_invalid_template");}
            local.sort(Comparator.comparing(CopyTool.Card::title));
        } catch(IOException ex) {status=tr("qiying.copy.cannot_read_local_template_folder");}
    }
    private void store(boolean remote) {
        String name=titleText.strip();
        if(name.isEmpty()) {status=tr("qiying.copy.enter_a_template_name");return;}
        if(remote) {send("copySave",name);onClose();return;}
        var source=panel.source();
        try {
            Files.createDirectories(dir);
            var data=new CopyTool.Template(name,source.origin(),source.config());
            Files.writeString(path(UUID.randomUUID()),NpcConfig.JSON.toJson(data),StandardOpenOption.CREATE_NEW);
            minecraft.player.displayClientMessage(Component.literal(tr("qiying.copy.saved_locally")+" · "+name),true);
            onClose();
        } catch(IOException ex) {status=tr("qiying.copy.local_save_failed_check_the_config");}
    }
    private void tab(boolean remote) {server=remote;selected=null;search="";status="";page=0;layout();}
    private void place(boolean cage) {
        if(!server) try {
            NpcNetwork.chunks(read(selected.id()),19000,part->send("copyPart",part));
        } catch(IOException ex) {status=tr("qiying.copy.template_moved_or_unreadable");return;}
        send(cage?"copyCage":"copyPlace",server?selected.id().toString():"");minecraft.setScreen(null);
    }
    private void remove() {
        if(server) {send("copyDelete",selected.id().toString());return;}
        try {Files.deleteIfExists(path(selected.id()));local.remove(selected);selected=null;layout();}
        catch(IOException ex) {status=tr("qiying.copy.delete_failed");layout();}
    }
    @Override public void onClose() {
        if(selected!=null && !confirming()) {selected=null;layout();return;}
        super.onClose();
    }
    @Override void content() {
        int l=x+12,b=w-24,half=(b-4)/2,top=y+35;
        button(x+w-59,y+5,50,tr("qiying.ui.back"),this::onClose);
        if(panel.source()!=null) {
            text(top,tr("qiying.copy.save_template")+" · "+NpcText.plain(panel.source().config().name));
            var name=RpgUi.input(l,top+23,b,19,tr("qiying.copy.template_name"));name.setMaxLength(48);name.setValue(titleText);name.setResponder(v->titleText=v);
            name.setHint(Component.literal(tr("qiying.copy.template_name")));addRenderableWidget(name);
            button(l,top+52,half,tr("qiying.copy.save_locally"),()->store(false));
            button(l+half+4,top+52,half,tr("qiying.copy.save_on_server"),()->store(true));
            text(top+79,tr("qiying.copy.local_templates_work_across_worlds_server"));
            text(top+100,tr("qiying.copy.templates_keep_quest_links_quests_and"));
        } else if(selected==null) {
            button(l,top,half,(server?"":"◆ ")+tr("qiying.copy.local_templates")+" · "+local.size(),()->tab(false));
            button(l+half+4,top,half,(server?"◆ ":"")+tr("qiying.copy.server_templates")+" · "+panel.cards().size(),()->tab(true));
            list(top+23,y+h-37,server?panel.cards():local,c->c.title()+"   /   "+c.name()+"   ·   "+c.id().toString().substring(0,6),c->{selected=c;layout();});
            if(status.isEmpty()) status=tr("qiying.copy.right_click_an_npc_to_save");
        } else {
            status="";
            text(top,(server?tr("qiying.copy.server"):tr("qiying.copy.local"))+" · "+selected.title());
            text(top+22,tr("qiying.copy.character")+" · "+selected.name());
            button(l,top+48,b,panel.atFeet()?tr("qiying.copy.place_at_my_position"):tr("qiying.copy.place_beside_selected_block"),()->place(false));
            if(panel.atFeet()) button(l,top+71,b,tr("qiying.copy.get_this_npc_s_spawner"),()->place(true));
            button(l,y+h-58,half,"‹ "+tr("qiying.copy.back_to_templates"),this::onClose);
            button(l+half+4,y+h-58,half,tr("qiying.copy.delete_template"),()->ask(tr("qiying.copy.delete_confirm", (server?tr("qiying.copy.server"):tr("qiying.copy.local")), selected.title()),this::remove));
        }
    }
}
