import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;

/**
 * Friends and parties through the Vesper wardrobe service (party protocol v1, see combined-work workstreams/party-system.md).
 * The service runs on a free plan and keeps only live state, so each player's friends list is stored here, on this computer
 * (friends.properties next to the account), and sent with every presence call; the service shows a friend only when both
 * players list each other. Sign-in proves the Minecraft account the same way the game does: the service sends a challenge,
 * the launcher joins it through Mojang's session server with the account's own token (that token only ever goes to Mojang),
 * and the service then issues its own short-lived token.
 */
final class Party {
    static final URI SERVICE=URI.create(System.getProperty("vesper.party.service","https://vesper-wardrobe.onrender.com"));
    static final int MAX_FRIENDS=150;

    record Member(String uuid,String name,String status,String server){
        boolean online(){return status!=null&&!status.equals("offline");}
    }
    record Invite(String party,String fromUuid,String fromName,long expires){}
    record Group(String id,String leader,List<Member> members,List<String> invited){
        boolean leads(String uuid){return same(leader,uuid);}
        Optional<Member> leaderMember(){return members.stream().filter(m->same(m.uuid(),leader)).findFirst();}
    }
    record Snapshot(List<Member> friends,List<Member> requests,List<String> outgoing,List<Invite> invites,Group party){
        static final Snapshot EMPTY=new Snapshot(List.of(),List.of(),List.of(),List.of(),null);
    }

    /** Network access, replaceable in tests (the real one talks to the service and to Mojang). */
    interface Transport{
        JsonObject post(String path,JsonObject body,String bearer)throws IOException;
        void mojangJoin(String accessToken,String uuid,String serverId)throws IOException;
    }

    private final Path store;
    private final Transport net;
    private final Supplier<Accounts.Session> account;
    private String token;
    private volatile Snapshot last=Snapshot.EMPTY;

    Party(Path accountDir,Transport net,Supplier<Accounts.Session> account){
        store=accountDir.resolve("friends.properties");this.net=net;this.account=account;
    }
    Snapshot last(){return last;}
    String me(){var s=account.get();return s==null?null:dashed(s.uuid());}

    // ---- Local friends list (uuid -> last known name) ------------------------------------
    synchronized Map<String,String> friends(){
        var out=new TreeMap<String,String>();
        try{Engine.read(store).forEach((k,v)->out.put(k.toString(),v.toString()));}catch(IOException missing){}
        return out;
    }
    private synchronized void keep(String uuid,String name,boolean add)throws IOException{
        var p=new Properties();friends().forEach(p::setProperty);
        if(add){if(!p.containsKey(dashed(uuid))&&p.size()>=MAX_FRIENDS)throw new IOException("Your friends list is full ("+MAX_FRIENDS+").");
            p.setProperty(dashed(uuid),name==null?"":name);}
        else p.remove(dashed(uuid));
        Files.createDirectories(store.getParent());Engine.save(store,p);
    }

    // ---- Presence and actions -----------------------------------------------------------
    /** Heartbeat: status is online, in-game or idle; server is a multiplayer address (host[:port]) or null. */
    Snapshot presence(String status,String server,boolean shareServer,String platform)throws IOException{
        var body=new JsonObject();body.addProperty("v",1);body.addProperty("platform",platform);body.addProperty("status",status);
        if(server==null)body.add("server",JsonNull.INSTANCE);else body.addProperty("server",server);
        body.addProperty("shareServer",shareServer);
        var list=new JsonArray();friends().keySet().forEach(list::add);body.add("friends",list);
        var answer=call("/social/presence",body);
        var snap=parse(answer);
        // Keep names fresh (players can rename) for friends the service confirmed.
        for(var f:snap.friends())if(f.name()!=null&&!f.name().isBlank()&&!f.name().equals(friends().get(dashed(f.uuid()))))keep(f.uuid(),f.name(),true);
        last=snap;return snap;
    }
    void request(String uuid,String name)throws IOException{call("/social/request",with("uuid",dashed(uuid)));keep(uuid,name,true);}
    void respond(String uuid,String name,boolean accept)throws IOException{
        var b=with("uuid",dashed(uuid));b.addProperty("accept",accept);call("/social/respond",b);
        if(accept)keep(uuid,name,true);
    }
    void remove(String uuid)throws IOException{keep(uuid,null,false);try{call("/social/remove",with("uuid",dashed(uuid)));}catch(IOException offline){/* removed locally either way */}}
    void create()throws IOException{call("/party/create",new JsonObject());}
    void invite(String uuid)throws IOException{call("/party/invite",with("uuid",dashed(uuid)));}
    void answer(String party,boolean accept)throws IOException{var b=with("party",party);b.addProperty("accept",accept);call("/party/respond",b);}
    void leave()throws IOException{call("/party/leave",new JsonObject());}
    void kick(String uuid)throws IOException{call("/party/kick",with("uuid",dashed(uuid)));}
    void promote(String uuid)throws IOException{call("/party/promote",with("uuid",dashed(uuid)));}
    void disband()throws IOException{call("/party/disband",new JsonObject());}

    /** Calls the service, signing in first and once more if the service restarted and forgot our token. */
    private JsonObject call(String path,JsonObject body)throws IOException{
        for(int attempt=0;;attempt++){
            try{return net.post(path,body,token());}
            catch(Status s){
                if((s.code==401||s.code==403&&path.equals("/social/presence"))&&attempt==0){synchronized(this){token=null;}continue;}
                throw new IOException(explain(path,s.code),s);
            }
        }
    }
    private synchronized String token()throws IOException{
        if(token!=null)return token;
        var s=account.get();
        if(s==null||s.demo())throw new IOException("Sign in with a Microsoft account to use friends and parties.");
        var challenge=net.post("/challenge",new JsonObject(),null);
        String nonce=challenge.has("nonce")?challenge.get("nonce").getAsString():"";
        if(!nonce.matches("[a-f0-9]{40}"))throw new IOException("The Vesper service sent an invalid challenge.");
        net.mojangJoin(s.token(),s.uuid(),nonce);
        var proof=new JsonObject();proof.addProperty("name",s.name());proof.addProperty("nonce",nonce);
        var verified=net.post("/verify",proof,null);
        if(!verified.has("token"))throw new IOException("The Vesper service did not accept the sign-in.");
        return token=verified.get("token").getAsString();
    }
    static String explain(String path,int code){
        return switch(code){
            case 404->path.startsWith("/social")?"That player isn't online in Vesper right now.":"That party or invite no longer exists.";
            case 409->"That isn't possible right now (the party or its invite list may be full, or the request was already sent).";
            case 403->path.equals("/party/create")?"You're already in a party.":"Only the party leader can do that, or that player isn't your friend yet.";
            case 429->"Too many requests. Try again in a minute.";
            default->"The Vesper service could not do that (error "+code+").";
        };
    }

    // ---- Parsing ------------------------------------------------------------------------
    static Snapshot parse(JsonObject o){
        var friends=members(o.getAsJsonArray("friends"));
        var requests=members(o.getAsJsonArray("requests"));
        var outgoing=new ArrayList<String>();if(o.has("outgoing")&&o.get("outgoing").isJsonArray())o.getAsJsonArray("outgoing").forEach(e->outgoing.add(e.getAsString()));
        var invites=new ArrayList<Invite>();
        if(o.has("invites")&&o.get("invites").isJsonArray())for(var e:o.getAsJsonArray("invites")){
            var i=e.getAsJsonObject();var from=i.has("from")&&i.get("from").isJsonObject()?i.getAsJsonObject("from"):new JsonObject();
            invites.add(new Invite(str(i,"party"),str(from,"uuid"),str(from,"name"),i.has("expires")?i.get("expires").getAsLong():0));
        }
        Group party=null;
        if(o.has("party")&&o.get("party").isJsonObject()){
            var g=o.getAsJsonObject("party");var invited=new ArrayList<String>();
            if(g.has("invited")&&g.get("invited").isJsonArray())g.getAsJsonArray("invited").forEach(e->invited.add(e.getAsString()));
            party=new Group(str(g,"id"),str(g,"leader"),members(g.getAsJsonArray("members")),invited);
        }
        return new Snapshot(friends,requests,outgoing,invites,party);
    }
    private static List<Member> members(JsonArray a){
        var out=new ArrayList<Member>();if(a==null)return out;
        for(var e:a){var m=e.getAsJsonObject();out.add(new Member(str(m,"uuid"),str(m,"name"),m.has("status")?str(m,"status"):"online",m.has("server")&&!m.get("server").isJsonNull()?str(m,"server"):null));}
        return out;
    }
    private static String str(JsonObject o,String k){return o.has(k)&&!o.get(k).isJsonNull()?o.get(k).getAsString():null;}
    private static JsonObject with(String k,String v){var o=new JsonObject();o.addProperty(k,v);return o;}
    /** Mojang ids come with or without dashes; the service (like Mojang's session server) uses 32 hex digits, no dashes. */
    static String dashed(String id){
        return id==null?null:id.replace("-","").toLowerCase(Locale.ROOT);
    }
    static boolean same(String a,String b){return a!=null&&b!=null&&dashed(a).equals(dashed(b));}
    static String platform(){
        String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
        return os.contains("win")?"windows":os.contains("mac")?"macos":"linux";
    }

    /** A service error status (kept separate so the caller can retry a forgotten token). */
    static final class Status extends IOException{final int code;Status(int code){super("HTTP "+code);this.code=code;}}

    /** The real network: the Vesper service plus Mojang's session server and public name lookup. */
    static final class Http implements Transport{
        private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        private final URI service;
        Http(URI service){this.service=service;}
        public JsonObject post(String path,JsonObject body,String bearer)throws IOException{
            // The free service sleeps when idle; its first answer can take most of a minute.
            var b=HttpRequest.newBuilder(service.resolve(path)).timeout(Duration.ofSeconds(path.equals("/challenge")?70:15))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString()));
            if(bearer!=null)b.header("Authorization","Bearer "+bearer);
            HttpResponse<String> r;
            try{r=http.send(b.build(),HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));}
            catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException("Interrupted");}
            if(r.statusCode()/100!=2)throw new Status(r.statusCode());
            try{var e=JsonParser.parseString(r.body());return e.isJsonObject()?e.getAsJsonObject():new JsonObject();}
            catch(JsonParseException ex){throw new IOException("The Vesper service sent an unreadable answer.");}
        }
        public void mojangJoin(String accessToken,String uuid,String serverId)throws IOException{
            var join=new JsonObject();join.addProperty("accessToken",accessToken);join.addProperty("selectedProfile",dashed(uuid));join.addProperty("serverId",serverId);
            var req=HttpRequest.newBuilder(URI.create("https://sessionserver.mojang.com/session/minecraft/join")).timeout(Duration.ofSeconds(15))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(join.toString())).build();
            try{var r=http.send(req,HttpResponse.BodyHandlers.discarding());if(r.statusCode()/100!=2)throw new IOException("Mojang did not confirm your account (error "+r.statusCode()+"). Try signing in again.");}
            catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException("Interrupted");}
        }
        /** Minecraft name -> dashed uuid through Mojang's public profile lookup (null if no such player). */
        String lookup(String name)throws IOException{
            if(!name.matches("[A-Za-z0-9_]{3,16}"))throw new IOException("Minecraft names are 3 to 16 letters, digits or underscores.");
            var req=HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/"+name)).timeout(Duration.ofSeconds(10)).GET().build();
            try{var r=http.send(req,HttpResponse.BodyHandlers.ofString());
                if(r.statusCode()==404||r.statusCode()==204)return null;
                if(r.statusCode()/100!=2)throw new IOException("Mojang's name lookup failed (error "+r.statusCode()+").");
                return dashed(JsonParser.parseString(r.body()).getAsJsonObject().get("id").getAsString());}
            catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException("Interrupted");}
        }
    }
}
