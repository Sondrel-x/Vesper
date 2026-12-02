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
            next=0;expires=0;peers=Map.of();pending=null;
            connection=network;self=id;service=wanted;
        }
        if(mc.field_1724!=null && mc.field_1687!=null && ++ticks%4==0 && enabled())halos(mc);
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
    private static void halos(class_310 mc){
        if(mc.field_1687==null)return;
        for(var player:mc.field_1687.method_18456()){
            String style=styleFor(player.method_5667());
            if(style==null || style.equals("badge") || player.method_5767() || player.method_5715() || player.method_7325())continue;
            
            if(mc.field_1724.method_5858(player)>144 || (player!=mc.field_1724 && !mc.field_1724.method_6057(player)))continue;
            var trail=Closet.byId.get(Closet.slot(style,"Trails"));
            if(trail!=null){
                var velocity=player.method_18798();
                for(int i=0;i<2;i++){
                    double t=ticks*.26+i*Math.PI, spread=trail.id().equals("petal")?.42:.31;
                    double lift=switch(trail.id()){case "wisp"->.22+.12*Math.sin(t);case "comet"->.20+i*.18;default->.16;};
                    puff(mc,player,trail,Math.cos(t)*spread-velocity.field_1352*2,lift,Math.sin(t)*spread-velocity.field_1350*2);
                }
            }
        }
    }
    private static void puff(class_310 mc,class_1297 player,Closet.Item item,double x,double y,double z){
        mc.field_1713.method_3056(new class_2390(item.color(),1.15f),player.method_23317()+x,
            player.method_23318()+y,player.method_23321()+z,0,.025,0);
    }
}
