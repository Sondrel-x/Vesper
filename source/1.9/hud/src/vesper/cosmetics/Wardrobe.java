package vesper.cosmetics;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

/**
 * Wardrobe state: the current outfit, saved outfits, favourites, cosmetic settings and multiplayer
 * sync. Settings live in config/vesper-cosmetics.properties next to the 2.1 keys, which are kept in
 * step (style, look0-2) so an older Vesper still finds a sensible outfit.
 */
public final class Wardrobe {
    static final Path dir=FabricLoader.getInstance().getConfigDir();
    private static final Path file=dir.resolve("vesper-cosmetics.properties");
    private static final Properties prefs=new Properties();
    public static final int OUTFITS=12;
    static {
        if(Files.isRegularFile(file)) try(var in=Files.newInputStream(file)){prefs.load(in);}catch(Exception ignored){}
        loadQuality();
    }
    static String account(){return String.valueOf(class_310.method_1551().method_1548().method_44717());}

    // ------------------------------------------------------------------ current outfit
    private static String cachedAccount,cachedRaw,cachedStyle;private static Look cacheLook=Look.EMPTY;
    // Slider previews are local only, including during periodic presence heartbeats.
    static Look preview;
    static Look selected(){return preview!=null?preview:saved();}
    private static Look saved(){
        String acct=account();
        String raw=prefs.getProperty("look");
        String style=prefs.getProperty("style");
        if(!acct.equals(cachedAccount)||!Objects.equals(raw,cachedRaw)||!Objects.equals(style,cachedStyle)){
            cacheLook=WardrobePrefs.current(prefs,acct);
            cachedAccount=acct;cachedRaw=raw;cachedStyle=style;
        }
        return cacheLook;
    }
    static void wear(Look look){
        prefs.setProperty("look",look.toString());
        prefs.setProperty("style",look.wire());
        prefs.remove("customPixels");
        next=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(650);
        if(service!=null)status="Updating outfit…";
        save();
    }
    static void equip(Catalog.Item item){
        var look=selected();
        var worn=look.in(item.slot());
        if(worn!=null&&worn.item()==item)wear(look.without(item.slot()));
        else {wear(look.with(Look.Piece.of(item)));recent(item.id());}
    }

    // ------------------------------------------------------------------ outfits, favourites, recents
    static String outfitName(int i){return prefs.getProperty("outfit."+i+".name","");}
    static Look outfit(int i){
        return WardrobePrefs.saved(prefs,i,account());
    }
    static void saveOutfit(int i,String name,Look look){
        prefs.setProperty("outfit."+i+".name",name);prefs.setProperty("outfit."+i+".look",look.toString());
        if(i<3)prefs.setProperty("look"+i,look.wire());
        save();
    }
    static void deleteOutfit(int i){prefs.remove("outfit."+i+".name");prefs.remove("outfit."+i+".look");if(i<3)prefs.remove("look"+i);save();}
    static Set<String> favourites(){return new LinkedHashSet<>(Arrays.asList(prefs.getProperty("favourites","").split(",")));}
    static boolean favourite(String id){return favourites().contains(id);}
    static void toggleFavourite(String id){
        var f=favourites();f.remove("");if(!f.remove(id))f.add(id);
        prefs.setProperty("favourites",String.join(",",f));save();
    }
    static List<String> recents(){
        var out=new ArrayList<String>();for(String s:prefs.getProperty("recent","").split(","))if(!s.isEmpty())out.add(s);return out;
    }
    private static void recent(String id){
        var r=recents();r.remove(id);r.add(0,id);while(r.size()>12)r.remove(r.size()-1);
        prefs.setProperty("recent",String.join(",",r));
    }

    // ------------------------------------------------------------------ settings
    static boolean enabled(){return Cosmetics.quality.enabled;}
    private static void loadQuality(){
        var q=Cosmetics.quality;
        q.enabled=Boolean.parseBoolean(prefs.getProperty("cosmeticsEnabled",prefs.getProperty("sharing","true")));
        try{q.preset=Quality.Preset.valueOf(prefs.getProperty("quality.preset","AUTO"));}catch(IllegalArgumentException e){q.preset=Quality.Preset.AUTO;}
        q.own=!"false".equals(prefs.getProperty("quality.own"));
        q.others=!"false".equals(prefs.getProperty("quality.others"));
        q.emissive=!"false".equals(prefs.getProperty("quality.emissive"));
        q.distance=Math.clamp(intPref("quality.distance",96),16,128);
        q.animation=Math.clamp(intPref("quality.animation",2),0,2);
        q.particles=Math.clamp(intPref("quality.particles",2),0,2);
        q.terrain=net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("voxy");
    }
    private static int intPref(String k,int d){try{return Integer.parseInt(prefs.getProperty(k,""+d));}catch(NumberFormatException e){return d;}}
    static void saveQuality(){
        var q=Cosmetics.quality;
        prefs.setProperty("cosmeticsEnabled",Boolean.toString(q.enabled));prefs.remove("sharing");
        prefs.setProperty("quality.preset",q.preset.name());
        prefs.setProperty("quality.own",""+q.own);prefs.setProperty("quality.others",""+q.others);
        prefs.setProperty("quality.emissive",""+q.emissive);prefs.setProperty("quality.distance",""+q.distance);
        prefs.setProperty("quality.animation",""+q.animation);prefs.setProperty("quality.particles",""+q.particles);
        next=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(650);
        save();
    }
    static String status="Local world";
    private static void save(){
        try {Files.createDirectories(dir);Path tmp=Files.createTempFile(dir,"wardrobe",".tmp");
            try{try(var out=Files.newOutputStream(tmp)){prefs.store(out,"Vesper cosmetics");}
                Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
            finally{Files.deleteIfExists(tmp);}
        }catch(Exception ex){status="Could not save this choice";}
    }

    // ------------------------------------------------------------------ multiplayer
    // Ship the same endpoint on every platform. No GitHub DNS/HTTP dependency at join.
    private static final URI defaultService=URI.create("https://vesper-wardrobe.onrender.com");
    static URI endpoint(){
        try{
            String value=System.getProperty("vesper.presenceUrl",prefs.getProperty("service","")).strip();
            if(value.isEmpty())return defaultService;
            URI url=URI.create(value);
            if(url.getHost()==null || url.getUserInfo()!=null || url.getFragment()!=null || url.getQuery()!=null)return null;
            if("https".equals(url.getScheme()) || ("http".equals(url.getScheme()) && Set.of("localhost","127.0.0.1").contains(url.getHost())))return url;
        }catch(Exception ignored){}
        return null;
    }
    private static final class_2583 font=class_2583.field_24360.method_27704(
        new class_11719.class_11721(class_2960.method_60655("vesper","badge")));
    public static class_5250 badge(){return class_2561.method_43470("").method_10862(font).method_54663(0xc9a6ff);}
    private static Object connection;
    private static UUID self;
    private static URI service;
    private static Map<UUID,Look> peers=Map.of();
    private static CompletableFuture<Map<UUID,Look>> pending;
    private static long next,expires;
    private static Object world;
    private static int failures;
    /** The outfit shared with others: empty when cosmetics are off (you still show as a Vesper player). */
    static Look shared(){return enabled()?saved():Look.EMPTY;}
    static void retry(){if(pending==null && service!=null)next=0;}
    private static int ticks;
    static boolean local(UUID id){
        var player=class_310.method_1551().field_1724;
        return id.equals(self)||(player!=null && id.equals(player.method_5667()));
    }
    /** The outfit to draw for a player, or null when they are not a known Vesper player. */
    public static Look lookFor(UUID id){
        if(local(id))return selected();
        return System.nanoTime()<expires?peers.get(id):null;
    }
    /** Vesper players get a badge in Tab whether or not they wear anything. */
    public static boolean isVesper(UUID id){return local(id)||(System.nanoTime()<expires&&peers.containsKey(id));}
    static String auraFor(UUID id){
        var look=lookFor(id);
        if(look==null||!enabled())return null;
        var p=look.in("aura");
        return p==null||p.hidden()?null:p.item().id();
    }
    public static void tick(class_310 mc){
        EmoteWheel.tick(mc);
        var session=mc.method_1548();
        UUID id=session.method_44717();
        var network=mc.field_1724==null ? null : mc.method_1562();
        boolean online=mc.method_1558()!=null && network!=null && id!=null;
        URI wanted=online?endpoint():null;
        if(connection!=network || !Objects.equals(self,id) || !Objects.equals(service,wanted)){
            if(service!=null)Presence.leave(service);
            next=0;expires=0;failures=0;peers=Map.of();Emotes.peers(Map.of());pending=null;paths.clear();WorldTrails.clear();
            status=wanted==null?"Local world":"Connecting…";
            connection=network;self=id;service=wanted;
        }
        if(world!=mc.field_1687){
            world=mc.field_1687; paths.clear(); WorldTrails.clear();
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
            try{
                peers=pending.join();
                Emotes.peers(Presence.emotes);
                expires=now+TimeUnit.SECONDS.toNanos(45);
                failures=0;
                var own=peers.get(id);
                if(own==null)status="Sync unconfirmed";
                else if(!own.equals(shared()))status=Presence.extended?"Sync pending":"Shared as the closest 2.1 outfit";
                else status="Synced · "+(peers.size()-1)+" others";
            }catch(CompletionException ex){
                failures=Math.min(4,failures+1);
                next=now+TimeUnit.SECONDS.toNanos(1L<<failures);
                status="Retrying sync…";
            }
            pending=null;
        }
        if((next!=0 && now<next) || pending!=null)return;
        // Faster while other Vesper players are around, so their emotes and outfit changes show sooner.
        next=now+TimeUnit.SECONDS.toNanos(peers.size()>1?5:10);
        var roster=new LinkedHashSet<String>();
        roster.add(id.toString().replace("-",""));
        for(var entry:network.method_2880()){
            UUID other=entry.method_2966().id();
            if(other!=null)roster.add(other.toString().replace("-",""));
        }
        pending=Presence.sync(service,id,session.method_1676(),session.method_1674(),shared(),List.copyOf(roster));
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
        int budget=Math.round(48*Cosmetics.quality.particleBudget());
        if(budget<=0)return;
        budget=emitTrail(mc,mc.field_1724,budget);
        for(var player:mc.field_1687.method_18456()){
            if(player!=mc.field_1724 && budget>0)budget=emitTrail(mc,player,budget);
        }
    }
    private static int emitTrail(class_310 mc,class_1657 player,int budget){
            if(player.method_7325()
                    || mc.field_1724.method_5858(player)>400)return budget;
            var id=auraFor(player.method_5667());
            if(id==null)return budget;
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
