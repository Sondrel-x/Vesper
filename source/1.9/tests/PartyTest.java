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
    static Party client(URI service,String name)throws Exception{
        var http=new Party.Http(service);
        var session=new Accounts.Session(name,id(name),"token-"+name,"app","",false);
        Party.Transport t=new Party.Transport(){
            public JsonObject post(String path,JsonObject body,String bearer)throws IOException{return http.post(path,body,bearer);}
            public void mojangJoin(String accessToken,String uuid,String serverId){/* faked: the harness accepts any join */}
        };
        return new Party(Files.createTempDirectory("party-"+name),t,()->session);
    }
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
            System.out.println("Party client verified against the service (friends, invites, leader, members, servers, privacy).");
        }finally{node.destroy();}
    }
}
