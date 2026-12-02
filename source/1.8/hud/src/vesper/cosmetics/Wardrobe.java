package vesper.cosmetics;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

public final class Wardrobe {
    static final Path dir=FabricLoader.getInstance().getConfigDir();
    private static final Properties prefs=new Properties();
    static {
        var file=dir.resolve("vesper-cosmetics.properties");
        if(Files.isRegularFile(file)) try(var in=Files.newInputStream(file)){prefs.load(in);}catch(Exception ignored){}
    }
    static String account(){return String.valueOf(class_310.method_1551().method_1548().method_44717());}
    private static UUID selectionAccount;
    private static String sourceStyle,selectedStyle;
    static String selected(){
        UUID id=class_310.method_1551().method_1548().method_44717();
        String raw=prefs.getProperty("style","badge");
        if(!Objects.equals(id,selectionAccount) || !raw.equals(sourceStyle)){
            selectionAccount=id;sourceStyle=raw;
            String value=CapeAccess.outfit(raw,String.valueOf(id));
            selectedStyle=Closet.valid(value)?value:"badge";
        }
        return selectedStyle;
    }
    static String saved(int index){return CapeAccess.outfit(prefs.getProperty("look"+index,""),account());}
    static boolean enabled(){return Boolean.parseBoolean(prefs.getProperty("cosmeticsEnabled",prefs.getProperty("sharing","true")));}
    static String status="Local preview";
    static void set(String key,String value){
        prefs.remove("customPixels");prefs.setProperty(key,value);next=0;
        if(key.equals("cosmeticsEnabled"))prefs.remove("sharing");
        try {Files.createDirectories(dir);Path tmp=Files.createTempFile(dir,"wardrobe",".tmp");
            try{try(var out=Files.newOutputStream(tmp)){prefs.store(out,"Vesper cosmetics");}
                Files.move(tmp,dir.resolve("vesper-cosmetics.properties"),StandardCopyOption.REPLACE_EXISTING);}
            finally{Files.deleteIfExists(tmp);}
        }catch(Exception ex){status="Could not save this choice";}
    }
    // Only the Vesper repository can select the shared production host.
    private static volatile URI published;
    private static long nextLookup;
    private static CompletableFuture<Void> lookup;
    private static URI publishedEndpoint(){
        if(published!=null)return published;
        long now=System.nanoTime();
        if((lookup==null || lookup.isDone()) && (nextLookup==0 || now>=nextLookup)){
            nextLookup=now+TimeUnit.MINUTES.toNanos(2);
            lookup=CompletableFuture.runAsync(()->{
                try{
                    URI manifest=URI.create("https://raw.githubusercontent.com/Sondrel-x/Vesper/main/wardrobe-service-url.txt");
                    var connection=(java.net.HttpURLConnection)manifest.toURL().openConnection();
                    connection.setConnectTimeout(5000);
                    connection.setReadTimeout(5000);
                    connection.setInstanceFollowRedirects(false);
                    try{
                        if(connection.getResponseCode()!=200)return;
                        try(var input=connection.getInputStream()){
                            byte[] bytes=input.readNBytes(513);
                            if(bytes.length>512)return;
                            URI host=URI.create(new String(bytes,java.nio.charset.StandardCharsets.UTF_8).strip());
                            if("https".equals(host.getScheme()) && host.getHost()!=null && host.getUserInfo()==null
                                && host.getQuery()==null && host.getFragment()==null
                                && (host.getPath().isEmpty() || host.getPath().equals("/")))published=host;
                        }
                    }finally{connection.disconnect();}
                }catch(Exception ignored){ /* Retry outside the game thread. */ }
            });
        }
        return published;
    }
    static URI endpoint(){
        try{
            String value=System.getProperty("vesper.presenceUrl",prefs.getProperty("service","")).strip();
            if(value.isEmpty())return publishedEndpoint();
            URI url=URI.create(value);
            if(url.getHost()==null || url.getUserInfo()!=null || url.getFragment()!=null || url.getQuery()!=null)return null;
            if("https".equals(url.getScheme()) || ("http".equals(url.getScheme()) && Set.of("localhost","127.0.0.1").contains(url.getHost())))return url;
        }catch(Exception ignored){}
        return null;
    }
    private static final class_2583 font=class_2583.field_24360.method_27704(
        new class_11719.class_11721(class_2960.method_60655("vesper","badge")));
    static int colour(String style){var head=Closet.byId.get(Closet.slot(style,"Headwear"));return head==null?0xc9a6ff:head.color();}
    public static class_5250 badge(String style){return class_2561.method_43470("\ue001").method_10862(font).method_54663(0xc9a6ff);}
    private static Object connection;
    private static UUID self;
    private static URI service;
    private static Map<UUID,String> peers=Map.of();
    private static CompletableFuture<Map<UUID,String>> pending;
    private static long next,expires;
    private static int ticks;
    static boolean local(UUID id){
        var player=class_310.method_1551().field_1724;
        return id.equals(self)||(player!=null && id.equals(player.method_5667()));
    }
    public static String styleFor(UUID id){
        if(local(id))return enabled()?selected():"badge";
        String wire=System.nanoTime()<expires ? peers.get(id):null;
        if(wire==null)return null;
        if(!enabled())return "badge";
        int sep=wire.indexOf('|');return sep<0?wire:wire.substring(0,sep);
    }
    public static void tick(class_310 mc){
        var session=mc.method_1548();
        UUID id=session.method_44717();
        var network=mc.field_1724==null ? null : mc.method_1562();
        boolean online=mc.method_1558()!=null && network!=null && id!=null;
        URI wanted=online?endpoint():null;
        if(connection!=network || !Objects.equals(self,id) || !Objects.equals(service,wanted)){
            if(service!=null)Presence.leave(service);
            next=0;expires=0;peers=Map.of();pending=null;paths.clear();WorldTrails.clear();
            connection=network;self=id;service=wanted;
        }
        if(mc.field_1724!=null && mc.field_1687!=null && ++ticks%2==0){
            WorldTrails.advance(ticks);
            if(enabled())emitTrails(mc);else {paths.clear();WorldTrails.clear();}
        }
        if(network==null)return;
        if(service==null){
            status=mc.method_1558()==null?"Local world":"Multiplayer wardrobe service unavailable";
            return;
        }
        long now=System.nanoTime();
        if(pending!=null && pending.isDone()){
            try{peers=pending.join();expires=now+TimeUnit.SECONDS.toNanos(35);status="Sharing with Vesper players";}
            catch(CompletionException ex){status="Service unavailable · retrying";}
            pending=null;
        }
        if(now<next || pending!=null)return;
        next=now+TimeUnit.SECONDS.toNanos(15);
        var ids=network.method_2880().stream().map(p->p.method_2966().id().toString().replace("-","")).toList();
        pending=Presence.sync(service,id,session.method_1676(),session.method_1674(),enabled()?selected():"badge",ids);
    }
    private record Stroke(class_2400 particle,int pattern,double spacing,double height){}
    private static final Map<String,Stroke> strokes=Map.ofEntries(
        Map.entry("frost",new Stroke(class_2398.field_28013,1,0.28,0.2)) /* SNOWFLAKE */,
        Map.entry("petal",new Stroke(class_2398.field_43379,3,0.55,0.9)) /* CHERRY_LEAVES */,
        Map.entry("comet",new Stroke(class_2398.field_27783,0,0.25,0.45)) /* SMALL_FLAME */,
        Map.entry("wisp",new Stroke(class_2398.field_22246,2,0.38,0.6)) /* SOUL_FIRE_FLAME */,
        Map.entry("v300",new Stroke(class_2398.field_56509,3,0.42,0.8)) /* FIREFLY */,
        Map.entry("v301",new Stroke(class_2398.field_11215,1,0.32,0.75)) /* ENCHANT */,
        Map.entry("v302",new Stroke(class_2398.field_11207,2,0.39,0.7)) /* END_ROD */,
        Map.entry("v303",new Stroke(class_2398.field_43379,2,0.47,1.1)) /* CHERRY_LEAVES */,
        Map.entry("v304",new Stroke(class_2398.field_28013,3,0.27,0.5)) /* SNOWFLAKE */,
        Map.entry("v305",new Stroke(class_2398.field_29644,1,0.34,0.45)) /* ELECTRIC_SPARK */,
        Map.entry("v306",new Stroke(class_2398.field_23190,0,0.36,0.5)) /* REVERSE_PORTAL */,
        Map.entry("v307",new Stroke(class_2398.field_28802,3,0.45,1)) /* FALLING_SPORE_BLOSSOM */,
        Map.entry("v308",new Stroke(class_2398.field_11208,4,0.36,0.8)) /* ENCHANTED_HIT */,
        Map.entry("v309",new Stroke(class_2398.field_11230,1,0.58,0.34)) /* ITEM_SNOWBALL */,
        Map.entry("v310",new Stroke(class_2398.field_28479,4,0.31,0.65)) /* GLOW */,
        Map.entry("v311",new Stroke(class_2398.field_28803,2,0.42,0.52)) /* SPORE_BLOSSOM_AIR */,
        Map.entry("v312",new Stroke(class_2398.field_11248,0,0.41,0.45)) /* FIREWORK */,
        Map.entry("v313",new Stroke(class_2398.field_11229,2,0.34,0.65)) /* NAUTILUS */,
        Map.entry("v314",new Stroke(class_2398.field_11241,4,0.25,0.65)) /* BUBBLE_POP */,
        Map.entry("v315",new Stroke(class_2398.field_23956,3,0.36,0.65)) /* WHITE_ASH */,
        Map.entry("v316",new Stroke(class_2398.field_11249,2,0.36,0.59)) /* WITCH */,
        Map.entry("v317",new Stroke(class_2398.field_22447,1,0.4,0.94)) /* FALLING_OBSIDIAN_TEAR */,
        Map.entry("v318",new Stroke(class_2398.field_29642,4,0.29,0.5)) /* WAX_ON */,
        Map.entry("v319",new Stroke(class_2398.field_55169,3,0.48,0.95)) /* PALE_OAK_LEAVES */);
    private static final class PathSample {
        double x,y,z,remainder;
        int sequence,lastTick;
        String style;
    }
    private static final Map<class_1297,PathSample> paths=new WeakHashMap<>();
    private static void emitTrails(class_310 mc){
        int budget=emitTrail(mc,mc.field_1724,48);
        for(var player:mc.field_1687.method_18456()){
            if(player!=mc.field_1724 && budget>0)budget=emitTrail(mc,player,budget);
        }
    }
    private static int emitTrail(class_310 mc,class_1657 player,int budget){
            if(player.method_5767() || player.method_5715() || player.method_7325()
                    || mc.field_1724.method_5858(player)>400)return budget;
            var style=styleFor(player.method_5667());
            if(style==null || style.equals("badge"))return budget;
            var id=Closet.slot(style,"Trails");
            var stroke=strokes.get(id);
            if(stroke==null)return budget;
            var path=paths.computeIfAbsent(player,k->new PathSample());
            double x=player.method_23317(),y=player.method_23318(),z=player.method_23321();
            double dx=x-path.x,dy=y-path.y,dz=z-path.z,length=Math.sqrt(dx*dx+dy*dy+dz*dz);
            if(!id.equals(path.style) || ticks-path.lastTick!=2 || length>4){
                path.remainder=0;path.sequence=0;
            }else if(length>.001){
                double horizontal=Math.hypot(dx,dz);
                double nx=horizontal>.01?-dz/horizontal:1,nz=horizontal>.01?dx/horizontal:0;
                for(double dist=stroke.spacing-path.remainder;dist<=length && budget>0;dist+=stroke.spacing){
                    double t=dist/length,phase=path.sequence++*.83;
                    double side=switch(stroke.pattern){
                        case 1 -> (path.sequence%2==0?.23:-.23);
                        case 2 -> Math.sin(phase)*.32;
                        case 3 -> Math.sin(phase*2.17)*.39;
                        case 4 -> Math.cos(phase)*.37;
                        default -> 0;
                    };
                    double lift=stroke.height+(stroke.pattern==4?.27*Math.sin(phase):stroke.pattern==2?.16*Math.cos(phase):0);
                    WorldTrails.add(player.method_5667(),id,path.x+dx*t+nx*side,path.y+dy*t+lift,
                        path.z+dz*t+nz*side,ticks);
                    mc.field_1713.method_3056(stroke.particle,path.x+dx*t+nx*side,path.y+dy*t+lift,
                        path.z+dz*t+nz*side,0,.013,0);
                    budget--;
                }
                path.remainder=(path.remainder+length)%stroke.spacing;
            }
            path.x=x;path.y=y;path.z=z;path.style=id;path.lastTick=ticks;
            return budget;
    }
}
