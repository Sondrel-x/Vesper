package vesper.play;

import com.mojang.authlib.GameProfile;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.*;
import vesper.hud.Paint;
import vesper.play.MenuChoices.Surface;
import vesper.play.PlayLayout.Box;

/**
 * Vesper's main menu, laid over Minecraft's own title screen. The screen object stays Minecraft's, so other mods and the
 * benchmark still find it. Its buttons are only hidden, and pressed for the player, so their behaviour and any change
 * another mod made to them stay. When something does not fit or fails, the vanilla menu is shown.
 */
public final class PlayMenu {
    private enum Tab { WORLDS, SERVERS, REPLAYS }
    /** Remembered until the game closes. */
    private static Tab tab=Tab.WORLDS;
    private static CompletableFuture<GameProfile> profile;

    private final class_442 screen;
    private final TitleHost host;
    private final class_310 mc=class_310.method_1551();
    private final PlayLists lists=new PlayLists(mc);
    private final List<class_339> mine=new ArrayList<>(), panel=new ArrayList<>();
    private final Set<class_339> known=Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<PlayButton> tabs=new ArrayList<>();
    private PlayLayout plan;               // null: the vanilla menu is showing
    private class_339 singleplayer,multiplayer,realms,options,quit;
    private Box realmsWas;                 // where Minecraft drew it, for the Realms notices
    private class_8765 figure;
    private PlayButton playTab,play;
    private PlayLists.Entry world,server;
    private Replays.Provider replays;
    private boolean open=true,settled,crowded,rebuild;
    private String note="";

    public PlayMenu(class_442 screen,TitleHost host){this.screen=screen;this.host=host;}
    public boolean showing(){return plan!=null&&!MenuLook.broken;}

    // ---------------------------------------------------------------- building

    /** After Minecraft and the mixins of other mods have added their buttons, at the start and on every resize. */
    public void init(){
        plan=null;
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
            wayBack();
            return;
        }
        replays=Replays.present();
        if(tab==Tab.REPLAYS&&replays==null)tab=Tab.WORLDS;
        var labels=List.of("Play","Wardrobe","Mods","Settings");
        plan=PlayLayout.of(screen.field_22789,screen.field_22790,labels.stream().mapToInt(PlayButton.font()::method_1727).toArray(),replays==null?2:3);

        for(var b:List.of(singleplayer,multiplayer,options,quit))b.field_22764=false;
        if(realms!=null)realms.field_22764=false;

        playTab=add(new PlayButton(plan.nav().get(0),"Play",()->{open=!open;fill();}));
        playTab.tip("Show or hide the Play panel");
        add(new PlayButton(plan.nav().get(1),"Wardrobe",()->mc.method_1507(new vesper.cosmetics.WardrobeScreen(screen))));
        add(new PlayButton(plan.nav().get(2),"Mods",()->mc.method_1507(ModsScreen.open(screen))));
        add(new PlayButton(plan.nav().get(3),"Settings",()->press(options)));
        add(new PlayButton(plan.looks(),"Menu look",()->mc.method_1507(new MenuLookScreen(screen)))).tip("Choose Vesper's or Minecraft's look for each menu");
        add(new PlayButton(plan.quit(),quit.method_25369().getString(),()->press(quit)));
        figure();
        lists.reload();
        fill();
    }
    /** Minecraft's own buttons, by their translation key. False when one is missing: another mod has its own title screen. */
    private boolean findVanilla(){
        singleplayer=multiplayer=realms=options=quit=null;
        var icons=new ArrayList<class_339>();
        for(var child:screen.method_25396()){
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
    private void wayBack(){
        if(!MenuLook.choices().exists()||screen.field_22789<PlayLayout.MIN_WIDTH)return;
        var b=new Box(screen.field_22789-98,6,92,18);
        for(int i=0;i<4;i++,b=new Box(b.x(),b.y()+22,b.w(),b.h())){
            boolean clear=true;
            for(var child:screen.method_25396())if(child instanceof class_339 w&&w.field_22764)clear&=!box(w).hits(b);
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
                tab=which;note="";fill();
            })));
        }
        for(int i=0;i<tabs.size();i++)tabs.get(i).selected=tab.ordinal()==i;
        if(tab==Tab.REPLAYS){
            var provider=replays;
            var b=addToPanel(new PlayButton(plan.play(),"Open replays",()->provider.open(screen)));
            b.primary=true;
            b.tip(provider.name());
        }else{
            boolean worlds=tab==Tab.WORLDS;
            var entries=worlds?lists.worlds():lists.servers();
            var kept=worlds?world:server;
            var shown=entries.subList(0,Math.min(entries.size(),plan.rows().size()));
            // What was selected before, if it is still on show, otherwise the first that can be played.
            var chosen=shown.stream().filter(e->kept!=null&&e.id().equals(kept.id())&&e.name().equals(kept.name())).findFirst()
                .or(()->shown.stream().filter(e->e.blocked()==null).findFirst()).orElse(shown.isEmpty()?null:shown.get(0));
            if(worlds)world=chosen;else server=chosen;
            for(int i=0;i<shown.size();i++){
                var e=shown.get(i);
                addToPanel(new PlayButton.Row(plan.rows().get(i),e,()->choose(e),this::start)).selected=e==chosen;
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
        if(plan.figure()==null)return;
        try{
            if(figure==null)figure=new class_8765(plan.figure().w(),plan.figure().h(),mc.method_31974(),skin());
            var f=plan.figure();
            figure.method_46421(f.x());figure.method_46419(f.y());figure.method_25358(f.w());figure.method_53533(f.h());
            figure.field_22764=true;
            add(figure);
        }catch(RuntimeException e){figure=null;System.err.println("Vesper menus: player not shown: "+e);} // the name still is
    }
    /**
     * The skin of the account that is signed in. Minecraft looks its profile up at the start; waiting for that must not
     * hold up the menu, so the default skin is shown until it is there, and always when offline.
     */
    private Supplier<class_8685> skin(){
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
            if(lists.poll())fill();
            // Once, after the game has finished loading. It never opens over a world or another screen.
            if(mc.field_1755==screen&&mc.method_18506()==null)vesper.hud.Setup.tick();
            if(!MenuLook.choices().tourSeen()&&mc.field_1755==screen&&mc.method_18506()==null)mc.method_1507(new TourScreen(screen));
        }catch(RuntimeException|LinkageError e){fail("main menu",e);}
    }

    /**
     * Before the first frame, when mods that wait for the finished screen have added their buttons too: whatever would lie
     * under the menu moves to a free column. Mod Menu's own button is replaced by "Mods" in the top bar.
     */
    private void settle(){
        settled=true;
        var moved=new ArrayList<class_339>();
        var free=new ArrayList<Box>();
        var taken=new ArrayList<>(plan.taken());
        if(plan.figure()!=null)taken.add(plan.figure());
        for(var child:screen.method_25396()){
            if(!(child instanceof class_339 w)||!w.field_22764||known.contains(w)||mine.contains(w))continue;
            if(ModsScreen.modMenu()&&w.getClass().getName().startsWith("com.terraformersmc.modmenu.")){w.field_22764=false;continue;}
            var b=box(w);
            if(taken.stream().anyMatch(b::hits))moved.add(w);else free.add(b);
        }
        var places=plan.extras(moved.stream().map(PlayMenu::box).toList(),free);
        if(places==null){
            System.out.println("Vesper menus: "+moved.size()+" buttons of other mods do not fit beside the Play menu, showing the vanilla menu.");
            crowded=true;plan=null;visible=false;rebuild=true;
            return;
        }
        for(int i=0;i<places.size();i++){
            var b=places.get(i);var w=moved.get(i);
            w.method_46421(b.x());w.method_46419(b.y());
            if(w.method_25368()>b.w())w.method_25358(b.w());
        }
        placeIcons();
        if(figure!=null&&plan.figure()!=null)for(var b:places)if(b.hits(plan.figure())||b.hits(plan.name()))figure.field_22764=false;
    }
    private void placeIcons(){
        for(int i=0;i<icons.size();i++){
            var b=i==0?plan.language():plan.accessibility();
            icons.get(i).method_46421(b.x());icons.get(i).method_46419(b.y());
        }
    }

    /** Between the panorama and the buttons. */
    public void background(class_332 g){
        if(!showing())return;
        try{
            if(!settled)settle();
            if(plan==null)return;
            float a=playTab.method_75798();     // Minecraft fades the first title screen in
            int w=screen.field_22789,h=screen.field_22790;
            g.method_25296(0,0,w,h,Paint.fade(0x38080510,a),Paint.fade(0x70080510,a));
            var first=plan.nav().get(0);var last=plan.nav().get(plan.nav().size()-1);
            surface(g,new Box(first.x()-3,first.y()-3,last.right()-first.x()+6,first.h()+6),a);
            if(plan.name()!=null&&(figure==null||figure.field_22764)){
                String name=PlayButton.fit(mc.method_1548().method_1676(),plan.name().w());
                g.method_25303(PlayButton.font(),name,plan.name().x()+(plan.name().w()-PlayButton.font().method_1727(name))/2,plan.name().y()+1,Paint.fade(0xfff5ecff,a));
            }
            if(!open)return;
            surface(g,plan.panel(),a);
            g.method_25294(plan.panel().x()+8,plan.panel().y(),plan.panel().x()+64,plan.panel().y()+2,Paint.fade(Paint.ACCENT,a));
            String line=!note.isEmpty()?note:tab==Tab.WORLDS?lists.worldNote():tab==Tab.SERVERS?lists.serverNote():replays.name();
            // A note about a missing entry goes above the panel, the others in the place of the rows.
            if(!note.isEmpty())noteAt(g,line,Math.max(27,plan.panel().y()-12),a);
            else if(!line.isEmpty()&&panel.stream().noneMatch(PlayButton.Row.class::isInstance))noteAt(g,line,plan.rows().get(0).y()+8,a);
        }catch(RuntimeException|LinkageError e){fail("main menu",e);}
    }
    private void noteAt(class_332 g,String line,int y,float a){
        g.method_25303(PlayButton.font(),PlayButton.fit(line,plan.panel().w()-16),plan.panel().x()+8,y,Paint.fade(0xffd8cde6,a));
    }
    private static void surface(class_332 g,Box b,float a){
        Paint.round(g,b.x()-1,b.y()-1,b.w()+2,b.h()+2,Paint.fade(Paint.EDGE,a));
        int violet=Paint.mix(Paint.BASE,Paint.ACCENT,.16f)&0xffffff;
        Paint.round(g,b.x(),b.y(),b.w(),b.h(),Paint.fade((MenuLook.highContrast()?0xf4000000:0xb0000000)|violet,a));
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
        try{lists.close();}catch(RuntimeException e){System.err.println("Vesper menus: icons not freed: "+e);}
    }
}

