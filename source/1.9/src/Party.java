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

    private final Path dir;
    private final Transport net;
    private final Supplier<Accounts.Session> account;
    /** Held only by background calls while signing in; the UI thread never takes it (the service may take a minute to wake). */
    private final Object auth=new Object();
    /** Guards the friends file; never held across network calls. */
    private final Object files=new Object();
    private String token,tokenFor;
    // What the UI draws: always from the last completed background call, never computed on the UI thread.
    private volatile String me;
    private volatile Snapshot last=Snapshot.EMPTY;
    private volatile Map<String,String> known=Map.of();

    /** Network calls (and the account lookup) must run off the Swing thread; last(), me() and friends() are safe anywhere. */
    Party(Path accountDir,Transport net,Supplier<Accounts.Session> account){
        dir=accountDir;this.net=net;this.account=account;
    }
    Snapshot last(){return last;}
    /** The signed-in player as of the last call (null before the first). */
    String me(){return me;}
    /** The friends list as of the last call (uuid -> last known name). */
    Map<String,String> friends(){return known;}

    /** The current account, once per operation. A different player than before drops the old token and state. */
    private Accounts.Session session()throws IOException{
        var s=account.get();
        if(s==null||s.demo()){forget(null);throw new IOException("Sign in with a Microsoft account to use friends and parties.");}
        String id=dashed(s.uuid());
        if(!id.matches("[a-f0-9]{32}"))throw new IOException("This Minecraft account has no valid player id.");
        if(!id.equals(me)){forget(id);known=Map.copyOf(load(id));}
        return s;
    }
    private void forget(String now){synchronized(auth){token=null;tokenFor=null;}me=now;last=Snapshot.EMPTY;known=Map.of();}

    // ---- Local friends list, one file per player ----------------------------------------
    private Path store(String id){return dir.resolve("friends-"+id+".properties");}
    /** A missing file is an empty list; any other read failure stops the operation so a partial list is never saved over it. */
    private Map<String,String> load(String id)throws IOException{
        synchronized(files){
            var out=new TreeMap<String,String>();
            try{Engine.read(store(id)).forEach((k,v)->out.put(k.toString(),v.toString()));}
            catch(NoSuchFileException missing){}
            catch(IOException ex){throw new IOException("Could not read your friends list ("+ex.getMessage()+").",ex);}
            return out;
        }
    }
    private void keep(String id,String uuid,String name,boolean add)throws IOException{
        synchronized(files){
            var current=load(id);var p=new Properties();current.forEach(p::setProperty);
            if(add){if(!p.containsKey(dashed(uuid))&&p.size()>=MAX_FRIENDS)throw new IOException("Your friends list is full ("+MAX_FRIENDS+").");
                p.setProperty(dashed(uuid),name==null?"":name);}
            else p.remove(dashed(uuid));
            Files.createDirectories(dir);Engine.save(store(id),p);
            if(id.equals(me)){var copy=new TreeMap<String,String>();p.forEach((k,v)->copy.put(k.toString(),v.toString()));known=Map.copyOf(copy);}
        }
    }

    // ---- Presence and actions -----------------------------------------------------------
    /** Heartbeat: status is online, in-game or idle; server is a multiplayer address (host[:port]) or null. */
    Snapshot presence(String status,String server,boolean shareServer,String platform)throws IOException{
        var s=session();String id=dashed(s.uuid());
        var body=new JsonObject();body.addProperty("v",1);body.addProperty("platform",platform);body.addProperty("status",status);
        // The address leaves this computer only if the player shares it, or leads a party (whose members always see it).
        var group=last.party();boolean leading=group!=null&&group.leads(id);
        if(server==null||!(shareServer||leading))body.add("server",JsonNull.INSTANCE);else body.addProperty("server",server);
        body.addProperty("shareServer",shareServer);
        var mine=load(id);
        var list=new JsonArray();mine.keySet().forEach(list::add);body.add("friends",list);
        var snap=parse(call(s,"/social/presence",body));
        // Keep names fresh (players can rename) for friends the service confirmed.
        for(var f:snap.friends())if(f.name()!=null&&!f.name().isBlank()&&mine.containsKey(dashed(f.uuid()))&&!f.name().equals(mine.get(dashed(f.uuid()))))keep(id,f.uuid(),f.name(),true);
        if(id.equals(me))last=snap; // an answer for a player who has since signed out is dropped
        // Just became leader (created a party, or was promoted): send the server now rather than on the next heartbeat.
        if(server!=null&&!shareServer&&!leading&&id.equals(me)&&snap.party()!=null&&snap.party().leads(id))return presence(status,server,shareServer,platform);
        return snap;
    }
    void request(String uuid,String name)throws IOException{var s=session();call(s,"/social/request",with("uuid",dashed(uuid)));keep(dashed(s.uuid()),uuid,name,true);}
    void respond(String uuid,String name,boolean accept)throws IOException{
        var s=session();var b=with("uuid",dashed(uuid));b.addProperty("accept",accept);call(s,"/social/respond",b);
        if(accept)keep(dashed(s.uuid()),uuid,name,true);
    }
    void remove(String uuid)throws IOException{var s=session();keep(dashed(s.uuid()),uuid,null,false);try{call(s,"/social/remove",with("uuid",dashed(uuid)));}catch(IOException offline){/* removed locally either way */}}
    void create()throws IOException{call(session(),"/party/create",new JsonObject());}
    void invite(String uuid)throws IOException{call(session(),"/party/invite",with("uuid",dashed(uuid)));}
    void answer(String party,boolean accept)throws IOException{var b=with("party",party);b.addProperty("accept",accept);call(session(),"/party/respond",b);}
    void leave()throws IOException{call(session(),"/party/leave",new JsonObject());}
    void kick(String uuid)throws IOException{call(session(),"/party/kick",with("uuid",dashed(uuid)));}
    void promote(String uuid)throws IOException{call(session(),"/party/promote",with("uuid",dashed(uuid)));}
    void disband()throws IOException{call(session(),"/party/disband",new JsonObject());}

    /** Calls the service as this player, signing in first and once more if the service restarted and forgot our token. */
    private JsonObject call(Accounts.Session s,String path,JsonObject body)throws IOException{
        for(int attempt=0;;attempt++){
            try{return net.post(path,body,token(s));}
            catch(Status st){
                if((st.code==401||st.code==403&&path.equals("/social/presence"))&&attempt==0){synchronized(auth){token=null;tokenFor=null;}continue;}
                throw new IOException(explain(path,st.code),st);
            }
        }
    }
    private String token(Accounts.Session s)throws IOException{
        synchronized(auth){
            String id=dashed(s.uuid());
            if(token!=null&&id.equals(tokenFor))return token;
            token=null;tokenFor=null;
            String issued=signIn(s);
            token=issued;tokenFor=id;return issued;
        }
    }
    private String signIn(Accounts.Session s)throws IOException{
        var challenge=net.post("/challenge",new JsonObject(),null);
        String nonce=challenge.has("nonce")?challenge.get("nonce").getAsString():"";
        if(!nonce.matches("[a-f0-9]{40}"))throw new IOException("The Vesper service sent an invalid challenge.");
        net.mojangJoin(s.token(),s.uuid(),nonce);
        var proof=new JsonObject();proof.addProperty("name",s.name());proof.addProperty("nonce",nonce);
        var verified=net.post("/verify",proof,null);
        if(!verified.has("token"))throw new IOException("The Vesper service did not accept the sign-in.");
        return verified.get("token").getAsString();
    }
    static String explain(String path,int code){
        if(code==404&&(path.equals("/social/presence")||path.equals("/challenge")||path.equals("/verify")))
            return "Friends and parties aren't available yet: the Vesper service is being updated. Try again later.";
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
