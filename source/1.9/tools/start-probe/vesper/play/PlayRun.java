package vesper.play;

import com.mojang.authlib.minecraft.UserApiService;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.*;
import org.joml.Matrix3x2fStack;
import vesper.play.MenuChoices.*;
import vesper.play.PlayLayout.Box;

/** The part of PlayProbe inside the game's class loader, with the mixins applied. */
public final class PlayRun {
    private static Path dir,pictures;
    private static Client mc;
    private static int checks;
    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
        checks++;
        System.out.println("ok   "+what);
    }

    // ---------------------------------------------------------------- stand-ins

    /** Never constructed. Remembers what the menu asked for instead of doing it. */
    static class Client extends class_310 {
        Client(){super(null);}
        List<String> asked;
        @Override public void method_1507(class_437 next){
            asked.add("screen "+(next==null?"none":next.getClass().getSimpleName()));
            if(field_1755!=null)field_1755.method_25432();
            field_1755=next;
        }
        @Override public class_7196 method_41735(){
            return new class_7196(this,method_1586()){
                @Override public void method_57784(String id,Runnable cancelled){asked.add("open "+id);}
            };
        }
        @Override public void method_1592(){asked.add("quit");}
        class_333 narrator;
        @Override public class_333 method_44713(){return narrator;}
    }
    static class Quiet extends class_333 {
        Quiet(){super(null);}
        @Override public boolean method_1791(){return false;}
    }
    static class Panorama extends class_766 {
        Panorama(){super(null);}
        @Override public void method_3317(class_332 g,int w,int h,boolean spin){((Recorder)g).panorama();}
    }
    static class Settings extends class_315 {
        Settings(){super(null,null);}
        @Override public int method_57703(){return 0;}
    }
    static class NoHud extends class_329 {
        NoHud(){super(null);}
        @Override public void method_72738(){}
    }
    static class Letters extends class_327 {
        String broken;
        Letters(){super(null);}
        @Override public int method_1727(String s){if(s!=null&&s.equals(broken))throw new IllegalStateException("pretended");return s==null?0:s.codePointCount(0,s.length())*6;}
        @Override public int method_27525(class_5348 s){return method_1727(s.getString());}
        @Override public int method_30880(class_5481 s){int[] n={0};s.accept((i,style,point)->{n[0]+=6;return true;});return n[0];}
        @Override public List<class_5481> method_1728(class_5348 s,int w){return List.of(class_2477.method_10517().method_30934(s));}
        @Override public List<class_5348> method_72101(class_5348 s,int w){return List.of(s);}
        @Override public String method_27523(String s,int w){return s.substring(0,Math.min(s.length(),w/6));}
    }
    /** The real title screen, without the panorama's cube map, and with buttons as other mods add them after it is built. */
    static class Title extends class_442 {
        int others;
        final List<class_339> added=new ArrayList<>();
        @Override protected void method_57728(class_332 g,float delta){((Recorder)g).panorama();}
        void open(int w,int h){
            method_25423(w,h);
            added.clear();
            for(int i=0;i<others;i++)added.add(method_37063(class_4185.method_46430(class_2561.method_43470("Mod "+i),b->{})
                .method_46434(i%3==0?w/2-100:w/2+82+i%3*22,h/4+48+24*(i/3),i%3==0?200:20,20).method_46431()));
        }
    }
    static class Lost extends class_419 {
        Lost(){super(null,class_2561.method_43470("Connection lost"),class_2561.method_43470("Made up for this check"));}
        @Override protected void method_57728(class_332 g,float delta){((Recorder)g).panorama();}
        @Override protected void method_25426(){
            super.method_25426();
            method_37063(new class_357(10,10,150,20,class_2561.method_43470("Slider"),.5){
                @Override protected void method_25346(){}
                @Override protected void method_25344(){}
            });
        }
    }
    /** Remembers and draws what a screen draws. Never constructed either. */
    static class Recorder extends class_332 {
        Recorder(){super(null,null,0,0);}
        List<String> drawn;int w,h;Matrix3x2fStack stack;BufferedImage image;Graphics2D g;
        @Override public int method_51421(){return w;}
        @Override public int method_51443(){return h;}
        @Override public Matrix3x2fStack method_51448(){return stack;}
        @Override public void method_71048(){}
        @Override public void method_71278(){}
        @Override public void method_73199(){}
        @Override public void method_74037(class_11875 cursor){}
        @Override public boolean method_58135(int x,int y){return true;}
        void panorama(){g.setPaint(new GradientPaint(0,0,new Color(0x7fa7d8),0,h,new Color(0x4f7a45)));g.fillRect(0,0,w,h);}
        @Override public void method_25294(int x0,int y0,int x1,int y1,int c){g.setColor(new Color(c,true));g.fillRect(Math.min(x0,x1),Math.min(y0,y1),Math.abs(x1-x0),Math.abs(y1-y0));}
        @Override public void method_25296(int x0,int y0,int x1,int y1,int a,int b){drawn.add("shade");g.setPaint(new GradientPaint(0,y0,new Color(a,true),0,y1,new Color(b,true)));g.fillRect(x0,y0,x1-x0,y1-y0);}
        @Override public void method_51430(class_327 font,class_5481 s,int x,int y,int c,boolean shadow){
            var b=new StringBuilder();
            s.accept((i,style,point)->{b.appendCodePoint(point);return true;});
            write(b.toString(),x,y,c);
        }
        void write(String s,int x,int y,int c){
            drawn.add("text "+s);
            g.setColor(new Color(c,true));g.setFont(new Font(Font.MONOSPACED,Font.PLAIN,10));
            g.drawString(s,x,y+8);
        }
        void sprite(class_2960 id,int x,int y,int w,int h){drawn.add("sprite "+id.method_12832());g.setColor(new Color(0x90b0b0b0,true));g.fillRect(x,y,w,h);}
        @Override public void method_52706(RenderPipeline p,class_2960 id,int x,int y,int w,int h){sprite(id,x,y,w,h);}
        @Override public void method_71501(RenderPipeline p,class_2960 id,int x,int y,int w,int h,float a){sprite(id,x,y,w,h);}
        @Override public void method_52707(RenderPipeline p,class_2960 id,int x,int y,int w,int h,int c){sprite(id,x,y,w,h);}
        @Override public void method_25290(RenderPipeline p,class_2960 id,int x,int y,float u,float v,int w,int h,int tw,int th){sprite(id,x,y,w,h);}
        @Override public void method_25291(RenderPipeline p,class_2960 id,int x,int y,float u,float v,int w,int h,int tw,int th,int c){sprite(id,x,y,w,h);}
        /** The menu background's texture, over the whole window. */
        @Override public void method_25302(RenderPipeline p,class_2960 id,int x,int y,float u,float v,int w,int h,int sw,int sh,int tw,int th){drawn.add("texture "+id.method_12832());g.setColor(new Color(0x60000000,true));g.fillRect(x,y,w,h);}
        @Override public void method_70854(class_591 m,class_2960 id,float a,float b,float c,float d,int x0,int y0,int x1,int y1){drawn.add("player "+id.method_12832());g.setColor(new Color(0xb0d9a679,true));g.fillRect(x0+(x1-x0)/4,y0,(x1-x0)/2,y1-y0);}
        @Override public void method_51436(class_327 f,List<class_5481> lines,class_8000 at,int x,int y,boolean front){drawn.add("tooltip");}
        /** Labels of Minecraft's buttons go through a collector. */
        class_12225 labels(){
            return (class_12225)Proxy.newProxyInstance(PlayRun.class.getClassLoader(),new Class<?>[]{class_12225.class},(self,m,a)->{
                if(m.getName().equals("method_75770")){String s=((class_2561)a[0]).getString();int l=(int)a[1],r=(int)a[2],t=(int)a[3],b=(int)a[4];write(s,(l+r-s.length()*6)/2,(t+b-8)/2,0xffffffff);}
                return null;
            });
        }
        @Override public class_12225 method_75787(class_339 w,class_12228 how){return labels();}
        @Override public class_12225 method_75788(){return labels();}
        @Override public class_12225 method_75785(class_12228 how){return labels();}
        boolean has(String part){return drawn.stream().anyMatch(s->s.contains(part));}
    }

    private static Object blank(Class<?> type) throws ReflectiveOperationException{
        Field f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return ((sun.misc.Unsafe)f.get(null)).allocateInstance(type);
    }
    private static void put(Class<?> owner,String name,Object on,Object value) throws ReflectiveOperationException{
        Field f=owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(on,value);
    }
    private static Object get(Class<?> owner,String name,Object on) throws ReflectiveOperationException{
        Field f=owner.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(on);
    }
    private static void client() throws Exception{
        mc=(Client)blank(Client.class);
        mc.asked=new ArrayList<>();
        mc.narrator=(class_333)blank(Quiet.class);
        Class<?> c=class_310.class;
        put(c,"field_1700",null,mc);
        put(c,"field_1772",mc,new Letters());
        var options=(class_315)blank(Settings.class);
        options.field_1887=new ArrayList<>();
        put(class_315.class,"field_46855",options,new class_7172<>("probe",class_7172.method_42399(),class_7172.field_41333,class_7172.field_38278,true,b->{}));
        put(c,"field_1690",mc,options);
        put(c,"field_1697",mc,dir.toFile());
        put(c,"field_1748",mc,class_32.method_26999(dir.resolve("saves")));
        put(c,"field_1726",mc,new class_320("PlayerName",new UUID(1,2),"",Optional.empty(),Optional.empty()));
        put(c,"field_45899",mc,CompletableFuture.completedFuture(null));
        put(c,"field_47680",mc,CompletableFuture.completedFuture(UserApiService.OFFLINE_PROPERTIES));
        put(c,"field_25033",mc,true);
        put(c,"field_41782",mc,class_8015.field_41777);
        var renderer=blank(class_757.class);
        for(var f:class_757.class.getDeclaredFields())if(f.getType()==class_766.class)put(class_757.class,f.getName(),renderer,blank(Panorama.class));
        put(c,"field_1773",mc,renderer);
        put(c,"field_1705",mc,blank(NoHud.class));
        var sounds=blank(class_1144.class);
        put(class_1144.class,"field_5590",sounds,blank(class_1140.class));
        put(c,"field_1727",mc,sounds);
        var models=blank(class_1092.class);
        put(class_1092.class,"field_55473",models,class_5599.method_65522());
        put(c,"field_1763",mc,models);
    }
    private static Title title(int others) throws Exception{
        var t=new Title();
        put(class_442.class,"field_2586",t,new class_8519(class_2561.method_43470("splash")));
        // Not constructed: its constructor already asks the Realms server.
        var notices=blank(Notices.class);
        put(class_437.class,"field_22787",notices,mc);
        put(class_442.class,"field_2592",t,notices);
        t.others=others;
        mc.field_1755=t;
        return t;
    }
    static class Notices extends class_4399 {
        @Override protected void method_48640(){}
        @Override public void method_25432(){}
        @Override public void method_25426(){}
        @Override public void method_25393(){}
        @Override public void method_49589(){}
        @Override public void method_25394(class_332 g,int x,int y,float d){
            var r=(Recorder)g;
            var at=r.stack.transformPosition(new org.joml.Vector2f(r.w/2+100,r.h/4+48+48));   // the right end of Minecraft's Realms button
            r.drawn.add("notices "+Math.round(at.x)+","+Math.round(at.y));
        }
    }
    private static Recorder draw(class_437 s,int w,int h,String picture) throws Exception{
        var r=(Recorder)blank(Recorder.class);
        r.drawn=new ArrayList<>();r.w=w;r.h=h;r.stack=new Matrix3x2fStack(16);
        r.image=new BufferedImage(w*3,h*3,BufferedImage.TYPE_INT_RGB);
        r.g=r.image.createGraphics();
        r.g.scale(3,3);
        s.method_47413(r,-1,-1,0);
        if(picture!=null)javax.imageio.ImageIO.write(r.image,"png",pictures.resolve(picture+".png").toFile());
        return r;
    }

    // ---------------------------------------------------------------- made-up worlds and servers

    private static void world(String id,String name,long played) throws Exception{
        var version=new class_2487();
        version.method_10582("Name","1.21.11");version.method_10569("Id",class_155.method_16673().comp_4026().comp_4038());version.method_10556("Snapshot",false);version.method_10582("Series","main");
        var data=new class_2487();
        data.method_10566("Version",version);
        data.method_10569("DataVersion",class_155.method_16673().comp_4026().comp_4038());
        data.method_10569("version",19133);
        data.method_10582("LevelName",name);
        data.method_10544("LastPlayed",played);
        data.method_10569("GameType",0);
        var root=new class_2487();
        root.method_10566("Data",data);
        Path folder=Files.createDirectories(dir.resolve("saves").resolve(id));
        class_2507.method_30614(root,folder.resolve("level.dat"));
    }
    private static void servers(String[]... list) throws Exception{
        var all=new class_2499();
        for(var s:list){
            var one=new class_2487();
            one.method_10582("name",s[0]);one.method_10582("ip",s[1]);
            if(s.length>2)one.method_10582("icon",s[2]);
            all.add(one);
        }
        var root=new class_2487();
        root.method_10566("servers",all);
        class_2507.method_10630(root,dir.resolve("servers.dat"));
    }

    private static List<PlayButton> ours(class_437 s){return s.method_25396().stream().filter(PlayButton.class::isInstance).map(PlayButton.class::cast).toList();}
    private static List<PlayButton.Row> rows(class_437 s){return s.method_25396().stream().filter(PlayButton.Row.class::isInstance).map(PlayButton.Row.class::cast).toList();}
    private static PlayButton named(class_437 s,String text){
        return ours(s).stream().filter(b->!(b instanceof PlayButton.Row)&&b.method_25369().getString().equals(text)).findFirst().orElseThrow(()->new AssertionError("no button "+text+" in "+ours(s).stream().map(b->b.method_25369().getString()).toList()));
    }
    private static void press(class_437 s,String text){named(s,text).method_25306(null);}
    private static void worlds(class_437 s) throws Exception{
        for(int i=0;i<200;i++){s.method_25393();if(!rows(s).isEmpty())return;Thread.sleep(25);}
        throw new AssertionError("no worlds after 5 s");
    }
    private static Box box(class_339 w){return new Box(w.method_46426(),w.method_46427(),w.method_25368(),w.method_25364());}
    private static void apart(class_437 s,int w,int h,String what){
        var all=s.method_25396().stream().filter(c->c instanceof class_339 x&&x.field_22764).map(c->(class_339)c).toList();
        for(int i=0;i<all.size();i++){
            if(!box(all.get(i)).inside(w,h))throw new AssertionError(what+": outside "+all.get(i).method_25369().getString());
            for(int j=0;j<i;j++)if(box(all.get(i)).hits(box(all.get(j))))throw new AssertionError(what+": "+all.get(i).method_25369().getString()+" "+box(all.get(i))+" over "+all.get(j).method_25369().getString()+" "+box(all.get(j)));
        }
        check(true,what+": "+all.size()+" controls inside the window, none over another");
    }
    private static class_339 vanilla(class_437 s,String key){
        for(var c:s.method_25396())if(c instanceof class_339 w&&!(w instanceof PlayButton)&&w.method_25369().equals(class_2561.method_43471(key)))return w;
        throw new AssertionError("no "+key);
    }
    private static void choices(MenuChoices c) throws Exception{put(MenuLook.class,"choices",null,c);}

    // ---------------------------------------------------------------- the checks

    public static void run(Path folder,Path images) throws Throwable{
        dir=folder;pictures=images;
        class_155.method_36208();
        class_2966.method_12851();
        client();
        Path config=dir.resolve("config");

        // A profile without choices: Minecraft's title screen, untouched.
        var t=title(0);
        t.open(480,270);
        var r=draw(t,480,270,"vanilla");
        check(ours(t).isEmpty()&&vanilla(t,"menu.singleplayer").field_22764,"no choices: nothing of Vesper in the title screen");
        check(r.has("title/minecraft")&&r.has("sprite widget/button"),"no choices: Minecraft's logo and buttons");
        check(Files.notExists(config.resolve(MenuChoices.FILE)),"no choices: no file written");

        // Choices, the tour, and an empty profile.
        MenuChoices.firstRun(config,Map.of(Surface.MAIN,Look.VESPER,Surface.CONNECTING,Look.VESPER,Surface.LOADING,Look.VESPER));
        choices(MenuChoices.at(config));
        t=title(0);t.open(480,270);
        r=draw(t,480,270,"empty-profile");
        check(!r.has("title/")&&!r.has("splash")&&!r.has("widget/button"),"Vesper: no logo, no Minecraft buttons");
        check(r.has("player ")&&r.has("text PlayerName"),"Vesper: the player with the default skin and name, offline");
        for(String k:List.of("menu.singleplayer","menu.multiplayer","menu.online","menu.options","menu.quit"))check(!vanilla(t,k).field_22764,"hidden: "+k);
        t.method_25393();
        check(mc.field_1755 instanceof TourScreen,"the tour opens once the menu is there");
        var tour=mc.field_1755;
        for(int[] size:new int[][]{{320,240},{480,270}}){tour.method_25423(size[0],size[1]);apart(tour,size[0],size[1],"tour at "+size[0]+"x"+size[1]);}
        press(tour,"Next");press(tour,"Next");
        draw(tour,480,270,"tour");
        press(tour,"Done");
        check(mc.field_1755==t&&MenuChoices.at(config).tourSeen(),"the tour ends at the menu and is remembered");
        t.open(480,270);
        mc.asked.clear();
        for(int i=0;i<40&&!hasButton(t,"Create world");i++){t.method_25393();Thread.sleep(25);}
        check(mc.asked.isEmpty(),"no second tour");
        check(named(t,"Create world").field_22763&&draw(t,480,270,null).has("No worlds here yet."),"no worlds: says so and offers to create one");
        press(t,"Multiplayer");
        check(draw(t,480,270,null).has("No saved servers")&&!named(t,"Play selected").field_22763,"no servers: says so, Play is off");
        press(t,"Singleplayer");

        // Real level.dat files, one damaged, one in a folder that disappears.
        world("Old","Old world",1_600_000_000_000L);
        world("New World","My newest world with quite a long name",1_766_000_000_000L);
        world("Middle","Middle",1_700_000_000_000L);
        Files.createDirectories(dir.resolve("saves/Broken"));
        Files.writeString(dir.resolve("saves/Broken/level.dat"),"not a level");
        servers(new String[]{"First server","one.example"},new String[]{"Picture broken","two.example","bm90IGEgcG5n"},new String[]{"","four.example:notaport"});
        byte[] serversBefore=Files.readAllBytes(dir.resolve("servers.dat"));
        t.open(480,270);worlds(t);
        var names=rows(t).stream().map(x->x.entry.id()).toList();
        check(names.indexOf("New World")<names.indexOf("Middle")&&names.indexOf("Middle")<names.indexOf("Old")&&names.contains("Broken"),"worlds in the order they were played: "+names);
        r=draw(t,480,270,"worlds");
        check(rows(t).get(names.indexOf("Broken")).entry.blocked()!=null,"a damaged world is listed but not playable from here");
        check(rows(t).get(names.indexOf("New World")).selected&&named(t,"Play selected").field_22763,"the last playable world is selected, not the damaged one");
        mc.asked.clear();
        var old=rows(t).get(names.indexOf("Old"));
        old.method_25306(null);
        check(mc.asked.isEmpty()&&old.selected,"one click only selects");
        press(t,"Play selected");
        check(mc.asked.equals(List.of("open Old")),"Play opens the selected world with Minecraft's own flow");
        mc.asked.clear();
        rows(t).get(names.indexOf("Middle")).method_25348(new class_11909(0,0,new class_11910(0,0)),true);
        check(mc.asked.equals(List.of("open Middle")),"a double click opens it");
        rows(t).get(names.indexOf("Broken")).method_25306(null);
        check(!named(t,"Play selected").field_22763,"Play is off for a damaged world");
        old.method_25306(null);
        mc.asked.clear();
        try(var all=Files.walk(dir.resolve("saves/Old"))){for(Path p:all.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}
        press(t,"Play selected");
        check(mc.asked.isEmpty()&&draw(t,480,270,null).has("no longer there"),"a world deleted meanwhile is not opened");
        check(old.method_25360().getString().contains("Old world"),"the narrator gets the world's name");

        // Servers. Nothing here may connect.
        press(t,"Multiplayer");
        r=draw(t,480,270,"servers");
        check(rows(t).size()==3&&!r.has("one.example"),"three saved servers, addresses not shown");
        check(rows(t).get(1).entry.icon()==null,"a broken server picture is left out");
        check(rows(t).get(2).entry.blocked()!=null,"an invalid address is not playable");
        mc.asked.clear();
        mc.field_1690.field_21840=false;
        press(t,"Play selected");
        check(mc.asked.equals(List.of("screen class_4749")),"Minecraft's multiplayer notice comes first");
        mc.field_1755=t;t.open(480,270);
        mc.field_1690.field_21840=true;
        servers(new String[]{"Another server","three.example"});
        mc.asked.clear();
        rows(t).get(0).method_25306(null);
        press(t,"Play selected");
        check(mc.asked.isEmpty()&&draw(t,480,270,null).has("changed or removed"),"a server removed meanwhile is not joined");
        check(rows(t).size()==1&&rows(t).get(0).entry.name().equals("Another server"),"and the list is read again");
        // With a connection already running Minecraft's code stops at its first line, so this goes as far as it can offline.
        mc.field_1755=(class_437)blank(class_412.class);
        press(t,"Play selected");
        check(mc.asked.isEmpty(),"Play hands a saved server to Minecraft's connect code");
        mc.field_1755=t;
        servers(new String[]{"First server","one.example"},new String[]{"Picture broken","two.example","bm90IGEgcG5n"},new String[]{"","four.example:notaport"});
        t.open(480,270);
        check(Arrays.equals(serversBefore,Files.readAllBytes(dir.resolve("servers.dat"))),"servers.dat is only read");

        // The rest of the top bar and the small controls.
        mc.asked.clear();
        press(t,"Settings");check(mc.asked.equals(List.of("screen class_429")),"Settings opens Minecraft's options");
        mc.field_1755=t;mc.asked.clear();
        press(t,"Mods");check(mc.field_1755 instanceof ModsScreen,"Mods opens the list");
        mc.field_1755.method_25423(320,240);draw(mc.field_1755,320,240,"mods");apart(mc.field_1755,320,240,"mods");
        mc.field_1755.method_25419();check(mc.field_1755==t,"and returns");
        t.open(480,270);press(t,"Singleplayer");worlds(t);mc.asked.clear();
        press(t,"All worlds");check(mc.asked.equals(List.of("screen class_526")),"All worlds opens Minecraft's list");
        mc.field_1755=t;mc.asked.clear();
        press(t,class_2561.method_43471("menu.quit").getString());check(mc.asked.equals(List.of("quit")),"Quit quits");
        press(t,"Play");check(rows(t).isEmpty()&&!hasButton(t,"All worlds"),"Play hides the panel");
        press(t,"Play");
        check(hasButton(t,"All worlds"),"and shows it again");

        keyboard(t);
        sizes(config);
        otherMods();
        replays();
        lookScreen(config,t);
        looks();
        failure();
        System.out.println("PlayRun passed: "+checks+" checks.");
    }
    private static boolean hasButton(class_437 s,String text){return ours(s).stream().anyMatch(b->b.method_25369().getString().equals(text));}

    private static void keyboard(Title t) throws Exception{
        t.open(480,270);worlds(t);draw(t,480,270,null);
        put(class_310.class,"field_41782",mc,class_8015.field_41780);
        var reached=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        for(int i=0;i<60;i++){
            t.method_25404(new class_11908(258,0,0));
            if(t.method_25399()!=null)reached.add(t.method_25399());
        }
        for(var c:t.method_25396())if(c instanceof class_4185 b){
            if(b.field_22764&&b.field_22763)check(reached.contains(b),"Tab reaches "+b.method_25369().getString());
            else if(reached.contains(b))throw new AssertionError("Tab reaches the hidden "+b.method_25369().getString());
        }
        t.method_25395(named(t,"Multiplayer"));
        t.method_25404(new class_11908(257,0,0));
        check(rows(t).size()==3&&t.method_25399()==named(t,"Multiplayer"),"Enter changes the tab and the focus stays");
        check(named(t,"Multiplayer").method_25360().getString().contains("selected"),"the narrator says which tab is selected");
        press(t,"Singleplayer");
        put(class_310.class,"field_41782",mc,class_8015.field_41777);
    }
    private static void sizes(Path config) throws Exception{
        for(int[] s:new int[][]{{320,240},{427,240},{640,360},{960,540},{280,170}}){
            var t=title(0);t.open(s[0],s[1]);worlds(t);
            var r=draw(t,s[0],s[1],"main-"+s[0]+"x"+s[1]);
            check(PlayMenu.visible,"Vesper menu at "+s[0]+"x"+s[1]);
            apart(t,s[0],s[1],s[0]+"x"+s[1]);
            var realms=ours(t).stream().filter(b->b.method_25369().equals(class_2561.method_43470(class_2561.method_43471("menu.online").getString()))).findFirst().orElseThrow();
            var at=r.drawn.stream().filter(d->d.startsWith("notices ")).findFirst().orElseThrow();
            check(at.startsWith("notices "+(realms.method_46426()+realms.method_25368())+","),"Realms notices follow the Realms button: "+at);
        }
        var small=title(0);small.open(250,150);draw(small,250,150,null);
        check(!PlayMenu.visible&&vanilla(small,"menu.singleplayer").field_22764,"a very small window gets the vanilla menu");
        small.open(480,270);draw(small,480,270,null);
        check(PlayMenu.visible,"and Vesper's again when it grows");
        var c=MenuLook.choices();
        c.set(Surface.MAIN,Look.VANILLA);
        var plain=title(0);plain.open(480,270);
        var r=draw(plain,480,270,"vanilla-with-way-back");
        check(ours(plain).size()==1&&r.has("title/minecraft"),"vanilla chosen: only the way back is added");
        mc.asked.clear();press(plain,"Vesper menus");
        check(mc.field_1755 instanceof MenuLookScreen,"which opens the choices");
        c.set(Surface.MAIN,Look.VESPER);
    }
    private static void otherMods() throws Exception{
        for(int[] s:new int[][]{{320,240},{480,270},{960,540}}){
            var t=title(3);t.open(s[0],s[1]);worlds(t);
            draw(t,s[0],s[1],"other-mods-"+s[0]+"x"+s[1]);
            check(PlayMenu.visible&&t.added.stream().allMatch(w->w.field_22764),"buttons of other mods stay at "+s[0]+"x"+s[1]);
            apart(t,s[0],s[1],"with other mods "+s[0]+"x"+s[1]);
        }
        var full=title(36);full.open(320,240);draw(full,320,240,null);
        full.others=0;
        full.method_25393();
        draw(full,320,240,null);
        check(!PlayMenu.visible&&vanilla(full,"menu.singleplayer").field_22764&&vanilla(full,"menu.quit").field_22764,"too many buttons of other mods: the vanilla menu");
    }
    private static void replays() throws Exception{
        var opened=new ArrayList<String>();
        Replays.provide(new Replays.Provider(){
            @Override public String name(){return "Probe replays";}
            @Override public boolean available(){return true;}
            @Override public void open(class_437 parent){opened.add("opened");}
        });
        var t=title(0);t.open(480,270);
        press(t,"Replays");press(t,"Open replays");
        check(opened.size()==1,"a supported replay mod gets its tab");
        Replays.provide(new Replays.Provider(){
            @Override public String name(){return "";}
            @Override public boolean available(){throw new IllegalStateException("pretended");}
            @Override public void open(class_437 parent){}
        });
        t=title(0);t.open(480,270);
        check(!hasButton(t,"Replays")&&hasButton(t,"All worlds")&&!MenuLook.broken,"a failing one has none, and the menu works");
    }
    private static void lookScreen(Path config,Title t) throws Exception{
        var before=MenuLook.choices().snapshot();
        var s=new MenuLookScreen(t);
        for(int[] size:new int[][]{{320,240},{480,270}}){s.method_25423(size[0],size[1]);apart(s,size[0],size[1],"menu look at "+size[0]+"x"+size[1]);}
        draw(s,480,270,"menu-look");
        press(s,"Use Vesper for all");
        check(Arrays.stream(Surface.values()).allMatch(MenuChoices.at(config)::vesper),"use all is saved");
        press(s,"Use vanilla for all");
        check(!MenuChoices.at(config).any(),"use none is saved");
        press(s,"Undo changes");
        check(MenuChoices.at(config).snapshot().equals(before)&&!named(s,"Undo changes").field_22763,"undo brings the earlier choices back");
        press(s,"Pause menu: Vanilla");
        check(MenuChoices.at(config).vesper(Surface.PAUSE)&&hasButton(s,"Pause menu: Vesper"),"one menu at a time");
        press(s,"Undo changes");
    }
    private static void looks() throws Exception{
        var expected=Map.of(class_4288.class,Surface.SETTINGS,class_4189.class,Surface.SETTINGS,class_525.class,Surface.WORLDS,class_524.class,Surface.WORLDS,
            class_412.class,Surface.CONNECTING,class_4325.class,Surface.REALMS,class_433.class,Surface.PAUSE,class_3928.class,Surface.LOADING);
        expected.forEach((type,surface)->check(MenuLook.surface(type)==surface,type.getSimpleName()+" is "+surface));
        check(MenuLook.surface(ModsScreen.class)==null&&MenuLook.surface(class_490.class)==null,"other screens are left alone");

        var s=new Lost();mc.field_1755=s;s.method_25423(480,270);
        var r=draw(s,480,270,"connecting-vesper");
        check(r.has("shade")&&!r.has("sprite widget/")&&r.has("text Slider"),"connecting in Vesper's look: shade, button and slider");
        check(!MenuLook.broken,"without a fault");
        mc.field_1690.field_1887.add("high_contrast");
        check(draw(s,480,270,null).has("sprite widget/button"),"high contrast keeps Minecraft's buttons");
        mc.field_1690.field_1887.clear();
        MenuLook.choices().set(Surface.CONNECTING,Look.VANILLA);
        r=draw(s,480,270,"connecting-vanilla");
        check(!r.has("shade")&&r.has("sprite widget/button")&&r.has("sprite widget/slider")&&r.has("sprite widget/slider_handle"),"connecting in Minecraft's look: nothing changed");

        var loading=(class_437)blank(class_3928.class);
        mc.field_1755=loading;
        var bar=class_3928.class.getDeclaredMethod("method_72799",class_332.class,int.class,int.class,int.class,int.class,float.class);
        bar.setAccessible(true);
        for(boolean on:new boolean[]{true,false}){
            MenuLook.choices().set(Surface.LOADING,on?Look.VESPER:Look.VANILLA);
            var g=(Recorder)blank(Recorder.class);
            g.drawn=new ArrayList<>();g.image=new BufferedImage(220,20,BufferedImage.TYPE_INT_RGB);g.g=g.image.createGraphics();
            bar.invoke(loading,g,10,5,200,2,.5f);
            check((g.image.getRGB(20,5)&0xffffff)==(on?vesper.hud.Paint.ACCENT&0xffffff:0x00ff00),"loading bar "+(on?"in the accent colour":"as Minecraft draws it"));
        }
    }
    /** Last, because it turns the menus off for good. */
    private static void failure() throws Exception{
        var letters=(Letters)mc.field_1772;
        letters.broken="Menu look";
        var t=title(0);t.open(480,270);
        t.method_25393();
        var r=draw(t,480,270,null);
        check(MenuLook.broken&&ours(t).isEmpty(),"a fault removes everything of Vesper");
        for(String k:List.of("menu.singleplayer","menu.multiplayer","menu.online","menu.options","menu.quit"))check(vanilla(t,k).field_22764,"back: "+k);
        check(r.has("title/minecraft"),"and Minecraft's logo is back");
        letters.broken=null;
    }
}
