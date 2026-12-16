import com.google.gson.JsonObject;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/**
 * Friends and parties end to end: the launcher's Party client against the real wardrobe service (started on localhost by
 * tests/party-harness.mjs; only Mojang's account check is faked). Needs Node; skips itself if Node is missing.
 */
class PartyTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static String id(String name)throws Exception{
        return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(name.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)));
    }
    /** Every request body sent, by player name ("Alice /social/presence" -> last body). */
    static final Map<String,JsonObject> sent=new java.util.concurrent.ConcurrentHashMap<>();
    static final Map<String,Integer> signIns=new java.util.concurrent.ConcurrentHashMap<>();
    static Party client(URI service,String name)throws Exception{
        var session=new Accounts.Session(name,id(name),"token-"+name,"app","",false);
        return client(service,Files.createTempDirectory("party-"+name),()->session);
    }
    static Party client(URI service,Path dir,java.util.function.Supplier<Accounts.Session> who){
        var http=new Party.Http(service);
        Party.Transport t=new Party.Transport(){
            public JsonObject post(String path,JsonObject body,String bearer)throws IOException{
                var s=who.get();if(s!=null)sent.put(s.name()+" "+path,body.deepCopy());
                if(path.equals("/verify"))signIns.merge(body.get("name").getAsString(),1,Integer::sum);
                return http.post(path,body,bearer);}
            public void mojangJoin(String accessToken,String uuid,String serverId){/* faked: the harness accepts any join */}
        };
        return new Party(dir,t,who);
    }
    static boolean uploaded(String who){var b=sent.get(who+" /social/presence");return b!=null&&!b.get("server").isJsonNull();}
    static IOException fails(Vesper.Action a)throws Exception{
        try{a.run();}catch(IOException ex){return ex;}
        throw new AssertionError("expected the service to refuse");
    }

    public static void main(String[] args)throws Exception{
        Process node;
        try{node=new ProcessBuilder("node","tests/party-harness.mjs").redirectErrorStream(true).start();}
        catch(IOException missing){System.out.println("Party test skipped (Node is not installed).");return;}
        try{
            var out=new BufferedReader(new InputStreamReader(node.getInputStream(),StandardCharsets.UTF_8));
            String line=out.readLine();
            check(line!=null&&line.startsWith("port "),"harness started: "+line);
            var service=URI.create("http://127.0.0.1:"+line.substring(5).trim());
            var alice=client(service,"Alice");var bob=client(service,"Bob");var carol=client(service,"Carol");
            String A=id("Alice"),B=id("Bob"),C=id("Carol");
            for(var p:List.of(alice,bob,carol))p.presence("online",null,false,"windows");

            // Friends: request, accept, both sides saved locally, mutual on the next heartbeat.
            alice.request(B,"Bob");
            var b=bob.presence("online",null,false,"windows");
            check(b.requests().size()==1&&Party.same(b.requests().get(0).uuid(),A)&&"Alice".equals(b.requests().get(0).name()),"Bob sees Alice's request: "+b.requests());
            check(alice.friends().containsKey(B),"the request is kept in Alice's local list");
            bob.respond(A,"Alice",true);
            check(bob.friends().containsKey(A),"accepting saves Alice in Bob's local list");
            alice.presence("online",null,false,"windows");
            var a=alice.presence("online",null,false,"windows");b=bob.presence("online",null,false,"windows");
            check(a.friends().stream().anyMatch(f->Party.same(f.uuid(),B)&&f.online()),"Alice sees Bob online: "+a.friends());
            check(b.friends().stream().anyMatch(f->Party.same(f.uuid(),A)),"Bob sees Alice: "+b.friends());
            check(a.requests().isEmpty()&&b.requests().isEmpty(),"no requests left");

            // Parties: only friends can be invited; invite, join, leader.
            alice.create();
            var refused=fails(()->alice.invite(C));
            check(refused.getMessage().contains("friend"),"a non-friend cannot be invited: "+refused.getMessage());
            alice.invite(B);
            b=bob.presence("online",null,false,"windows");
            check(b.invites().size()==1&&Party.same(b.invites().get(0).fromUuid(),A),"Bob has Alice's invite: "+b.invites());
            bob.answer(b.invites().get(0).party(),true);
            // Servers: the party sees the leader's server; Bob shares nothing, so his server stays private.
            alice.presence("in-game","play.example.net",false,"windows");
            b=bob.presence("in-game","bob.example.net:25570",false,"windows");
            a=alice.presence("in-game","play.example.net",false,"windows");
            check(!uploaded("Bob"),"an unshared server never leaves Bob's computer: "+sent.get("Bob /social/presence"));
            check(uploaded("Alice"),"the party leader's server is sent");
            carol.presence("in-game","carol.example.net",false,"windows");
            check(!uploaded("Carol"),"no party, no sharing: no server sent");
            carol.presence("in-game","carol.example.net",true,"windows");
            check(uploaded("Carol"),"sent once Carol opts in");
            carol.presence("online",null,false,"windows");
            check(b.party()!=null&&b.party().members().size()==2&&b.party().leads(A),"Bob is in Alice's party: "+b.party());
            check("play.example.net".equals(b.party().leaderMember().orElseThrow().server()),"members see the leader's server: "+b.party());
            check(a.party().members().stream().filter(m->Party.same(m.uuid(),B)).allMatch(m->m.server()==null),"Bob's server is private: "+a.party());
            check(a.friends().stream().filter(f->Party.same(f.uuid(),B)).allMatch(f->f.server()==null),"friends don't see an unshared server");
            check(fails(bob::create).getMessage().contains("already"),"one party at a time");
            check(fails(()->bob.kick(A)).getMessage().contains("leader"),"only the leader manages members");

            // Member management: promote, kick, disband.
            alice.promote(B);
            b=bob.presence("in-game","bob.example.net:25570",false,"windows");
            check(b.party().leads(B),"Bob leads after promotion");
            bob.kick(A);
            check(alice.presence("online",null,false,"windows").party()==null,"Alice was removed");
            bob.disband();
            check(bob.presence("online",null,false,"windows").party()==null,"party disbanded");

            // Removing a friend ends the mutual friendship for both.
            bob.remove(A);
            check(!bob.friends().containsKey(A),"removed locally");
            a=alice.presence("online",null,false,"windows");
            check(a.friends().stream().noneMatch(f->Party.same(f.uuid(),B)),"Alice no longer sees Bob: "+a.friends());
            // Switching accounts in the same folder: the old player's token, state and friends are dropped.
            Path shared=Files.createTempDirectory("party-switch");
            var who=new Accounts.Session[]{new Accounts.Session("Erin",id("Erin"),"t","app","",false)};
            var switching=client(service,shared,()->who[0]);
            switching.presence("online",null,false,"windows");switching.request(A,"Alice");
            check(switching.friends().containsKey(A)&&Party.same(switching.me(),id("Erin")),"Erin signed in with a friend");
            who[0]=new Accounts.Session("Finn",id("Finn"),"t","app","",false);
            switching.presence("online",null,false,"windows");
            check(Party.same(switching.me(),id("Finn"))&&switching.friends().isEmpty(),"Finn starts with his own empty list: "+switching.friends());
            check(signIns.getOrDefault("Finn",0)==1,"Finn signed in with his own token");
            who[0]=null;
            check(fails(()->switching.presence("online",null,false,"windows")).getMessage().contains("Sign in"),"signed out");
            check(switching.me()==null&&switching.last().party()==null&&switching.friends().isEmpty(),"nothing of the old player is kept on screen");

            // A friends list that can't be read is never replaced by a partial one.
            Path broken=Files.createTempDirectory("party-broken");
            var ginaSession=new Accounts.Session("Gina",id("Gina"),"t","app","",false);var gina=client(service,broken,()->ginaSession);
            Files.createDirectories(broken.resolve("friends-"+id("Gina")+".properties")); // unreadable as a file
            check(fails(()->gina.request(A,"Alice")).getMessage().contains("friends list"),"unreadable list stops the change");
            check(Files.isDirectory(broken.resolve("friends-"+id("Gina")+".properties")),"and leaves it alone");

            check(Game.validServer("play.example.net:25565")&&Game.validServer("[::1]:25565"),"server addresses");
            check(!Game.validServer("--demo")&&!Game.validServer("a b")&&!Game.validServer("x;y"),"no launch options in an address");
            System.out.println("Party client verified against the service (friends, invites, leader, members, servers, privacy).");
        }finally{node.destroy();}
    }
}
