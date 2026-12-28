package vesper.play;

import com.mojang.authlib.GameProfile;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.*;
import vesper.hud.Paint;
import vesper.play.MenuChoices.Surface;
import vesper.play.PlayLayout.Box;

/** Independent Play widgets. The original title retains vanilla callbacks. */
public final class PlayMenu {
    private enum Tab { WORLDS, SERVERS, REPLAYS }
    /** Remembered until the game closes. */
    private static Tab tab=Tab.WORLDS;
    private static CompletableFuture<GameProfile> profile;

    private final class_437 screen;
    private final class_442 source;
    private int offset;
    private ServerStatus status;
    private long refreshed;
    private void stopStatus(){
        if(status!=null){status.close();status=null;}
    }
    private void refreshStatus(){
        long now=System.nanoTime();
        if(refreshed!=0&&now-refreshed<2_000_000_000L)return;
        refreshed=now;stopStatus();fill();
    }
    private final TitleHost host;
    private final class_310 mc=class_310.method_1551();
    private final PlayLists lists=new PlayLists(mc);
    private final List<class_339> mine=new ArrayList<>(), panel=new ArrayList<>();
    private final Set<class_339> known=Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<PlayButton> tabs=new ArrayList<>();
    private PlayLayout plan;               // null: the vanilla menu is showing
    private class_339 singleplayer,multiplayer,realms,options,quit;
    private Box realmsWas;                 // where Minecraft drew it, for the Realms notices
    private Supplier<class_8685> figure;
    final vesper.cosmetics.WardrobePreview preview=new vesper.cosmetics.WardrobePreview();
    boolean spin(class_11909 click){
        if(figure==null)return false;
        var f=hero();return preview.start(click,f.x(),f.y(),f.w(),f.h());
    }
    private PlayButton playTab,play;
    private PlayLists.Entry world,server;
    private Replays.Provider replays;
    private boolean open=true,settled,crowded,rebuild;
    private String note="";

    public PlayMenu(class_437 screen,class_442 source,TitleHost host){this.screen=screen;this.source=source;this.host=host;}
    public boolean showing(){return plan!=null&&!MenuLook.broken;}

    // ---------------------------------------------------------------- building

    /** After Minecraft and the mixins of other mods have added their buttons, at the start and on every resize. */
    public void init(){
        stopStatus();plan=null;
        mine.clear();panel.clear();known.clear();tabs.clear();
        settled=visible=false;
        if(MenuLook.broken)return;
        try{build();visible=plan!=null;}
        catch(RuntimeException|LinkageError e){fail("main menu",e);}
    }
    /** For MenuLook: the title screen on show has Vesper's layout. */
    static boolean visible;
    private void fail(String where,Throwable e){
        MenuLook.broke(where,e);
        plan=null;visible=false;
        rebuild=true;                      // on the next tick, never while the screen's lists are in use
    }
    private void build(){
        if(!MenuLook.choices().vesper(Surface.MAIN)||crowded||mc.method_1530()||!PlayLayout.fits(screen.field_22789,screen.field_22790)||!findVanilla()){
            if(screen==source)wayBack();
            return;
        }
        replays=Replays.present();
        if(tab==Tab.REPLAYS&&replays==null)tab=Tab.WORLDS;
        var labels=PlayStage.titles;
        plan=PlayLayout.of(screen.field_22789,screen.field_22790,labels.stream().mapToInt(PlayButton.font()::method_1727).toArray(),replays==null?2:3,Scene.compact());




        playTab=add(new PlayButton(plan.nav().get(0),"Play",()->{open=!open;fill();}));
        playTab.tip("Show or hide the Play panel");
        add(new PlayButton(plan.nav().get(1),"Wardrobe",()->VesperScreenRouter.open(VesperScreenId.WARDROBE,screen)));
        add(new PlayButton(plan.nav().get(2),"Mods",()->VesperScreenRouter.open(VesperScreenId.MODS_HUB,screen)));
        add(new PlayButton(plan.nav().get(3),"Social",()->((PlayStage)screen).navigate("Social")));
        add(new PlayButton(plan.nav().get(4),"Settings",()->((PlayStage)screen).navigate("Settings")));
        int px=plan.nav().getLast().right()+10;
        if(screen.field_22789-px>76)add(new PlayButton(new Box(px,6,Math.min(104,screen.field_22789-px-6),plan.nav().getLast().h()),mc.method_1548().method_1676(),()->((PlayStage)screen).navigate("Wardrobe"))).tip("Wardrobe");
        var look=plan.looks();
        if(MenuLook.ESSENTIAL&&Scene.get("essential",0,2)==0){
            var slot=new Box(look.right()-27,look.y(),27,look.h());
            look=new Box(look.x(),look.y(),look.w()-30,look.h());
            add(new PlayButton(slot,"E",()->mc.method_1507(new EssentialDock(screen,source))).tip("Essential buttons"));
        }
        add(new PlayButton(look,"Menu look",()->mc.method_1507(new MenuLookScreen(screen)))).tip("Choose Vesper's or Minecraft's look for each menu");
        add(new PlayButton(plan.quit(),quit.method_25369().getString(),()->press(quit)));
        for(int i=0;i<icons.size();i++){
            var icon=icons.get(i);
            add(new PlayButton(i==0?plan.language():plan.accessibility(),i==0?"◎":"♿",()->press(icon))).tip(icon.method_25369().getString());
        }
        // Only current, labeled utility callbacks can opt in. Do not transplant a mod's avatar or promo widgets.
        int ux=8,limit=plan.nav().getFirst().x()-8;
        for(var child:source.method_25396()){
            if(!(child instanceof class_4185 b)||EssentialDock.owned(b)||known.contains(b)||!b.field_22764||!b.field_22763||b.method_25368()>24)continue;
            String label=b.method_25369().getString().strip();
            if(label.isEmpty()||label.equalsIgnoreCase("new")||ux+18>limit)continue;
            boolean download=label.toLowerCase(Locale.ROOT).matches(".*(download|update).*");
            String shortLabel=download?"↓":label.substring(0,label.offsetByCodePoints(0,1));
            add(new PlayButton(new Box(ux,6,18,18),shortLabel,()->press(b))).tip(label);
            ux+=21;
        }
        figure();
        lists.reload();
        fill();
    }
    /** Minecraft's own buttons, by their translation key. False when one is missing: another mod has its own title screen. */
    private boolean findVanilla(){
        singleplayer=multiplayer=realms=options=quit=null;
        var icons=new ArrayList<class_339>();
        for(var child:source.method_25396()){
            if(!(child instanceof class_4185 b)||!b.field_22764)continue;
            var text=b.method_25369();
            if(text.equals(class_2561.method_43471("menu.singleplayer")))singleplayer=b;
            else if(text.equals(class_2561.method_43471("menu.multiplayer")))multiplayer=b;
            else if(text.equals(class_2561.method_43471("menu.online")))realms=b;
            else if(text.equals(class_2561.method_43471("menu.options")))options=b;
            else if(text.equals(class_2561.method_43471("menu.quit")))quit=b;
            else if(text.equals(class_2561.method_43471("options.language"))||text.equals(class_2561.method_43471("options.accessibility"))
                ||text.equals(class_2561.method_43471("accessibility.onboarding.accessibility.button")))icons.add(b);
            else if(text.equals(class_2561.method_43471("title.credits")))known.add(b);
        }
        if(singleplayer==null||multiplayer==null||options==null||quit==null)return false;
        known.addAll(List.of(singleplayer,multiplayer,options,quit));
        realmsWas=null;
        if(realms!=null){known.add(realms);realmsWas=box(realms);}
        // Moved, not replaced. More than two are other mods' business and are placed later.
        this.icons=icons.subList(0,Math.min(2,icons.size()));
        known.addAll(this.icons);
        return true;
    }
    private List<class_339> icons=List.of();

    /** In the vanilla menu: one small button, and only for players who have used Vesper's menus before. */
    public void wayBack(){
        if(!MenuLook.choices().exists()||screen.field_22789<PlayLayout.MIN_WIDTH)return;
        var b=new Box(screen.field_22789-98,6,92,18);
        for(int i=0;i<4;i++,b=new Box(b.x(),b.y()+22,b.w(),b.h())){
            boolean clear=true;
            for(var child:source.method_25396())if(child instanceof class_339 w&&w.field_22764)clear&=!box(w).hits(b);
            if(clear){add(new PlayButton(b,"Vesper menus",()->mc.method_1507(new MenuLookScreen(screen))));return;}
        }
    }
    private static Box box(class_339 w){return new Box(w.method_46426(),w.method_46427(),w.method_25368(),w.method_25364());}
    private static void press(class_339 vanilla){((class_4185)vanilla).method_25306(null);}
    private <T extends class_339> T add(T w){host.vesperAdd(w);mine.add(w);return w;}
    private <T extends class_339> T addToPanel(T w){panel.add(w);return add(w);}

    /** The Play panel for the current tab. The tabs themselves stay, so keyboard focus is not lost. */
    private void fill(){
        for(var w:panel){host.vesperRemove(w);mine.remove(w);}
        panel.clear();
        if(tab!=Tab.SERVERS||!open)stopStatus();
        else if(status==null&&multiplayer.field_22763&&host.vesperNoMultiplayer()==null&&mc.field_1690.field_21840)
            status=new ServerStatus();
        playTab.selected=open;
        play=null;
        if(!open){
            for(var t:tabs){host.vesperRemove(t);mine.remove(t);}
            tabs.clear();
            return;
        }
        if(tabs.isEmpty())for(int i=0;i<plan.tabs().size();i++){
            var which=Tab.values()[i];
            tabs.add(add(new PlayButton(plan.tabs().get(i),which==Tab.WORLDS?"Singleplayer":which==Tab.SERVERS?"Multiplayer":"Replays",()->{
                if(tab==which)return;
                offset=0;tab=which;note="";fill();
            })));
        }
        for(int i=0;i<tabs.size();i++)tabs.get(i).selected=tab.ordinal()==i;
        tabs.getLast().place(plan.tabs().getLast());
        if(tab==Tab.REPLAYS){
            var provider=replays;
            var b=addToPanel(new PlayButton(plan.play(),"Open replays",()->provider.open(screen)));
            b.primary=true;
            b.tip(provider.name());
        }else{
            boolean worlds=tab==Tab.WORLDS;
            var last=plan.tabs().getLast();
            tabs.getLast().place(!worlds?new Box(last.x(),last.y(),last.w()-20,last.h()):last);
            if(!worlds){
                var refresh=addToPanel(new PlayButton(new Box(last.right()-18,last.y(),18,last.h()),"↻",this::refreshStatus));
                refresh.tip("Refresh status");refresh.field_22763=status!=null;
            }
            var entries=worlds?lists.worlds():lists.servers();
            var kept=worlds?world:server;
            offset=Math.clamp(offset,0,Math.max(0,entries.size()-plan.rows().size()));
            var shown=entries.subList(offset,Math.min(entries.size(),offset+plan.rows().size()));
            // What was selected before, if it is still on show, otherwise the first that can be played.
            var chosen=shown.stream().filter(e->kept!=null&&e.id().equals(kept.id())&&e.name().equals(kept.name())).findFirst()
                .or(()->shown.stream().filter(e->e.blocked()==null).findFirst()).orElse(shown.isEmpty()?null:shown.get(0));
            if(worlds)world=chosen;else server=chosen;
            if(note.isEmpty())for(int i=0;i<shown.size();i++){
                var e=shown.get(i);
                addToPanel(new PlayButton.Row(plan.rows().get(i),e,()->choose(e),this::start,status)).selected=e==chosen;
            }
            if(worlds&&entries.isEmpty()&&!lists.reading())
                play=addToPanel(new PlayButton(plan.play(),"Create world",()->class_525.method_31130(mc,()->mc.method_1507(screen))));
            else play=addToPanel(new PlayButton(plan.play(),"Play selected",this::start));
            play.primary=true;
            var all=addToPanel(new PlayButton(plan.all(),worlds?"All worlds":"All servers",()->{if(worlds)press(singleplayer);else browse();}));
            if(!worlds){
                all.field_22763=multiplayer.field_22763;
                var why=host.vesperNoMultiplayer();
                if(why!=null)all.tip(why.getString());
            }
            playable();
        }
        if(realms!=null){
            var r=addToPanel(new PlayButton(plan.realms(),realms.method_25369().getString(),()->press(realms)));
            r.field_22763=realms.field_22763;
            var why=host.vesperNoMultiplayer();
            if(why!=null)r.tip(why.getString());
        }
    }
    void vanillaOptions(){press(options);}
    void chooseTab(boolean multiplayer){open=true;offset=0;tab=multiplayer?Tab.SERVERS:Tab.WORLDS;}
    void all(boolean multi){if(multi)browse();else press(singleplayer);}
    private void browse(){
        if(!multiplayer.field_22763||host.vesperNoMultiplayer()!=null)return;
        if(!mc.field_1690.field_21840||MenuLook.broken||!MenuLook.choices().vesper(Surface.SERVERS)){
            press(multiplayer);
            return;
        }
        var access=realms;
        mc.method_1507(new ServerBrowser(screen,host,access!=null&&access.field_22763?()->press(access):null));
    }
    private PlayLists.Entry chosen(){return tab==Tab.WORLDS?world:tab==Tab.SERVERS?server:null;}
    private void choose(PlayLists.Entry e){
        if(tab==Tab.WORLDS)world=e;else server=e;
        note="";
        for(var w:panel)if(w instanceof PlayButton.Row row)row.selected=row.entry==e;
        playable();
    }
    private void playable(){
        var e=chosen();
        boolean create=tab==Tab.WORLDS&&e==null&&!lists.reading();
        play.field_22763=create||e!=null&&e.blocked()==null&&(tab==Tab.WORLDS||multiplayer.field_22763);
        if(create)return;
        var why=tab==Tab.SERVERS?host.vesperNoMultiplayer():null;
        play.tip(why!=null?why.getString():e==null?null:e.blocked()!=null?e.blocked():e.name());
    }

    /** Only from the Play button or a double click. Minecraft's own code asks about backups, versions and safety. */
    private void start(){
        var e=chosen();
        if(e==null||play==null||!play.field_22763)return;
        if(tab==Tab.WORLDS){
            if(!lists.present(e)){gone("World is no longer there.");return;}
            mc.method_41735().method_57784(e.id(),()->mc.method_1507(screen));
            return;
        }
        // The one-time multiplayer notice first, then Minecraft's list, as always.
        if(!mc.field_1690.field_21840){press(multiplayer);return;}
        var now=lists.current(e);
        if(now==null){gone("Server changed or removed.");return;}
        ServerIndex.remember(now.field_3761);
        class_412.method_36877(screen,mc,class_639.method_2950(now.field_3761),now,false,null);
    }
    private void gone(String why){
        world=server=null;
        lists.reload();
        fill();
        note=why;
    }

    // ---------------------------------------------------------------- the player

    private void figure(){
        figure=null;
        if(plan.figure()==null||MenuLook.choices().value("skin",1,1)==0)return;
        try{
            figure=skin();
        }catch(RuntimeException e){figure=null;System.err.println("Vesper menus: player not shown: "+e);} // the name still is
    }
    /**
     * The skin of the account that is signed in. Minecraft looks its profile up at the start; waiting for that must not
     * hold up the menu, so the default skin is shown until it is there, and always when offline.
     */
    private static java.util.UUID account;
    public static Supplier<class_8685> skin(){
        var mc=class_310.method_1551();
        var id=mc.method_1548().method_44717();
        if(!Objects.equals(id,account)){account=id;profile=null;}
        var fallback=class_1068.method_4648(mc.method_1548().method_44717());
        if(profile==null){
            var asked=new CompletableFuture<GameProfile>();
            Thread.ofVirtual().name("Vesper menu profile").start(()->{
                try{asked.complete(mc.method_53462());}catch(Throwable e){asked.completeExceptionally(e);}
            });
            profile=asked;
        }
        var known=profile;
        return new Supplier<>(){
            private Supplier<class_8685> real;
            @Override public class_8685 get(){
                if(real==null){
                    if(!known.isDone())return fallback;
                    real=()->fallback;
                    if(!known.isCompletedExceptionally())try{real=mc.method_1582().method_73544(known.join(),false);}catch(RuntimeException ignored){}
                }
                try{return real.get();}catch(RuntimeException e){real=()->fallback;return fallback;}
            }
        };
    }

    // ---------------------------------------------------------------- every tick and frame

    public void tick(){
        if(rebuild){rebuild=false;host.vesperRebuild();return;}
        if(!showing())return;
        try{
            if(status!=null)status.tick();
            if(lists.poll())fill();
            // Once, after the game has finished loading. It never opens over a world or another screen.
            if(mc.field_1755==screen&&mc.method_18506()==null)vesper.hud.Setup.tick();
            if(!MenuLook.choices().tourSeen()&&mc.field_1755==screen&&mc.method_18506()==null)mc.method_1507(new TourScreen(screen));
        }catch(RuntimeException|LinkageError e){fail("main menu",e);}
    }

    boolean scroll(double x,double y,double dy){
        if(!showing()||!open||tab==Tab.REPLAYS||dy==0)return false;
        Box v=plan.viewport();
        if(x<v.x()||y<v.y()||x>=v.right()||y>=v.bottom())return false;
        offset+=dy>0?-1:1;fill();return true;
    }
    private Box hero(){
        var c=MenuLook.choices();
        return plan.model(c.value("position",1,1)==1,c.value("scale",95,100));
    }
    private static final String version="Minecraft 1.21.11 / Fabric ("+net.fabricmc.loader.api.FabricLoader.getInstance().getAllMods().size()+" mods)";
    /** Between the panorama and the buttons. */
    public void background(class_332 g){
        if(!showing())return;
        try{

            if(plan==null)return;
            float a=playTab.method_75798();     // Minecraft fades the first title screen in
            int w=screen.field_22789,h=screen.field_22790;

            g.method_25303(PlayButton.font(),PlayButton.fit(version,w-12),6,h-12,0xffded9eb);
            var first=plan.nav().get(0);var last=plan.nav().get(plan.nav().size()-1);
            surface(g,new Box(first.x()-3,first.y()-3,last.right()-first.x()+6,first.h()+6),a);
            if(plan.name()!=null&&figure!=null){
                var f=hero();
                preview.draw(g,figure.get(),f.x(),f.y(),f.w(),f.h(),Scene.get("showCosmetics",1,1)==1,Scene.live.still);
                String name=PlayButton.fit(mc.method_1548().method_1676(),plan.name().w());
                g.method_25303(PlayButton.font(),name,Math.clamp(f.x()+f.w()/2-PlayButton.font().method_1727(name)/2,plan.name().x(),plan.name().right()-PlayButton.font().method_1727(name)),plan.name().y()+1,Paint.fade(0xfff5ecff,a));
            }
            if(!open)return;
            surface(g,plan.panel(),a);

            String line=!note.isEmpty()?note:tab==Tab.WORLDS?lists.worldNote():tab==Tab.SERVERS?lists.serverNote():replays.name();
            // A note about a missing entry goes above the panel, the others in the place of the rows.
            if(!note.isEmpty())noteAt(g,line,plan.rows().getFirst().y()+8,a);
            else if(!line.isEmpty()&&panel.stream().noneMatch(PlayButton.Row.class::isInstance))noteAt(g,line,plan.rows().get(0).y()+8,a);
        }catch(RuntimeException|LinkageError e){fail("main menu",e);}
    }
    private void noteAt(class_332 g,String line,int y,float a){
        g.method_25303(PlayButton.font(),PlayButton.fit(line,plan.panel().w()-16),plan.panel().x()+8,y,Paint.fade(0xffd8cde6,a));
    }
    private static void surface(class_332 g,Box b,float a){
        Scene.surface(g,b,a);
    }
    /** Minecraft draws the invite and news icons beside its Realms button. They follow it to the panel, or are left out with it. */
    public void realmsNotices(class_332 g,Runnable draw){
        if(!showing()){draw.run();return;}
        if(!open||realmsWas==null)return;
        var now=plan.realms();
        var m=g.method_51448();
        m.pushMatrix();
        try{m.translate((float)(now.right()-realmsWas.right()),(float)(now.y()+(now.h()-realmsWas.h())/2-realmsWas.y()));draw.run();}
        finally{m.popMatrix();}
    }
    /** The screen is being left: free the icons, Minecraft's lists use the same names. */
    public void close(){
        stopStatus();try{lists.close();}catch(RuntimeException e){System.err.println("Vesper menus: icons not freed: "+e);}
    }
}



/** Proxy only identifiable Essential actions. Original overlays remain owned by the title. */
final class EssentialDock extends VesperScreen {
    final class_442 title;
    int first;
    EssentialDock(class_437 parent,class_442 title){super("Essential",parent);this.title=title;}
    static boolean owned(class_4185 b){
        if(!MenuLook.ESSENTIAL)return false;
        String cls=b.getClass().getName();
        return cls.startsWith("gg.essential.")||cls.startsWith("club.sk1er.essential.")
            ||b.method_25369().getString().toLowerCase(java.util.Locale.ROOT).contains("essential")
            ||b.method_25369().toString().contains("key='essential.");
    }
    @Override protected void method_25426(){
        var box=page(252,260);
        int x=box.x()+9,w=box.w()-18,y=box.y()+26;
        var actions=new java.util.ArrayList<class_4185>();
        for(var child:title.method_25396())if(child instanceof class_4185 b&&b.field_22764&&owned(b))actions.add(b);
        int rows=Math.max(1,(box.h()-100)/23);
        first=Math.clamp(first,0,Math.max(0,actions.size()-rows));
        for(int i=first;i<Math.min(actions.size(),first+rows);i++){
            var b=actions.get(i);
            String name=b.method_25369().getString();
            var proxy=new PlayButton(new PlayLayout.Box(x,y,w,20),name.isBlank()?"Essential "+(i+1):name,()->{}){
                @Override public void method_25306(class_11907 input){if(b.field_22763&&b.field_22764)b.method_25306(input);}
            };
            proxy.field_22763=b.field_22763;method_37063(proxy);y+=23;
        }
        if(actions.size()>rows){
            button(x,y,w/2-2,"Previous",()->{first-=rows;method_41843();}).field_22763=first>0;
            button(x+w/2,y,w/2,"Next",()->{first+=rows;method_41843();}).field_22763=first+rows<actions.size();
        }
        button(x,box.bottom()-48,w,"Open original Essential menu",()->{
            MenuLook.choices().update("essential",1);MenuLook.save();field_22787.method_1507(title);
        }).tip("Switch to Vanilla Position. Return via Vesper menus.");
        button(x,box.bottom()-25,w,"Back",this::method_25419);
    }
    @Override protected void content(class_332 g){}
}
