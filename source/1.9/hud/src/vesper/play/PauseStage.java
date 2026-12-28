package vesper.play;
import net.minecraft.*;
import vesper.play.PlayLayout.Box;
import static vesper.play.VesperScreenId.*;
import net.fabricmc.loader.api.FabricLoader;
final class PauseStage extends class_437 {
 private final class_433 source;
 private final vesper.cosmetics.WardrobePreview preview=new vesper.cosmetics.WardrobePreview();
 private PauseBounds plan;
 PauseStage(class_433 source){super(class_2561.method_43471("menu.game"));this.source=source;}
 private class_4185 find(String... keys){
    for(String key:keys)for(var c:source.method_25396())
        if(c instanceof class_4185 b&&b.method_25369().getString().equals(class_2561.method_43471(key).getString()))return b;
    return null;
 }
 private PlayButton add(int x,int y,int w,String name,Runnable run){
    return method_37063(new PlayButton(new Box(x,y,w,20),name,run));
 }
 private void bind(int x,int y,int w,String title,class_4185 vanilla){
    add(x,y,w,title,()->vanilla.method_25306(null)).field_22763=vanilla!=null&&vanilla.field_22763;
 }
 private void rail(int i,String name,String icon,Runnable run){
    method_37063(new PlayButton(new Box(plan.rail(),plan.y()+26*i,plan.railWidth(),20),name,run){
        @Override protected void method_75752(class_332 g,int mx,int my,float delta){
            base(g);int x=method_46426(),y=method_46427()+6;
            g.method_25303(font(),fit(name,method_25368()-24),x+6,y,ink(false));
            g.method_25303(font(),icon,x+method_25368()-14,y,Scene.accent());
        }
    });
 }
 @Override protected void method_25426(){
    plan=PauseBounds.fit(field_22789,field_22790);
    int x=plan.x(),y=plan.y(),w=plan.width(),half=(w-6)/2;
    var adv=find("gui.advancements","menu.advancements");
    var stats=find("gui.stats","menu.stats");
    var lan=find("menu.shareToLan","menu.openToLan");
    var exit=find("menu.returnToMenu","menu.disconnect","menu.disconnect.realms","menu.saveAndQuit");
    if(exit==null||adv==null||stats==null)throw new IllegalStateException("Pause actions changed, retaining original menu");
    add(x,y,w,"Back to Game",this::method_25419);
    bind(x,y+26,half,"Advancements",adv);bind(x+half+6,y+26,w-half-6,"Statistics",stats);
    add(x,y+52,w,"Mods",()->VesperScreenRouter.open(MODS_HUB,this));
    add(x,y+78,half,"Options...",()->VesperScreenRouter.open(OPTIONS_HUB,this));
    bind(x+half+6,y+78,w-half-6,"Open to LAN",lan);
    bind(x,y+104,w,exit.method_25369().getString(),exit);
    var host=find("essential.menu.host","essential.gui.host");
    if(host==null)for(var c:source.method_25396())if(c instanceof class_4185 b&&b.method_25369().getString().equalsIgnoreCase("Host"))host=b;
    final var provider=host;
    rail(0,"Host","⌂",()->field_22787.method_1507(new HostOptions(this,provider,lan)));
    rail(1,"Social","✉",()->VesperScreenRouter.open(SOCIAL_HUB,this));
    rail(2,"Wardrobe","♙",()->VesperScreenRouter.open(WARDROBE,this));
    rail(3,"Pictures","▧",()->{
        var dir=FabricLoader.getInstance().getGameDir().resolve("screenshots");
        Thread.ofVirtual().start(()->{try{java.nio.file.Files.createDirectories(dir);class_156.method_668().method_673(dir.toUri());}
          catch(Exception|LinkageError e){System.err.println("Screenshots folder unavailable "+e);}});
    });
    boolean update=false;
    for(var child:source.method_25396())if(child instanceof class_4185 b&&b.field_22764&&EssentialDock.owned(b)){
        String name=b.method_25369().toString().toLowerCase(java.util.Locale.ROOT);
        if(name.contains("download")||name.contains("update"))update=true;
    }
    rail(4,"Settings",update?"↓":"⚙",()->VesperScreenRouter.open(OPTIONS_HUB,this));
    add(x,y-25,w,"Interface Style · Vanilla MC",()->{
        MenuLook.choices().setAll(MenuChoices.Look.VANILLA);MenuLook.save();
        VesperBypassRender.mark(source,true);field_22787.method_1507(source);
    }).tip("Use Vanilla MC for all screens. Restore in Right Shift → Look & Feel → Menu look");
    if(plan.modelWidth()>=90)add(8,y+104,plan.modelWidth(),"Show Cosmetics · "+(Scene.get("showCosmetics",1,1)==1?"On":"Off"),()->{
        MenuLook.choices().update("showCosmetics",1-Scene.get("showCosmetics",1,1));MenuLook.save();method_41843();
    });
 }
 @Override public void method_25393(){
    if(VesperScreenRouter.vanilla(PAUSE_MENU)||field_22789<320||field_22790<180){
        VesperBypassRender.mark(source,true);field_22787.method_1507(source);
    }
 }
 @Override public void method_25419(){field_22787.method_1507(null);}
 @Override public void method_25420(class_332 g,int mx,int my,float dt){
    g.method_25294(0,0,field_22789,field_22790,0x560e1020);
    Scene.surface(g,new Box(plan.rail()-4,plan.y()-4,plan.railWidth()+8,132),1);
    if(plan.modelWidth()>=48&&field_22787.field_1724!=null&&Scene.get("skin",1,1)==1)
        preview.draw(g,field_22787.field_1724.method_52814(),8,plan.y(),plan.modelWidth(),100,Scene.get("showCosmetics",1,1)==1,Scene.get("reduced",0,1)==1);
 }
 @Override public boolean method_25402(class_11909 c,boolean twice){return super.method_25402(c,twice)||preview.start(c,8,plan.y(),plan.modelWidth(),100);}
 @Override public boolean method_25403(class_11909 c,double dx,double dy){return preview.drag(dx)||super.method_25403(c,dx,dy);}
 @Override public boolean method_25406(class_11909 c){return preview.stop()||super.method_25406(c);}
}

// Keep the original callbacks and never publish a world on opening the menu.
final class HostOptions extends VesperScreen {
 private final class_4185 provider,lan;
 private String note;
 HostOptions(PauseStage parent,class_4185 provider,class_4185 lan){
    super("Host a world",parent);this.provider=provider;this.lan=lan;
 }
 private static boolean usable(class_4185 b){return b!=null&&b.field_22763&&b.field_22764;}
 private void open(class_4185 b){
    if(!usable(b)){note="Hosting is no longer available.";return;}
    try{
        b.method_25306(null);
    }catch(RuntimeException|LinkageError failure){
        note="Could not open hosting. Check the game log.";
        System.err.println("Vesper hosting provider unavailable "+failure);
    }
 }
 @Override protected void method_25426(){
    var box=page(280,126);
    int x=box.x()+10,w=box.w()-20,y=box.y()+46;
    boolean remote=usable(provider),local=usable(lan);
    note=remote?"Host with your mod or share on a local network.":local?"LAN shares this world on your local network.":"Open a private singleplayer world to share.";
    if(remote)button(x,y,w,"Open hosting mod",()->open(provider)).primary=true;
    if(local)button(x,remote?y+24:y,w,"Open to LAN",()->open(lan)).primary=!remote;
    button(x,y+48,w,"Back",this::method_25419);
 }
 @Override protected void content(class_332 g){
    int y=page.y()+23;
    for(String line:wrap(note,page.w()-20)){
        if(y>=page.y()+44)break;
        text(g,line,page.x()+10,y,0xffd9d4e9);y+=10;
    }
 }
}
